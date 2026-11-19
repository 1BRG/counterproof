@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.corpus.GhostJson
import dev.counterproof.app.data.corpus.GhostScript
import dev.counterproof.app.data.corpus.GhostStep
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.readBundledBytes
import dev.counterproof.app.presentation.BenchAppEnv.Companion.freshSettings
import dev.counterproof.app.presentation.BenchAppEnv.Companion.record
import dev.counterproof.app.presentation.screens.bench.BenchEffect
import dev.counterproof.app.presentation.screens.bench.BenchPanel
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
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
 * The first-launch ghost (feature F16, Section 1.2 "The judge's first 15 seconds") on the real engine, the real
 * `longest-run` case and the real bundled `files/ghosts/longest-run.json`.
 */
class GhostReplayTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(main)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private suspend fun bundledScript(): GhostScript = GhostJson.decode(readBundledBytes(GhostScript.pathFor("longest-run")).decodeToString())

    private suspend fun TestScope.env(introSeen: Boolean = false, reduceMotion: Boolean = false): BenchAppEnv {
        val settings = freshSettings()
        settings.update { it.copy(introSeen = introSeen, reduceMotion = reduceMotion) }
        return BenchAppEnv(main, settings).also { it.installLongestRun() }
    }

    private fun ints(vararg xs: Int) = ProbeValue.IntArrV(xs.toList())

    private fun BenchUiState.array(): List<Int> = (params.single().value as ProbeValue.IntArrV).values

    private fun BenchAppEnv.assertNothingStored() {
        assertTrue(db.sessions.value.isEmpty(), "sessions: ${db.sessions.value.keys}")
        assertTrue(db.attempts.value.isEmpty(), "attempts: ${db.attempts.value.keys}")
        assertTrue(db.witnesses.value.isEmpty(), "witnesses: ${db.witnesses.value.keys}")
        assertTrue(db.ratingRows.value.isEmpty(), "ratings: ${db.ratingRows.value}")
        assertTrue(db.capsules.value.isEmpty())
    }

    @Test
    fun `scripts round-trip through JSON and the bundled ghost fits the blueprint`() = runTest {
        val script = GhostScript(
            caseId = "longest-run",
            steps = listOf(
                GhostStep.Banner(0, "Watch"),
                GhostStep.SetProbe(0, Probe(ints(1, 2, 3))),
                GhostStep.Drag(100, 300, param = 0, index = 1, from = 2, to = 1),
                GhostStep.Commit(500),
                GhostStep.Reduce(600),
                GhostStep.Banner(900, "Your turn"),
            ),
        )
        val json = GhostJson.encode(script)
        assertTrue("\"type\":\"drag\"" in json && "\"type\":\"ints\"" in json, json)
        assertEquals(script, GhostJson.decode(json))
        assertEquals(900, script.durationMs)
        assertEquals(Probe(ints(1, 2, 3)), script.openingProbe)

        val bundled = bundledScript()
        assertEquals(GhostScript.INTRO_CASE_ID, bundled.caseId)
        assertEquals(bundled, GhostJson.decode(GhostJson.encode(bundled)))
        assertTrue(bundled.durationMs <= 10_000, "scripted ${bundled.durationMs} ms")
        val opening = assertNotNull(bundled.openingProbe)
        assertEquals(9, (opening.values.single() as ProbeValue.IntArrV).values.size)
        val case = CaseFixtures.compile(CaseFixtures.loadSpec("longest-run"))
        assertNull(CaseFixtures.engine.run(case, opening).split, "the ghost starts on a probe that does not split")
        assertEquals("Your turn", (bundled.steps.last() as GhostStep.Banner).text)
    }

    @Test
    fun `first launch plays the real engine to a split, reduces to 0 0 and ends on Your turn without storing anything`() = runTest {
        val e = env()
        val vm = e.newBench()
        val (states, effects) = record(vm)
        val start = currentTime
        var yourTurnAt = -1L
        e.holder.open("longest-run")
        runCurrent()
        while (vm.uiState.value.ghost?.text != "Your turn") {
            advanceTimeBy(50)
            runCurrent()
            assertTrue(currentTime - start < 20_000, "the ghost never finished")
        }
        yourTurnAt = currentTime - start
        advanceUntilIdle()

        val ghostStates = states.filter { it.ghost != null }
        // The Gauge moved under the ghost's drags: real readings below a split, then a split at 1.0.
        assertTrue(ghostStates.any { !it.gauge.split && it.gauge.proximity > 0f && it.gauge.proximity < 1f }, "no partial Gauge reading")
        val splitState = ghostStates.first { it.split != null }
        assertEquals(listOf(7, 3, 3, 9, 4, 2, 8, 1, 6), splitState.array(), "a[2] dropped level with a[1]")
        assertTrue(splitState.gauge.split)
        assertEquals(1f, splitState.gauge.proximity)
        assertTrue(splitState.split!!.text.startsWith("Suspect 3 · Reference 2"), splitState.split!!.text)
        // The real reduction, frame by frame, from nine elements to [0, 0].
        val frames = ghostStates.mapNotNull { it.reduction }.distinct()
        assertTrue(frames.size > 2, "frames: ${frames.size}")
        assertEquals(9, frames.first().fromElements)
        val last = frames.last()
        assertTrue(last.done && last.minimal)
        assertEquals(Probe(ints(0, 0)), last.probe)

        val end = vm.uiState.value
        assertEquals("Your turn", end.ghost?.text)
        assertEquals(listOf(0, 0), end.array())
        assertTrue(end.gauge.split, "the Gauge reads the reduced witness")
        assertTrue(yourTurnAt <= GhostScript.MAX_DURATION_MS, "the ghost took $yourTurnAt ms")
        assertTrue(end.history.isEmpty() && end.witness == null && end.debrief == null)
        assertTrue(effects.none { it is BenchEffect.Haptic }, "the ghost never vibrates the phone")
        assertTrue(effects.none { it is BenchEffect.OpenDebrief })
        e.assertNothingStored()
        assertTrue(e.settings.current().introSeen)
        assertEquals(1500.0, e.settings.current().rigor.rating)
    }

    @Test
    fun `the ghost never plays again once seen, nor with reduced motion`() = runTest {
        val first = env()
        val firstVm = first.newBench()
        first.holder.open("longest-run")
        advanceUntilIdle()
        assertEquals("Your turn", firstVm.uiState.value.ghost?.text)
        assertTrue(first.settings.current().introSeen)

        // Second launch: a new Bench over the same settings.
        val second = BenchAppEnv(main, first.settings).also { it.installLongestRun() }
        val secondVm = second.newBench()
        val (secondStates, _) = record(secondVm)
        second.holder.open("longest-run")
        advanceUntilIdle()
        assertTrue(secondStates.none { it.ghost != null })
        assertEquals(listOf(0), secondVm.uiState.value.array(), "the Bench opens on the empty probe")

        val calm = env(reduceMotion = true)
        val calmVm = calm.newBench()
        val (calmStates, _) = record(calmVm)
        calm.holder.open("longest-run")
        advanceUntilIdle()
        assertTrue(calmStates.none { it.ghost != null })
        assertFalse(calm.settings.current().introSeen, "reduced motion skips the ghost without marking it seen")
    }

    @Test
    fun `a drag mid-replay takes over at once and keeps the user's edit`() = runTest {
        val e = env()
        val vm = e.newBench()
        e.holder.open("longest-run")
        advanceTimeBy(1_500) // inside the first drag
        runCurrent()
        assertNotNull(vm.uiState.value.ghost)
        val mine = ints(7, 3, 5, 9, 4, 7, 8, 1, 1)

        vm.onUiEvent(BenchUiEvent.ProbeChanged(0, mine))
        advanceUntilIdle()

        val s = vm.uiState.value
        assertNull(s.ghost)
        assertNull(s.split)
        assertNull(s.reduction)
        assertEquals(mine, s.params.single().value, "the ghost never touched the builder again")
        assertFalse(s.canUndo, "the ghost left no undo history")
        assertTrue(e.settings.current().introSeen)
        e.assertNothingStored()

        vm.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.history.size, "the user's own release is the first probe")
        assertEquals(1, e.db.attempts.value.size)
    }

    @Test
    fun `a tap on the final banner gives back a clean Bench on the opening probe`() = runTest {
        val e = env()
        val vm = e.newBench()
        e.holder.open("longest-run")
        advanceUntilIdle()
        assertEquals("Your turn", vm.uiState.value.ghost?.text)

        vm.onUiEvent(BenchUiEvent.GhostSkipped)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertNull(s.ghost)
        assertNull(s.split)
        assertNull(s.reduction)
        assertEquals(bundledScript().openingProbe!!.values.single(), s.params.single().value)
        assertFalse(s.gauge.split)
        e.assertNothingStored()
    }

    @Test
    fun `any input cancels the ghost cleanly`() = runTest {
        val inputs = listOf(
            BenchUiEvent.GhostSkipped,
            BenchUiEvent.ProbeCommitted,
            BenchUiEvent.BrushApplied(0, "single"),
            BenchUiEvent.RunPressed,
            BenchUiEvent.ReducePressed,
            BenchUiEvent.SealPressed(),
            BenchUiEvent.Undo,
            BenchUiEvent.Redo,
            BenchUiEvent.RevealGate,
            BenchUiEvent.LaneSelected(1),
            BenchUiEvent.PanelSelected(BenchPanel.Source),
        )
        for (input in inputs) {
            for (at in listOf(500L, 3_800L, 5_000L)) { // before the drags, around the commit, during the reduction
                val e = env()
                val vm = e.newBench()
                e.holder.open("longest-run")
                advanceTimeBy(at)
                runCurrent()
                assertNotNull(vm.uiState.value.ghost, "$input at $at: still playing")

                vm.onUiEvent(input)
                val ghostFrames = vm.uiState.value
                advanceUntilIdle()

                val s = vm.uiState.value
                assertNull(ghostFrames.ghost, "$input at $at: the banner goes at once")
                assertNull(s.ghost, "$input at $at")
                assertNull(s.reduction, "$input at $at: no ghost reduction left")
                assertNull(s.split, "$input at $at: no ghost split left")
                assertTrue(e.settings.current().introSeen, "$input at $at")
                assertTrue(e.db.witnesses.value.isEmpty(), "$input at $at: the ghost stored a witness")
                assertTrue(e.db.ratingRows.value.isEmpty(), "$input at $at: the ghost rated")
                // Only a run the user asked for may open a session, holding exactly the user's probes.
                val attempts = e.db.attempts.value.values
                val expected = if (input == BenchUiEvent.RunPressed || input is BenchUiEvent.BrushApplied) 1 else 0
                assertEquals(expected, attempts.size, "$input at $at: ${attempts.map { it.probeJson }}")
            }
        }
    }
}
