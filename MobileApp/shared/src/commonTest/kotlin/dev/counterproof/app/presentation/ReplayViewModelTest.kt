@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.slice.InputRef
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.presentation.components.replay.TraceUi
import dev.counterproof.app.presentation.screens.replay.ReplayUiEvent
import dev.counterproof.app.presentation.screens.replay.ReplayViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Trace Replay on the real engine and the real `longest-run` case: a stored witness `[7, 3, 3, 9]` reduced to
 * `[0, 0]` is recorded, opened at its first divergence (step 4, line 6), scrubbed, sliced, forked and played.
 */
class ReplayViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun ints(vararg xs: Int) = ProbeValue.IntArrV(xs.toList())

    private suspend fun TestScope.opened(witnessId: String = WITNESS_ID): ReplayViewModel {
        val db = FakeBenchDatabase()
        val cases = db.caseRepository(main)
        cases.install(CaseFixtures.loadSpec("longest-run"), CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 0, createdAt = 0).getOrThrow()
        val witnesses = db.witnessRepository(main)
        witnesses.save(
            Witness(
                id = WITNESS_ID,
                caseId = "longest-run",
                sessionId = "s1",
                probe = Probe(ints(7, 3, 3, 9)),
                minimalProbe = Probe(ints(0, 0)),
                isMinimal = true,
                splitKind = SplitKind.OUTPUT,
                partitionSignature = "0|1",
                splitText = "Suspect 2 · Reference 1",
                reductionEvaluations = 12,
                createdAt = 1,
            ),
        ).getOrThrow()
        val vm = ReplayViewModel(witnessId, witnesses, cases, BenchEngine(), engineDispatcher = main)
        advanceUntilIdle()
        return vm
    }

    private val ReplayViewModel.trace: TraceUi get() = assertNotNull(uiState.value.trace, "the trace is loaded")

    @Test
    fun `the witness opens at its first divergence with locals`() = runTest {
        val vm = opened()
        val s = vm.uiState.value
        val t = vm.trace

        assertFalse(s.loading)
        assertNull(s.error)
        assertEquals("Longest increasing run", s.title)
        assertEquals("[0, 0]", s.witnessText)
        assertTrue(s.minimal)
        assertTrue(t.scrubbable)
        assertEquals(listOf("Suspect", "Reference"), t.lanes.map { it.label })
        assertEquals(4L, t.split?.step)
        // Line 6 of lane_0.kite; line 5 on screen, where the `//@target` line above it is stripped (Section 6.2).
        assertEquals(5, t.split?.line)
        assertEquals("if (a[i] >= a[i - 1]) {", s.lanes[0].lines[4].trim())
        assertEquals("line 5: took different branches", t.split?.flag)
        assertEquals(4L, t.playhead, "the playhead starts at the split")
        assertEquals(0, t.selectedLane)
        val suspect = assertNotNull(t.watch?.lane(0))
        assertEquals(4L, suspect.step)
        assertEquals(5, suspect.line)
        assertEquals("solve", suspect.functionName)
        assertEquals("[0, 0]", suspect.locals.first { it.name == "a" }.value)
        assertEquals("1", suspect.locals.first { it.name == "run" }.value)
        assertEquals("1", suspect.locals.first { it.name == "i" }.value)
        val reference = assertNotNull(t.watch?.lane(1))
        assertTrue(reference.sealed, "a sealed lane of an open case hides its locals")
        assertTrue(reference.locals.isEmpty())
        assertTrue(s.lanes[0].lineHeat.isNotEmpty(), "the suspect's source carries line heat")
        assertTrue(s.lanes[1].lines.isEmpty() && s.lanes[1].lineHeat.isEmpty(), "the sealed lane shows neither source nor heat")
        assertEquals(t.lanes[0].wave.size.toLong(), t.lanes[0].steps)
        assertEquals(6, t.lanes[0].wave.lineAt[3], "step 4 runs line 6 (the waveform keeps the engine's numbering; no number is shown)")
    }

    @Test
    fun `seek and step move the playhead and the watch`() = runTest {
        val vm = opened()

        vm.onUiEvent(ReplayUiEvent.Seek(2))
        advanceUntilIdle()
        val atTwo = assertNotNull(vm.trace.watch?.lane(0))
        assertEquals(2L, vm.trace.playhead)
        assertEquals(2L, atTwo.step)
        assertEquals(3, atTwo.line)
        assertTrue(atTwo.locals.first { it.name == "run" }.written, "step 2 writes run")
        assertTrue(atTwo.locals.none { it.name == "i" }, "the loop variable is not in scope yet")

        vm.onUiEvent(ReplayUiEvent.StepBy(1))
        advanceUntilIdle()
        assertEquals(3L, vm.trace.playhead)
        assertEquals(4, vm.trace.watch?.lane(0)?.line)

        vm.onUiEvent(ReplayUiEvent.Seek(10_000))
        advanceUntilIdle()
        assertEquals(vm.trace.maxSteps, vm.trace.playhead, "seeks clamp to the last step")

        vm.onUiEvent(ReplayUiEvent.JumpToSplit)
        advanceUntilIdle()
        assertEquals(4L, vm.trace.playhead)
    }

    @Test
    fun `the slice names its lines and the input elements it reads`() = runTest {
        val vm = opened()
        assertEquals(false, vm.trace.slice?.enabled)

        vm.onUiEvent(ReplayUiEvent.ToggleSlice)
        advanceUntilIdle()

        val slice = assertNotNull(vm.trace.slice)
        assertTrue(slice.enabled)
        assertEquals(0, slice.lane)
        assertEquals(4, slice.criterion)
        assertTrue(5 in slice.lines, "the diverging comparison (visible line 5) is in its own slice")
        assertTrue(InputRef(0, 0) in slice.inputs && InputRef(0, 1) in slice.inputs, "the comparison reads a[0] and a[1]: ${slice.inputs}")
        assertTrue("a[0]" in slice.inputLabels && "a[1]" in slice.inputLabels)
        assertTrue(slice.stepCount in 1..4)
        assertNotNull(slice.masks[0])

        vm.onUiEvent(ReplayUiEvent.ToggleSlice)
        advanceUntilIdle()
        assertEquals(false, vm.trace.slice?.enabled)
    }

    @Test
    fun `a what-if fork shows whether one value decides the outcome`() = runTest {
        val vm = opened()
        vm.onUiEvent(ReplayUiEvent.Seek(3))
        advanceUntilIdle()
        val run = vm.trace.watch!!.lane(0)!!.locals.first { it.name == "run" }

        vm.onUiEvent(ReplayUiEvent.Fork(0, run.slot, "run", 5))
        advanceUntilIdle()

        val fork = assertNotNull(vm.trace.fork, vm.trace.forkError)
        assertEquals(3L, fork.step)
        assertEquals("5", fork.newValue)
        assertTrue(fork.outcomeChanged)
        assertEquals("6", fork.output, "run = 5, then run++ and best = 6")
        assertEquals(3, vm.trace.tracks.size, "the fork draws as a third track")

        vm.onUiEvent(ReplayUiEvent.ClearFork)
        advanceUntilIdle()
        assertNull(vm.trace.fork)
        assertEquals(2, vm.trace.tracks.size)
    }

    @Test
    fun `hovering a variable reads it in every lane and marks its writes`() = runTest {
        val vm = opened()

        vm.onUiEvent(ReplayUiEvent.HoverVar("run"))
        advanceUntilIdle()

        val hover = assertNotNull(vm.trace.hover)
        assertEquals("run", hover.name)
        assertEquals("1", hover.values.first { it.lane == 0 }.value)
        assertTrue(hover.values.first { it.lane == 1 }.sealed)
        assertTrue(hover.writeSteps.steps.isNotEmpty() && 2L in hover.writeSteps.steps.toList(), "run is written at step 2")

        vm.onUiEvent(ReplayUiEvent.HoverVar(null))
        advanceUntilIdle()
        assertNull(vm.trace.hover)
    }

    @Test
    fun `play runs to the last step and pauses`() = runTest {
        val vm = opened()

        vm.onUiEvent(ReplayUiEvent.CycleSpeed)
        vm.onUiEvent(ReplayUiEvent.TogglePlay)
        runCurrent()
        assertTrue(vm.trace.playing)
        assertEquals(4, vm.trace.speed)
        advanceUntilIdle()

        assertFalse(vm.trace.playing)
        assertEquals(vm.trace.maxSteps, vm.trace.playhead)
        assertEquals(vm.trace.maxSteps.coerceAtMost(vm.trace.lanes[0].steps), vm.trace.watch?.lane(0)?.step)
    }

    @Test
    fun `replay never shows a target directive and numbers every trace line like the visible source`() = runTest {
        val vm = opened()
        val s = vm.uiState.value
        val lines = s.lanes[0].lines

        assertTrue(lines.none { "@target" in it }, "Section 6.2: $lines")
        assertEquals(lines.size, s.lanes[0].lineHeat.size, "heat is indexed by visible line")
        val counts = vm.trace.lanes[0].lineCounts
        assertTrue(counts.isNotEmpty() && counts.keys.all { it in 1..lines.size }, "counts: $counts")
        assertTrue(counts.keys.all { lines[it - 1].isNotBlank() }, "every counted line is code")
        assertEquals("if (a[i] >= a[i - 1]) {", lines[vm.trace.split!!.line!! - 1].trim(), "the split marker names the diverging `if`")
        assertTrue(vm.trace.slice!!.lines.all { it in 1..lines.size })
        // Every step the playhead visits names a visible line.
        for (step in 1L..vm.trace.maxSteps) {
            vm.onUiEvent(ReplayUiEvent.Seek(step))
            advanceUntilIdle()
            val line = vm.trace.watch?.lane(0)?.line ?: continue
            if (line > 0) assertTrue(lines[line - 1].isNotBlank(), "step $step is on visible line $line")
        }
    }

    /**
     * Audit 11: on `first-occurrence` the lanes run different statements at the split, so the engine's sentence quotes
     * the sealed Reference's statement. While the case is open a person never sees sealed source: the quote is hidden
     * exactly as the Detective's `first_divergence` hides it. Once the case is closed the statement shows.
     */
    @Test
    fun `a sealed lane's diverging statement is hidden until the case is closed`() = runTest {
        suspend fun splitText(closed: Boolean): String {
            val db = FakeBenchDatabase()
            val cases = db.caseRepository(main)
            val spec = CaseFixtures.loadSpec("first-occurrence")
            cases.install(spec, CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 0, createdAt = 0).getOrThrow()
            if (closed) cases.markClosed("first-occurrence", at = 5, efficiency = null).getOrThrow()
            val witnesses = db.witnessRepository(main)
            val probe = assertNotNull(spec.manifest.referenceWitness)
            witnesses.save(
                Witness(
                    id = WITNESS_ID,
                    caseId = "first-occurrence",
                    sessionId = "s1",
                    probe = probe,
                    minimalProbe = probe,
                    isMinimal = true,
                    splitKind = SplitKind.OUTPUT,
                    partitionSignature = "0|1",
                    reductionEvaluations = 0,
                    createdAt = 1,
                ),
            ).getOrThrow()
            val vm = ReplayViewModel(WITNESS_ID, witnesses, cases, BenchEngine(), engineDispatcher = main)
            advanceUntilIdle()
            return assertNotNull(vm.trace.split).text
        }

        val open = splitText(closed = false)
        assertEquals("ran different statements: `while (lo <= hi)` (line 4) vs `sealed` (line 4)", open)
        assertFalse("found" in open, open)
        val closed = splitText(closed = true)
        assertTrue(closed.startsWith("ran different statements: `while (lo <= hi)` (line 4) vs `"), closed)
        assertFalse("`sealed`" in closed, closed)
    }

    @Test
    fun `a missing witness is reported`() = runTest {
        val vm = opened(witnessId = "nope")

        assertFalse(vm.uiState.value.loading)
        assertNotNull(vm.uiState.value.error)
        assertNull(vm.uiState.value.trace)
    }

    private companion object {
        const val WITNESS_ID = "s1#w1"
    }
}
