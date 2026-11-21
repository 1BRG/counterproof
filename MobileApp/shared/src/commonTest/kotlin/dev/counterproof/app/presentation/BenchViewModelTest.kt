@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.InspectorRequest
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.LaneInfo
import dev.counterproof.app.domain.model.LaneStatus
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.slice.InputRef
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchBusy
import dev.counterproof.app.presentation.screens.bench.BenchEffect
import dev.counterproof.app.presentation.screens.bench.BenchPanel
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchViewModel
import dev.counterproof.app.presentation.screens.bench.HapticKind
import dev.counterproof.app.presentation.screens.bench.InspectorTab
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

    private companion object {
        /** Day 100 in epoch millis, so Glicko-2 periods are well defined. */
        const val DAY_100 = 100L * 86_400_000L
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Env(
        val vm: BenchViewModel,
        val db: FakeBenchDatabase,
        val holder: BenchSessionHolder,
        val settings: SettingsRepository,
        val effects: List<BenchEffect>,
    )

    private suspend fun TestScope.env(
        install: Boolean = true,
        autoReduce: Boolean = true,
        extraCases: List<String> = emptyList(),
        reductionFrameMillis: Long = 0,
    ): Env {
        val db = FakeBenchDatabase()
        val cases = db.caseRepository(main)
        if (install) {
            cases.install(CaseFixtures.loadSpec("longest-run"), CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 0, createdAt = 0).getOrThrow()
            extraCases.forEachIndexed { i, id ->
                cases.install(CaseFixtures.loadSpec(id), CaseSource.BUNDLED, corpusVersion = 1, sortOrder = i + 1, createdAt = 0).getOrThrow()
            }
        }
        var ids = 0
        var now = DAY_100
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val holder = BenchSessionHolder()
        val engine = BenchEngine()
        val sessions = db.sessionRepository(main, clock = { now }, newId = { "s${++ids}" })
        val witnesses = db.witnessRepository(main)
        val ratings = db.ratingRepository(main, settings)
        val capsules = db.capsuleRepository(main)
        val vm = BenchViewModel(
            sessionHolder = holder,
            cases = cases,
            engine = engine,
            sessions = sessions,
            witnesses = witnesses,
            concludeSession = ConcludeSessionUseCase(sessions, witnesses, cases, ratings),
            sealWitness = SealWitnessUseCase(
                cases = cases,
                witnesses = witnesses,
                capsules = capsules,
                engine = engine,
                engineDispatcher = main,
                platform = "desktop-jvm",
                clock = { now },
                newId = { "cap${++ids}" },
            ),
            settings = settings,
            engineDispatcher = main,
            clock = { now++ },
            timeSource = TestTimeSource(),
            reductionFrameMillis = reductionFrameMillis,
            autoReduce = autoReduce,
            // The first-launch ghost has its own tests (GhostReplayTest); these drive the Bench directly.
            readBytes = { error("no ghost in BenchViewModelTest") },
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
    fun `committing a probe records its trace and fills the visible lanes' line heat`() = runTest {
        val e = opened()
        assertNull(e.vm.uiState.value.trace, "nothing is recorded before a commit")

        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 2)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val s = e.vm.uiState.value
        val trace = assertNotNull(s.trace)
        assertEquals(listOf("Suspect", "Reference"), trace.lanes.map { it.label })
        assertTrue(trace.scrubbable)
        assertNull(trace.split, "[1, 2] does not diverge")
        assertEquals(trace.maxSteps, trace.playhead, "without a divergence the playhead starts at the end")
        assertTrue(s.lanes[0].lineHeat.isNotEmpty() && s.lanes[0].lineHeat.max() == 1f)
        assertTrue(s.lanes[1].lineHeat.isEmpty(), "a sealed lane gets no line heat")
        assertEquals("2", trace.lanes[0].output)
        assertNotNull(trace.watch?.lane(0))
    }

    @Test
    fun `a split records the minimal witness, and the slice outlines its inputs in the builder`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val s = e.vm.uiState.value
        val trace = assertNotNull(s.trace)
        assertEquals(ints(0, 0), s.params.single().value)
        assertEquals(4L, trace.split?.step, "the minimal witness diverges at step 4")
        assertEquals(4L, trace.playhead)
        assertEquals(4L, s.split?.step, "the Bench split gains the divergence step")
        assertEquals(5, s.split?.line, "line 6 of lane_0.kite, numbered without its `//@target` line")
        assertTrue(s.builderHighlight.isEmpty(), "the Slice starts off")

        e.send(BenchUiEvent.TraceToggleSlice)
        advanceUntilIdle()
        val highlight = e.vm.uiState.value.builderHighlight
        assertTrue(InputRef(0, 0) in highlight && InputRef(0, 1) in highlight, "the builder outlines a[0] and a[1]: $highlight")
        assertTrue(5 in e.vm.uiState.value.trace?.slice?.lines.orEmpty(), "the source pane keeps the diverging line lit")

        e.send(BenchUiEvent.TraceSeek(1))
        advanceUntilIdle()
        assertEquals(1L, e.vm.uiState.value.trace?.playhead)
        assertEquals(2, e.vm.uiState.value.trace?.watch?.lane(0)?.line)

        e.send(BenchUiEvent.TraceStepBy(1))
        advanceUntilIdle()
        assertEquals(2L, e.vm.uiState.value.trace?.playhead)

        e.send(BenchUiEvent.TraceJumpToSplit)
        advanceUntilIdle()
        assertEquals(4L, e.vm.uiState.value.trace?.playhead)
    }

    @Test
    fun `open replay pushes the route for a stored witness, or opens the inspector tab on expanded`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.OpenReplay(AppWindowClass.Compact))
        advanceUntilIdle()
        assertEquals(BenchPanel.Trace, e.vm.uiState.value.panel, "without a witness the trace panel opens")

        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        val witness = assertNotNull(e.vm.uiState.value.witness)

        e.send(BenchUiEvent.OpenReplay(AppWindowClass.Compact))
        e.send(BenchUiEvent.InspectorSelected(InspectorTab.Debrief), BenchUiEvent.OpenReplay(AppWindowClass.Expanded))
        advanceUntilIdle()

        assertTrue(BenchEffect.OpenReplay(witness.id) in e.effects)
        assertEquals(InspectorTab.Trace, e.vm.uiState.value.inspector)
    }

    @Test
    fun `a stale recording never replaces the trace of a newer probe`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 2)), BenchUiEvent.ProbeCommitted)
        e.send(BenchUiEvent.ProbeChanged(0, ints(5, 2)), BenchUiEvent.ProbeCommitted) // released while the first runs
        advanceUntilIdle()

        val trace = assertNotNull(e.vm.uiState.value.trace)
        assertEquals("1", trace.lanes[0].output, "[5, 2] has no increasing run longer than 1")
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

    // ── Epic 7B: conclusion, Debrief, Seal, Inspector ───────────────────────────

    @Test
    fun `a split concludes the session after auto-reduction, rates it, closes the case and opens the debrief`() = runTest {
        val e = opened()
        assertEquals(1500, e.vm.uiState.value.rigor.rating)

        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val s = e.vm.uiState.value
        val session = e.db.sessions.value.getValue("s1")
        assertEquals("WITNESS", session.outcome)
        assertNotNull(session.endedAt)
        assertNotNull(session.efficiency)
        assertEquals("s1", s.lastSessionId)
        val debrief = assertNotNull(s.debrief)
        assertEquals(session.efficiency, debrief.efficiency)
        assertEquals(1500, debrief.ratingBefore)
        assertTrue(debrief.ratingAfter!! > 1500, "a clean first-probe witness raises Rigor: ${debrief.ratingAfter}")
        assertEquals(debrief.ratingAfter, s.rigor.rating, "the Bench shows the new Rigor")
        assertTrue(s.case!!.closed, "a witness closes the case")
        assertTrue(s.lanes[1].lines.isNotEmpty(), "the sealed reference's source is revealed once the case closes")
        assertEquals(InspectorTab.Debrief, s.inspector)
        assertTrue(BenchEffect.OpenDebrief("s1") in e.effects)
        assertNotNull(e.db.cases.value.getValue("longest-run").closedAt)
        assertTrue(s.canSeal)
    }

    @Test
    fun `without auto-reduce a split concludes at once`() = runTest {
        val e = env(autoReduce = false)
        e.holder.open("longest-run")
        advanceUntilIdle()

        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val s = e.vm.uiState.value
        assertNull(s.reduction, "nothing was reduced")
        assertTrue(s.canReduce)
        assertEquals("WITNESS", e.db.sessions.value.getValue("s1").outcome)
        assertTrue(BenchEffect.OpenDebrief("s1") in e.effects)
        assertFalse(s.canSeal, "no witness is stored until a reduction")
    }

    @Test
    fun `the debrief row reopens the sheet, or the inspector tab on expanded`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.OpenDebrief(AppWindowClass.Compact))
        advanceUntilIdle()
        assertTrue(e.effects.none { it is BenchEffect.OpenDebrief }, "nothing to show before a conclusion")

        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        e.send(BenchUiEvent.InspectorSelected(InspectorTab.Trace), BenchUiEvent.OpenDebrief(AppWindowClass.Compact))
        advanceUntilIdle()
        assertEquals(2, e.effects.count { it == BenchEffect.OpenDebrief("s1") })

        e.send(BenchUiEvent.OpenDebrief(AppWindowClass.Expanded))
        assertEquals(InspectorTab.Debrief, e.vm.uiState.value.inspector)
    }

    @Test
    fun `seal produces a verified capsule and opens it`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        e.send(BenchUiEvent.SealPressed(AppWindowClass.Compact))
        assertEquals(BenchBusy.Sealing, e.vm.uiState.value.busy)
        advanceUntilIdle()

        val s = e.vm.uiState.value
        assertEquals(BenchBusy.Idle, s.busy)
        val capsuleId = assertNotNull(s.lastCapsuleId)
        assertTrue(BenchEffect.OpenCapsule(capsuleId) in e.effects)
        val stored = e.db.capsules.value.getValue(capsuleId)
        assertTrue(stored.verifiedHere, "sealing verifies at once: ${stored.verifyDetail}")
        assertEquals("longest-run", stored.caseId)
        assertEquals(s.witness?.id, stored.witnessId)
        assertTrue(stored.token.startsWith("cp1."))
    }

    @Test
    fun `seal on expanded shows the capsule in the inspector instead of pushing it`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        e.send(BenchUiEvent.SealPressed(AppWindowClass.Expanded))
        advanceUntilIdle()

        val s = e.vm.uiState.value
        assertEquals(InspectorTab.Capsule, s.inspector)
        assertNotNull(s.lastCapsuleId)
        assertTrue(e.effects.none { it is BenchEffect.OpenCapsule })
    }

    @Test
    fun `seal does nothing without a stored witness`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.SealPressed(AppWindowClass.Compact))
        advanceUntilIdle()

        assertFalse(e.vm.uiState.value.canSeal)
        assertTrue(e.db.capsules.value.isEmpty())
    }

    @Test
    fun `switching cases concludes the open session as abandoned through the use case`() = runTest {
        val e = env(extraCases = listOf("mean-empty"))
        e.holder.open("longest-run")
        advanceUntilIdle()
        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 2)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        e.holder.open("mean-empty")
        advanceUntilIdle()

        val session = e.db.sessions.value.getValue("s1")
        assertEquals("ABANDONED", session.outcome)
        assertNotNull(session.endedAt)
        assertEquals(0.0, session.score, "a session without a witness scores 0")
        assertNotNull(session.ratingAfter, "a session with probes is rated")
        assertTrue(e.db.ratingRows.value.any { it.sessionId == "s1" })
        assertNull(e.db.cases.value.getValue("longest-run").closedAt)
        assertEquals("mean-empty", e.vm.uiState.value.case?.id)
    }

    @Test
    fun `switching away from a case without probes closes nothing and rates nothing`() = runTest {
        val e = env(extraCases = listOf("mean-empty"))
        e.holder.open("longest-run")
        advanceUntilIdle()

        e.holder.open("mean-empty")
        advanceUntilIdle()

        assertTrue(e.db.sessions.value.isEmpty(), "no probe, no session")
        assertTrue(e.db.ratingRows.value.isEmpty())
    }

    @Test
    fun `abandoning a case concludes once, even when the bench then empties`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 2)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        e.send(BenchUiEvent.AbandonCase)
        advanceUntilIdle()

        assertEquals("ABANDONED", e.db.sessions.value.getValue("s1").outcome)
        assertEquals(2, e.db.ratingRows.value.size, "one Rigor row and one Resilience row")
    }

    @Test
    fun `inspector requests from the router select the debrief and capsule tabs`() = runTest {
        val e = opened()

        e.holder.inspect(InspectorRequest.Capsule("cap-x"))
        advanceUntilIdle()
        assertEquals(InspectorTab.Capsule, e.vm.uiState.value.inspector)
        assertEquals("cap-x", e.vm.uiState.value.lastCapsuleId)
        assertNull(e.holder.inspectorRequest.value, "the request is consumed")

        e.holder.inspect(InspectorRequest.Debrief("s9"))
        advanceUntilIdle()
        assertEquals(InspectorTab.Debrief, e.vm.uiState.value.inspector)
        assertEquals("s9", e.vm.uiState.value.lastSessionId)
    }

    @Test
    fun `ctrl+o asks for the capsule import screen`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ImportCapsule)
        advanceUntilIdle()
        assertTrue(BenchEffect.OpenCapsule("") in e.effects)
    }

    // ── Audit of Epic 7 ─────────────────────────────────────────────────────────

    @Test
    fun `the source never shows a target directive and the gate line points at the guarded statement`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(3, 9, 4)))
        advanceUntilIdle()

        val s = e.vm.uiState.value
        val lines = s.lanes[0].lines
        assertTrue(lines.none { "@target" in it }, "Section 6.2: no //@target on screen: $lines")
        assertEquals(CaseFixtures.loadSpec("longest-run").laneSources[0].trimEnd().lines().size - 1, lines.size, "only the directive line goes")
        // The gate is the //@target on line 5 of lane_0.kite; it lights the `if` it guards (line 6 there, 5 on screen).
        val gate = assertNotNull(s.gauge.gateLine)
        assertEquals("if (a[i] >= a[i - 1]) {", lines[gate - 1].trim())

        // Closing the case reveals the sealed reference, also without directives, and the trace uses visible numbers.
        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        val closed = e.vm.uiState.value
        assertTrue(closed.lanes.all { lane -> lane.lines.none { "@target" in it } })
        assertEquals(lines.size, closed.lanes[0].lineHeat.size, "line heat is indexed by visible line")
        val trace = assertNotNull(closed.trace)
        assertTrue(trace.lanes[0].lineCounts.keys.all { it in 1..lines.size }, "counts name visible lines: ${trace.lanes[0].lineCounts}")
        assertEquals("if (a[i] >= a[i - 1]) {", lines[assertNotNull(closed.split?.line) - 1].trim())
        assertEquals("if (a[i] >= a[i - 1]) {", lines[assertNotNull(trace.watch?.lane(0)?.line) - 1].trim(), "the playhead sits on the split")
    }

    @Test
    fun `leaving a case mid-reduction still stores the witness before the session concludes`() = runTest {
        val e = env(extraCases = listOf("mean-empty"), reductionFrameMillis = 220)
        e.holder.open("longest-run")
        advanceUntilIdle()
        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        runCurrent() // the split commits and the paced reduction starts
        assertEquals(BenchBusy.Reducing, e.vm.uiState.value.busy)

        e.holder.open("mean-empty") // the Docket opens another case mid-reduction
        advanceUntilIdle()

        val session = e.db.sessions.value.getValue("s1")
        assertEquals("WITNESS", session.outcome, "the split still solves the case")
        val witness = e.db.witnesses.value.values.singleOrNull()
        assertNotNull(witness, "the witness the reduction was working on is kept, so Debrief and Seal have it")
        assertEquals("s1", witness.sessionId)
        assertFalse(witness.isMinimal, "an interrupted reduction is never minimal")
        assertEquals(Probe(ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), ProbeJson.decode(witness.probeJson))
        assertEquals("mean-empty", e.vm.uiState.value.case?.id)
    }

    @Test
    fun `an inspector replay request for another witness pushes the replay instead of showing this trace`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        e.send(BenchUiEvent.InspectorSelected(InspectorTab.Debrief))
        val own = assertNotNull(e.vm.uiState.value.witness).id

        // A Debrief opened from the Ledger (another case's session) asks to replay its witness.
        e.holder.inspect(InspectorRequest.Replay("other#w1"))
        advanceUntilIdle()
        assertTrue(BenchEffect.OpenReplay("other#w1") in e.effects)
        assertEquals(InspectorTab.Debrief, e.vm.uiState.value.inspector, "the Bench trace is not this witness's")
        assertNull(e.holder.inspectorRequest.value, "the request is consumed")

        e.holder.inspect(InspectorRequest.Replay(own))
        advanceUntilIdle()
        assertEquals(InspectorTab.Trace, e.vm.uiState.value.inspector)
        assertFalse(BenchEffect.OpenReplay(own) in e.effects)
    }

    /**
     * Audit 11: a Detective evidence link on the Bench's own witness asked for the moment the witness appears (its
     * recording still loading) used to seek the old trace; the load then reset the playhead to the divergence.
     */
    @Test
    fun `an evidence step requested while the witness's trace loads lands once it is on screen`() = runTest {
        val e = opened()
        // The request goes out inside the very update that shows the witness, before its recording is loaded.
        var asked = false
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            e.vm.uiState.collect { s ->
                val id = s.witness?.id
                if (id != null && !asked) {
                    asked = true
                    e.holder.inspect(InspectorRequest.Replay(id, initialStep = 2))
                }
            }
        }
        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        assertTrue(asked)
        val trace = assertNotNull(e.vm.uiState.value.trace)
        assertEquals(4L, trace.split?.step, "the witness's own recording is on screen")
        assertEquals(2L, trace.playhead, "the evidence step, not the divergence the load starts at")
    }

    /** Audit 11: once the Bench commits another probe, its Trace tab no longer shows the witness the evidence cites. */
    @Test
    fun `an evidence step on the own witness after another probe was committed pushes the witness replay`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        val own = assertNotNull(e.vm.uiState.value.witness).id
        e.send(BenchUiEvent.ProbeChanged(0, ints(1, 2, 3)), BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        val playhead = e.vm.uiState.value.trace?.playhead

        e.holder.inspect(InspectorRequest.Replay(own, initialStep = 2))
        advanceUntilIdle()

        assertTrue(BenchEffect.OpenReplay(own, 2) in e.effects, "the stored witness is replayed at its step: ${e.effects}")
        assertEquals(playhead, e.vm.uiState.value.trace?.playhead, "the trace of [1, 2, 3] is not moved")
    }

    @Test
    fun `an arbitrate case opens on the rulings tab, asks its rulings to fuzz and shows lanes struck in room at once`() = runTest {
        val e = env(extraCases = listOf("merge-intervals"))
        e.holder.open("merge-intervals")
        advanceUntilIdle()
        val s = e.vm.uiState.value
        assertTrue(s.isArbitrate)
        assertEquals(InspectorTab.Rulings, s.inspector, "the Expanded Inspector opens on the Rulings")
        assertTrue(s.lanes.none { it.struck })

        // F off Expanded: the Rulings (the single fuzzer owner) get the request and the route is pushed.
        e.send(BenchUiEvent.ToggleFuzz(AppWindowClass.Compact))
        advanceUntilIdle()
        assertEquals("merge-intervals", e.holder.fuzzToggle.value?.caseId)
        assertEquals(listOf<BenchEffect>(BenchEffect.OpenRulings("merge-intervals")), e.effects.filterIsInstance<BenchEffect.OpenRulings>())

        // F on Expanded: the Rulings tab, nothing pushed.
        e.send(BenchUiEvent.InspectorSelected(InspectorTab.Trace), BenchUiEvent.ToggleFuzz(AppWindowClass.Expanded))
        assertEquals(InspectorTab.Rulings, e.vm.uiState.value.inspector)
        assertEquals(1, e.effects.filterIsInstance<BenchEffect.OpenRulings>().size)
        e.send(BenchUiEvent.OpenRulings(AppWindowClass.Medium))
        assertEquals(2, e.effects.filterIsInstance<BenchEffect.OpenRulings>().size)

        // A ruling strikes a lane in Room: the Bench shows it struck without running a fuzzer of its own.
        e.db.caseRepository(main).setLaneStatus(LaneInfo.idOf("merge-intervals", 2), LaneStatus.STRUCK, "r1").getOrThrow()
        advanceUntilIdle()
        assertEquals(listOf(2), e.vm.uiState.value.lanes.filter { it.struck }.map { it.index })
        e.db.caseRepository(main).resetLaneStatuses("merge-intervals").getOrThrow()
        advanceUntilIdle()
        assertTrue(e.vm.uiState.value.lanes.none { it.struck })

        // Another case's Rulings are pushed, not shown in this Bench's tab.
        e.send(BenchUiEvent.InspectorSelected(InspectorTab.Trace))
        e.holder.inspect(InspectorRequest.Rulings("anagrams"))
        advanceUntilIdle()
        assertTrue(BenchEffect.OpenRulings("anagrams") in e.effects)
        assertEquals(InspectorTab.Trace, e.vm.uiState.value.inspector)
        e.holder.inspect(InspectorRequest.Rulings("merge-intervals"))
        advanceUntilIdle()
        assertEquals(InspectorTab.Rulings, e.vm.uiState.value.inspector)
    }

    @Test
    fun `the fuzz key and open rulings do nothing on a refute case`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.ToggleFuzz(AppWindowClass.Expanded), BenchUiEvent.OpenRulings(AppWindowClass.Compact))
        advanceUntilIdle()

        assertFalse(e.vm.uiState.value.isArbitrate)
        assertNull(e.holder.fuzzToggle.value)
        assertTrue(e.effects.none { it is BenchEffect.OpenRulings })
        assertEquals(InspectorTab.Trace, e.vm.uiState.value.inspector)
    }

    @Test
    fun `a stress case opens on the tunnel tab, opens the tunnel by window class and follows its closing live`() = runTest {
        val e = env(extraCases = listOf("quicksort-first-pivot"))
        e.holder.open("quicksort-first-pivot")
        advanceUntilIdle()
        var s = e.vm.uiState.value
        assertTrue(s.isStress)
        assertFalse(s.isArbitrate)
        assertEquals(InspectorTab.Tunnel, s.inspector, "the Expanded Inspector opens on the Wind Tunnel")
        assertFalse(assertNotNull(s.case).closed)

        // Off Expanded the Tunnel route is pushed; on Expanded the Inspector tab shows it and nothing is pushed.
        e.send(BenchUiEvent.OpenTunnel(AppWindowClass.Compact))
        advanceUntilIdle()
        assertEquals(listOf<BenchEffect>(BenchEffect.OpenTunnel("quicksort-first-pivot")), e.effects.filterIsInstance<BenchEffect.OpenTunnel>())
        e.send(BenchUiEvent.InspectorSelected(InspectorTab.Trace), BenchUiEvent.OpenTunnel(AppWindowClass.Expanded))
        assertEquals(InspectorTab.Tunnel, e.vm.uiState.value.inspector)
        assertEquals(1, e.effects.filterIsInstance<BenchEffect.OpenTunnel>().size)
        e.send(BenchUiEvent.OpenTunnel(AppWindowClass.Medium))
        assertEquals(2, e.effects.filterIsInstance<BenchEffect.OpenTunnel>().size)

        // Router requests: another case's Tunnel is pushed; this case's selects the tab.
        e.send(BenchUiEvent.InspectorSelected(InspectorTab.Trace))
        e.holder.inspect(InspectorRequest.Tunnel("string-build"))
        advanceUntilIdle()
        assertTrue(BenchEffect.OpenTunnel("string-build") in e.effects)
        assertEquals(InspectorTab.Trace, e.vm.uiState.value.inspector)
        e.holder.inspect(InspectorRequest.Tunnel("quicksort-first-pivot"))
        advanceUntilIdle()
        assertEquals(InspectorTab.Tunnel, e.vm.uiState.value.inspector)
        assertNull(e.holder.inspectorRequest.value, "the request was consumed")

        // The Tunnel concludes the case in Room: the Bench shows it closed with its new Resilience at once.
        val cases = e.db.caseRepository(main)
        cases.markClosed("quicksort-first-pivot", DAY_100, 80).getOrThrow()
        cases.updateResilience("quicksort-first-pivot", RatingSnapshot(1176.0, 75.0, 0.06)).getOrThrow()
        advanceUntilIdle()
        s = e.vm.uiState.value
        assertTrue(assertNotNull(s.case).closed)
        assertEquals(1176, s.case?.resilience)
    }

    @Test
    fun `open tunnel and tunnel requests do nothing for the bench on a refute case`() = runTest {
        val e = opened()
        e.send(BenchUiEvent.OpenTunnel(AppWindowClass.Compact), BenchUiEvent.OpenTunnel(AppWindowClass.Expanded))
        advanceUntilIdle()
        assertFalse(e.vm.uiState.value.isStress)
        assertTrue(e.effects.none { it is BenchEffect.OpenTunnel })
        assertEquals(InspectorTab.Trace, e.vm.uiState.value.inspector)

        // A Tunnel request for this Refute case is not shown in the Bench's tab: the route is pushed instead.
        e.holder.inspect(InspectorRequest.Tunnel("longest-run"))
        advanceUntilIdle()
        assertEquals(listOf<BenchEffect>(BenchEffect.OpenTunnel("longest-run")), e.effects.filterIsInstance<BenchEffect.OpenTunnel>())
        assertEquals(InspectorTab.Trace, e.vm.uiState.value.inspector)
    }
}
