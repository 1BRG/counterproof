@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.presentation.screens.bench.BenchBusy
import dev.counterproof.app.presentation.screens.bench.BenchEffect
import dev.counterproof.app.presentation.screens.bench.BenchPanel
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchViewModel
import dev.counterproof.app.presentation.screens.bench.HapticKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import kotlin.time.TestTimeSource

/**
 * The Bench loop end to end on the real engine and the real `longest-run` case, with in-memory DAOs behind the real
 * repositories: open, drag (Gauge only), commit (stored and graded), split, reduce, store the witness.
 */
class BenchViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Env(val vm: BenchViewModel, val db: FakeBenchDatabase, val holder: BenchSessionHolder, val settings: SettingsRepository, val effects: List<BenchEffect>)

    private suspend fun TestScope.env(install: Boolean = true): Env {
        val db = FakeBenchDatabase()
        val cases = db.caseRepository(main)
        if (install) cases.install(CaseFixtures.loadSpec("longest-run"), CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 0, createdAt = 0).getOrThrow()
        var ids = 0
        var now = 1_000L
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val holder = BenchSessionHolder()
        val vm = BenchViewModel(
            sessionHolder = holder,
            cases = cases,
            engine = BenchEngine(),
            sessions = db.sessionRepository(main, clock = { now }, newId = { "s${++ids}" }),
            witnesses = db.witnessRepository(main),
            settings = settings,
            engineDispatcher = main,
            clock = { now++ },
            timeSource = TestTimeSource(),
            reductionFrameMillis = 0,
        )
        val effects = mutableListOf<BenchEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        return Env(vm, db, holder, settings, effects)
    }

    private suspend fun TestScope.opened(): Env = env().also {
        it.holder.open("longest-run")
        advanceUntilIdle()
    }

    private fun ints(vararg xs: Int) = ProbeValue.IntArrV(xs.toList())

    private fun Env.send(vararg events: BenchUiEvent) = events.forEach(vm::onUiEvent)

    @Test
    fun `with no case open the bench is empty`() = runTest {
        val e = env()
        advanceUntilIdle()

        assertTrue(e.vm.uiState.value.isEmpty)
    }

    @Test
    fun `opening a case loads the header, lanes, the empty probe and a reading`() = runTest {
        val e = opened()
        val s = e.vm.uiState.value

        assertFalse(s.loading)
        assertEquals("Longest increasing run", s.case?.title)
        assertEquals(listOf("Suspect", "Reference"), s.lanes.map { it.label })
        assertTrue(s.lanes[0].lines.first().startsWith("fun solve"))
        assertTrue(s.lanes[1].lines.isEmpty(), "a sealed lane shows no source")
        assertEquals(ints(0), s.params.single().value)
        assertEquals("all-equal", s.params.single().brushes.first().id, "featured brushes come first")
        assertEquals(TargetKind.Authored, s.gauge.targetKind)
        assertEquals(2, s.gauge.gateCount)
        assertTrue(s.history.isEmpty())
        assertEquals("longest-run", e.settings.current().lastCaseId)
    }

    @Test
    fun `dragging only moves the gauge and ticks as a gate passes`() = runTest {
        val e = opened()

        e.send(BenchUiEvent.ProbeChanged(0, ints(3, 9, 4)))
        advanceUntilIdle()

        val s = e.vm.uiState.value
        assertEquals(ints(3, 9, 4), s.params.single().value)
        assertEquals(0.88f, s.gauge.proximity, 0.01f) // the blueprint's worked example
        assertEquals(1, s.gauge.gateIndex)
        assertEquals(5, s.gauge.gateLine)
        assertTrue(s.history.isEmpty(), "a drag is not a probe")
        assertTrue(e.db.attempts.value.isEmpty())
        assertTrue(BenchEffect.Haptic(HapticKind.GateTick) in e.effects)
    }

    @Test
    fun `releasing commits one stored, graded attempt and an unchanged release does not`() = runTest {
        val e = opened()

        e.send(BenchUiEvent.ProbeChanged(0, ints(3, 9, 4)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        e.send(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val s = e.vm.uiState.value
        assertEquals(1, s.history.size)
        assertEquals(AttemptGrade.Advance, s.history.single().grade)
        assertTrue(s.history.single().isCurrent)
        val stored = e.db.attempts.value.values.single()
        assertEquals(SessionRepository.attemptId("s1", 1), stored.id)
        assertEquals("Advance", stored.grade)
        assertEquals(Probe(ints(3, 9, 4)), ProbeJson.decode(stored.probeJson))
        val session = e.db.sessions.value.getValue("s1")
        assertEquals("longest-run", session.caseId)
        assertEquals(1, session.probesTotal)
        assertEquals(1, session.probesValid)
        assertTrue(s.canUndo)
        assertEquals(BenchBusy.Idle, s.busy)
    }

    @Test
    fun `a release while a commit is running is recorded once that run finishes`() = runTest {
        val e = opened()

        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 2)), BenchUiEvent.ProbeCommitted)
        assertEquals(BenchBusy.Running, e.vm.uiState.value.busy)
        e.send(BenchUiEvent.ProbeChanged(0, ints(4, 2)), BenchUiEvent.ProbeCommitted) // dragged and released mid-run
        advanceUntilIdle()

        val stored = e.db.attempts.value.values.sortedBy { it.ordinal }.map { ProbeJson.decode(it.probeJson) }
        assertEquals(listOf(Probe(ints(1, 2)), Probe(ints(4, 2))), stored)
        assertEquals(listOf(false, true), e.vm.uiState.value.history.map { it.isCurrent })
        assertEquals(BenchBusy.Idle, e.vm.uiState.value.busy)
    }

    @Test
    fun `a finished commit does not overwrite the gauge of the probe being dragged`() = runTest {
        val e = opened()

        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 2)), BenchUiEvent.ProbeCommitted)
        e.send(BenchUiEvent.ProbeChanged(0, ints(3, 9, 4))) // a new drag starts while the commit runs
        advanceUntilIdle()

        val s = e.vm.uiState.value
        assertEquals(1, s.history.size)
        assertEquals(ints(3, 9, 4), s.params.single().value)
        assertEquals(0.88f, s.gauge.proximity, 0.01f, "the gauge reads the probe on the builder, not the committed one")
    }

    @Test
    fun `a split is reduced to the minimal witness and stored`() = runTest {
        val e = opened()

        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val s = e.vm.uiState.value
        assertNotNull(s.split)
        assertEquals(BenchBusy.Idle, s.busy)
        assertEquals(AttemptGrade.Witness, s.history.single().grade, "a witness that shrinks is not minimal")
        val reduction = assertNotNull(s.reduction)
        assertTrue(reduction.done)
        assertTrue(reduction.minimal)
        assertEquals(9, reduction.fromElements)
        assertEquals(2, reduction.toElements)
        val witness = assertNotNull(s.witness)
        assertEquals("[0, 0]", witness.minimalText)
        assertTrue(witness.minimal)
        assertEquals(ints(0, 0), s.params.single().value, "the builder shows the reduced witness")
        assertFalse(s.canReduce)

        val stored = e.db.witnesses.value.values.single()
        assertEquals("longest-run", stored.caseId)
        assertEquals("s1", stored.sessionId)
        assertTrue(stored.isMinimal)
        assertEquals("OUTPUT", stored.splitKind)
        assertEquals(Probe(ints(0, 0)), ProbeJson.decode(stored.minimalProbeJson))
        assertEquals(Probe(ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), ProbeJson.decode(stored.probeJson))
        assertTrue(BenchEffect.Haptic(HapticKind.SplitConfirm) in e.effects)
    }

    @Test
    fun `running the reduced witness grades it a minimal witness`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        e.send(BenchUiEvent.RunPressed)
        advanceUntilIdle()

        val history = e.vm.uiState.value.history
        assertEquals(listOf(AttemptGrade.Witness, AttemptGrade.MinimalWitness), history.map { it.grade })
        assertEquals("MinimalWitness", e.db.attempts.value.getValue("s1#2").grade)
        assertEquals(2, e.db.witnesses.value.size)
    }

    @Test
    fun `an out of contract probe is graded, named and rejected with a haptic`() = runTest {
        val e = opened()

        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 5000)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val s = e.vm.uiState.value
        assertEquals(AttemptGrade.OutOfContract, s.history.single().grade)
        assertEquals("values must be within -1000..1000", s.contractMessage)
        assertEquals(TargetKind.Contract, s.gauge.targetKind)
        assertNull(s.split)
        assertTrue(BenchEffect.Haptic(HapticKind.ContractReject) in e.effects)
        assertEquals(0, e.db.sessions.value.getValue("s1").probesValid)
    }

    @Test
    fun `undo and redo move between committed probes without recording attempts`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 2)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        e.send(BenchUiEvent.ProbeChanged(0, ints(5, 2)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        e.send(BenchUiEvent.Undo)
        advanceUntilIdle()
        assertEquals(ints(1, 2), e.vm.uiState.value.params.single().value)
        assertTrue(e.vm.uiState.value.canRedo)

        e.send(BenchUiEvent.Redo)
        advanceUntilIdle()
        assertEquals(ints(5, 2), e.vm.uiState.value.params.single().value)
        assertFalse(e.vm.uiState.value.canRedo)
        assertEquals(2, e.db.attempts.value.size)
    }

    @Test
    fun `a brush applies, commits and records the brush`() = runTest {
        val e = opened()

        e.send(BenchUiEvent.BrushApplied(0, "all-equal"))
        advanceUntilIdle()

        val attempt = e.db.attempts.value.values.single()
        assertEquals("all-equal", attempt.viaBrush)
        val value = ProbeJson.decode(attempt.probeJson).values.single() as ProbeValue.IntArrV
        assertEquals(8, value.values.size)
        assertEquals(1, value.values.toSet().size)
        assertNotNull(e.vm.uiState.value.split, "an all-equal run splits longest-run")
    }

    @Test
    fun `history selection restores a probe without committing it`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 2)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        e.send(BenchUiEvent.ProbeChanged(0, ints(4, 2)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        e.send(BenchUiEvent.HistorySelected(1))
        advanceUntilIdle()

        val s = e.vm.uiState.value
        assertEquals(ints(1, 2), s.params.single().value)
        assertEquals(listOf(true, false), s.history.map { it.isCurrent })
        assertEquals(2, e.db.attempts.value.size)
    }

    @Test
    fun `panel, lane and visibility selection update the state`() = runTest {
        val e = opened()

        e.send(BenchUiEvent.PanelSelected(BenchPanel.Source), BenchUiEvent.LaneSelected(1), BenchUiEvent.LaneVisibilityToggled(1))
        advanceUntilIdle()
        val s = e.vm.uiState.value
        assertEquals(BenchPanel.Source, s.panel)
        assertEquals(1, s.selectedLane)
        assertEquals(listOf(true, false), s.lanes.map { it.visible })

        e.send(BenchUiEvent.LaneVisibilityToggled(0))
        advanceUntilIdle()
        assertEquals(listOf(true, false), e.vm.uiState.value.lanes.map { it.visible }, "the last visible lane stays visible")
    }

    @Test
    fun `abandoning finishes the session and empties the bench`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 2)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        e.send(BenchUiEvent.AbandonCase)
        advanceUntilIdle()

        assertEquals("ABANDONED", e.db.sessions.value.getValue("s1").outcome)
        assertNull(e.holder.openCaseId.value)
        assertTrue(e.vm.uiState.value.isEmpty)
    }

    @Test
    fun `a case that is not installed shows an error`() = runTest {
        val e = env(install = false)
        e.holder.open("longest-run")
        advanceUntilIdle()

        val s = e.vm.uiState.value
        assertFalse(s.loading)
        assertNotNull(s.error)
        assertNull(s.case)
    }
}
