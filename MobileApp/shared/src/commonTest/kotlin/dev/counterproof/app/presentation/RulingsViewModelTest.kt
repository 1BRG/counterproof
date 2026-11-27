@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import androidx.lifecycle.ViewModelStore
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.model.RulingDecision
import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv.Companion.ANAGRAMS
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv.Companion.MERGE
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.distill.KotlinTestEmitter
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.fuzz.EquivalenceClass
import dev.counterproof.app.engine.fuzz.FuzzEvent
import dev.counterproof.app.engine.fuzz.GuardFlag
import dev.counterproof.app.engine.fuzz.StopReason
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamSpec
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.Partition
import dev.counterproof.app.presentation.components.rulings.RulingText
import dev.counterproof.app.presentation.screens.rulings.LiveClasses
import dev.counterproof.app.presentation.screens.rulings.RulingsUiEvent
import dev.counterproof.app.presentation.screens.rulings.RulingsUiState
import dev.counterproof.app.presentation.screens.rulings.RulingsView
import dev.counterproof.app.presentation.screens.rulings.RulingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
import kotlin.time.AbstractLongTimeSource
import kotlin.time.Duration.Companion.minutes
import kotlin.time.DurationUnit

/**
 * The Rulings on real arbitrations of the bundled `merge-intervals` (A01) and `anagrams` (A04): the real fuzzer, the
 * real use cases and repositories over in-memory DAOs, small fuzz epochs (4 batches of 64) and a short epoch cap so a
 * run ends with `MaxEpochs`.
 */
class RulingsViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Every read advances 100 ms, so a run's executions per second are measurable. */
    private class SteppingTimeSource : AbstractLongTimeSource(DurationUnit.MILLISECONDS) {
        private var t = 0L
        override fun read(): Long {
            t += 100
            return t
        }
    }

    private class Env(val a: ArbitrateTestEnv, val settings: SettingsRepository) {
        val appUtil = RecordingAppUtil()
        val holder = BenchSessionHolder()

        fun viewModel(caseId: String, maxEpochs: Int = 8, withWitnesses: Boolean = false) = RulingsViewModel(
            caseId = caseId,
            arbitrate = a.arbitrate,
            rulings = a.rulings,
            distillSuite = a.distill,
            settings = settings,
            appUtil = appUtil,
            benchSession = holder,
            witnesses = if (withWitnesses) a.witnesses else null,
            timeSource = SteppingTimeSource(),
            clock = { a.now },
            configure = { it.copy(batchSize = 64, batchesPerEpoch = 4, maxEpochs = maxEpochs) },
            isDesktop = true,
        )
    }

    private suspend fun TestScope.env(vararg cases: String): Env {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val a = ArbitrateTestEnv(this)
        for (c in cases) a.install(c)
        return Env(a, settings)
    }

    /** Opens [caseId], fuzzes to the epoch cap and returns the ViewModel. */
    private suspend fun TestScope.fuzzed(e: Env, caseId: String, maxEpochs: Int = 8): RulingsViewModel {
        val vm = e.viewModel(caseId, maxEpochs)
        advanceUntilIdle()
        vm.onUiEvent(RulingsUiEvent.ToggleFuzz)
        advanceUntilIdle()
        return vm
    }

    private val RulingsViewModel.state: RulingsUiState get() = uiState.value

    /** The rows of live classes, by class id, agree with the session's own classes (both event sources applied). */
    private fun assertMatchesSession(vm: RulingsViewModel) {
        val session = assertNotNull(vm.currentSession)
        assertEquals(session.classes.map { it.id }, vm.state.classes.mapNotNull { it.classId }, "live classes keyed by id")
        assertEquals(session.classes.map { it.status }, vm.state.classes.filter { it.classId != null }.map { it.status })
        assertEquals(session.openClasses.map { it.id }.toSet(), vm.state.cards.map { it.classId }.toSet())
    }

    @Test
    fun `opens paused with hidden truth, fuzzes on toggle, pauses on toggle and resumes to the epoch cap`() = runTest(timeout = 3.minutes) {
        val e = env(MERGE)
        val vm = e.viewModel(MERGE)
        advanceUntilIdle()

        var s = vm.state
        assertFalse(s.loading)
        assertNull(s.error)
        assertEquals("Merge intervals", s.caseTitle)
        assertEquals((0..6).toList(), s.lanes.map { it.index })
        assertTrue(s.lanes.none { it.struck })
        assertTrue(s.lanes.all { it.truthCorrect == null }, "the stored truth is hidden before the case is closed")
        assertTrue(s.cards.isEmpty())
        assertFalse(s.fuzz.running)

        vm.onUiEvent(RulingsUiEvent.ToggleFuzz)
        assertTrue(vm.state.fuzz.running)
        vm.onUiEvent(RulingsUiEvent.ToggleFuzz)
        assertFalse(vm.state.fuzz.running)
        advanceUntilIdle()
        assertEquals(0, vm.state.fuzz.executions, "paused before the first epoch")

        vm.onUiEvent(RulingsUiEvent.ToggleFuzz)
        advanceUntilIdle()

        s = vm.state
        assertFalse(s.fuzz.running)
        assertEquals(StopReason.MaxEpochs, s.fuzz.finished)
        assertEquals(8, s.fuzz.epochs)
        assertTrue(s.fuzz.executions > 0)
        assertTrue(s.fuzz.perSecond > 0, "measured on the monotonic time source")
        assertTrue(s.fuzz.coverage > 0)
        assertTrue(s.cards.isNotEmpty(), "the fuzzer found disagreement classes")
        assertEquals(s.cards.map { it.classId }.sorted(), s.cards.map { it.classId }, "oldest class first")
        assertEquals(s.cards.size, s.cards.map { it.classId }.distinct().size)
        assertTrue(s.cards.all { it.blocks.size >= 2 })
        assertMatchesSession(vm)
        assertEquals(s.cards.size, s.fuzz.openClasses)
        assertFalse(s.complete, "open classes remain to rule")
    }

    @Test
    fun `ruling a block applies the outcome's class events, strikes lanes and keeps the truth hidden`() = runTest(timeout = 3.minutes) {
        val e = env(MERGE)
        val vm = fuzzed(e, MERGE)
        val card = vm.state.cards.first { it.blocks.size >= 3 || it.blocks.size == 2 }
        val keep = card.blocks.indexOfFirst { 0 in it.lanes }.coerceAtLeast(0)

        vm.onUiEvent(RulingsUiEvent.Decide(card.classId, ArbitrateDecision.Block(keep)))
        assertTrue(vm.state.deciding)
        advanceUntilIdle()

        val s = vm.state
        assertFalse(s.deciding)
        val expectedStruck = (0..6).filter { it !in card.blocks[keep].lanes }
        assertEquals(expectedStruck, s.struck.map { it.index })
        // The fuzzer has finished, so only RulingOutcome.events can have moved this class out of Open: Ruled, then
        // Closed by the strike once only the kept block's lanes remain (unanimous).
        val row = s.classes.first { it.classId == card.classId }
        assertTrue(row.status == ClassStatus.Ruled || row.status == ClassStatus.Closed, "was ${row.status}")
        assertEquals("Kept block ${keep + 1}", row.decisionText)
        assertNull(row.matchedTruth, "matched truth stays hidden before the case is closed")
        assertTrue(s.cards.none { it.classId == card.classId })
        assertTrue(s.cards.all { c -> c.blocks.flatMap { it.lanes }.all { it !in expectedStruck } }, "open cards only hold survivors")
        assertMatchesSession(vm)
        assertFalse(s.closed)
        assertTrue(s.lanes.all { it.truthCorrect == null })

        val stored = e.a.rulings.byCase(MERGE).getOrThrow().single()
        assertEquals(RulingDecision.BLOCK, stored.decision)
        assertEquals(true, stored.matchedTruth, "stored, but never shown")
        assertEquals(expectedStruck, stored.struckLanes)
    }

    @Test
    fun `both acceptable leaves an open clause and neither strikes the class`() = runTest(timeout = 3.minutes) {
        val e = env(MERGE)
        val vm = fuzzed(e, MERGE)
        val first = vm.state.cards.first()

        vm.onUiEvent(RulingsUiEvent.Decide(first.classId, ArbitrateDecision.BothAcceptable))
        advanceUntilIdle()

        assertEquals(ClassStatus.OpenClause, vm.state.classes.first { it.classId == first.classId }.status)
        assertEquals("Both acceptable", vm.state.classes.first { it.classId == first.classId }.decisionText)
        assertTrue(vm.state.lanes.none { it.struck })

        val next = vm.state.cards.first()
        vm.onUiEvent(RulingsUiEvent.Decide(next.classId, ArbitrateDecision.Neither(null)))
        advanceUntilIdle()

        val struck = next.blocks.flatMap { it.lanes }.sorted()
        assertTrue(vm.state.struck.map { it.index }.containsAll(struck), "neither without an output strikes every lane of the class")
        assertEquals(listOf(RulingDecision.BOTH, RulingDecision.NEITHER), e.a.rulings.byCase(MERGE).getOrThrow().map { it.decision })
        assertMatchesSession(vm)
    }

    @Test
    fun `a refused decision brings the card back with a message`() = runTest(timeout = 3.minutes) {
        val e = env(MERGE)
        val vm = fuzzed(e, MERGE)
        val card = vm.state.cards.first()

        vm.onUiEvent(RulingsUiEvent.Decide(card.classId, ArbitrateDecision.Block(card.blocks.size + 3)))
        advanceUntilIdle()

        assertEquals(1, vm.state.rejections)
        assertNotNull(vm.state.message)
        assertEquals(card.classId, vm.state.cards.first().classId, "the class is still open")
    }

    @Test
    fun `ruling every class closes the case and only then reveals matched truth and the lanes' truth`() = runTest(timeout = 3.minutes) {
        val e = env(ANAGRAMS)
        val vm = fuzzed(e, ANAGRAMS)
        assertTrue(vm.state.cards.isNotEmpty())

        var rounds = 0
        while (vm.state.cards.isNotEmpty() && rounds++ < 30) {
            val s = vm.state
            assertFalse(s.closed)
            assertTrue(s.classes.all { it.matchedTruth == null }, "hidden until the case is closed: ${s.classes}")
            assertTrue(s.lanes.all { it.truthCorrect == null })
            assertNull(s.summary)
            val card = s.cards.first()
            val keep = card.blocks.indexOfFirst { 0 in it.lanes }.coerceAtLeast(0)
            vm.onUiEvent(RulingsUiEvent.Decide(card.classId, ArbitrateDecision.Block(keep)))
            advanceUntilIdle()
        }

        val s = vm.state
        assertTrue(s.complete)
        assertTrue(s.closed)
        assertEquals(listOf(true, true, false, false), s.lanes.map { it.truthCorrect }, "revealed once closed")
        val summary = assertNotNull(s.summary)
        assertEquals(listOf(0, 1), summary.truthLanes)
        assertTrue(summary.survivors.containsAll(listOf(0, 1)))
        val ruled = s.classes.filter { it.decisionText != null }
        assertTrue(ruled.isNotEmpty())
        assertTrue(ruled.all { it.matchedTruth == true }, "keeping lane 0's block keeps both truth lanes: $ruled")
        assertEquals(summary.judged, summary.matched)
        assertTrue(e.a.cases.getCase(ANAGRAMS).getOrThrow()!!.isClosed)
        assertFalse(s.fuzz.running)
    }

    /** Rules every card of `anagrams` keeping lane 0's block until the arbitration completes. */
    private fun TestScope.completeByKeepingLaneZero(vm: RulingsViewModel) {
        var rounds = 0
        while (vm.state.cards.isNotEmpty() && rounds++ < 30) {
            val card = vm.state.cards.first()
            vm.onUiEvent(RulingsUiEvent.Decide(card.classId, ArbitrateDecision.Block(card.blocks.indexOfFirst { 0 in it.lanes }.coerceAtLeast(0))))
            advanceUntilIdle()
        }
    }

    /**
     * Audit of Epic 8: a reset keeps the case closed. Before the fix the fresh arbitration showed the lanes' truth and
     * every new ruling's matched truth from its first card, because "closed" was taken as "truth may show".
     */
    @Test
    fun `after a reset of a closed case the fresh arbitration hides the truth again until it completes`() = runTest(timeout = 3.minutes) {
        val e = env(ANAGRAMS)
        val vm = fuzzed(e, ANAGRAMS)
        completeByKeepingLaneZero(vm)
        assertTrue(vm.state.closed)
        assertTrue(vm.state.lanes.any { it.truthCorrect != null }, "revealed once complete")

        e.a.now += 1_000
        vm.onUiEvent(RulingsUiEvent.ResetArbitration)
        advanceUntilIdle()

        var s = vm.state
        assertTrue(e.a.cases.getCase(ANAGRAMS).getOrThrow()!!.isClosed, "the case stays closed")
        assertFalse(s.closed, "but its truth is hidden again")
        assertTrue(s.lanes.all { it.truthCorrect == null }, "${s.lanes}")
        assertNull(s.summary)

        vm.onUiEvent(RulingsUiEvent.ToggleFuzz)
        advanceUntilIdle()
        val card = vm.state.cards.first()
        vm.onUiEvent(RulingsUiEvent.Decide(card.classId, ArbitrateDecision.Block(card.blocks.indexOfFirst { 0 in it.lanes }.coerceAtLeast(0))))
        advanceUntilIdle()
        s = vm.state
        if (!s.complete) {
            assertFalse(s.closed)
            assertTrue(s.classes.all { it.matchedTruth == null }, "a re-run ruling's truth stays hidden: ${s.classes}")
            assertTrue(s.lanes.all { it.truthCorrect == null })
            completeByKeepingLaneZero(vm)
        }
        assertTrue(vm.state.complete)
        assertTrue(vm.state.closed, "completing the re-run reveals it")
        assertEquals(listOf(true, true, false, false), vm.state.lanes.map { it.truthCorrect })
    }

    /** Audit of Epic 8: a decision sent while another is in flight must come back (a rejection), never vanish. */
    @Test
    fun `a decision while another is in flight is rejected so its card returns, and reset waits`() = runTest(timeout = 3.minutes) {
        val e = env(MERGE)
        val vm = fuzzed(e, MERGE)
        val cards = vm.state.cards
        assertTrue(cards.size >= 2)

        vm.onUiEvent(RulingsUiEvent.Decide(cards[0].classId, ArbitrateDecision.BothAcceptable))
        assertTrue(vm.state.deciding)
        vm.onUiEvent(RulingsUiEvent.Decide(cards[1].classId, ArbitrateDecision.BothAcceptable))
        vm.onUiEvent(RulingsUiEvent.ResetArbitration)
        assertEquals(1, vm.state.rejections, "the second decision is refused visibly")
        assertFalse(vm.state.loading, "reset is ignored while a ruling is in flight")
        advanceUntilIdle()

        assertEquals(1, e.a.rulings.byCase(MERGE).getOrThrow().size, "one ruling stored")
        assertTrue(vm.state.cards.any { it.classId == cards[1].classId }, "the refused class is still open")
        assertMatchesSession(vm)
    }

    /** Audit of Epic 8: a fuzz request the Rulings never consumed must not start a later Rulings of the case. */
    @Test
    fun `a cleared rulings drops its unconsumed fuzz request`() = runTest(timeout = 3.minutes) {
        val e = env(MERGE)
        e.holder.requestFuzzToggle(MERGE)
        val store = ViewModelStore()
        store.put("rulings", e.viewModel(MERGE)) // still opening: the request is not consumed yet
        store.clear()
        assertNull(e.holder.fuzzToggle.value, "dropped when the ViewModel went away")

        val later = e.viewModel(MERGE, maxEpochs = 2)
        advanceUntilIdle()
        assertFalse(later.state.fuzz.running)
        assertEquals(0, later.state.fuzz.executions, "the later Rulings opens paused")
    }

    @Test
    fun `distill hands the live session to the use case and shows the suite inline with copy and save`() = runTest(timeout = 3.minutes) {
        val e = env(MERGE)
        val vm = fuzzed(e, MERGE)
        val card = vm.state.cards.first()
        val keep = card.blocks.indexOfFirst { 0 in it.lanes }.coerceAtLeast(0)
        vm.onUiEvent(RulingsUiEvent.Decide(card.classId, ArbitrateDecision.Block(keep)))
        advanceUntilIdle()
        val struck = vm.state.struck.map { it.index }
        val executions = vm.state.fuzz.executions

        vm.onUiEvent(RulingsUiEvent.Distill)
        advanceUntilIdle()

        val s = vm.state
        val d = assertNotNull(s.distill)
        assertEquals(RulingsView.Distill, s.view)
        assertFalse(s.distilling)
        assertEquals(KotlinTestEmitter.className("Merge intervals") + ".kt", d.fileName)
        val header = d.source.lineSequence().first()
        assertTrue("Seed: ${AppSettings.DEFAULT_SESSION_SEED}." in header, "the live session's seed: $header")
        assertTrue("from ${KotlinTestEmitter.formatCount(executions)} discriminating" in header, "the live executions: $header")
        val matrix = assertNotNull(d.matrix)
        assertEquals(struck.map { "kill L$it" }, matrix.columnLabels.filter { it.startsWith("kill") })
        assertTrue(d.candidateCount >= vm.state.classes.count { it.classId != null && it.status != ClassStatus.OpenClause })
        assertEquals(e.a.suites.latestForCase(MERGE).getOrThrow()?.id, d.suiteId, "stored")

        vm.onUiEvent(RulingsUiEvent.CopySuite)
        assertEquals(d.fileName to d.source, e.appUtil.shared.single())
        assertEquals("Copied", vm.state.distill?.message)
        vm.onUiEvent(RulingsUiEvent.SuiteSaved("MergeIntervalsDistilledTest.kt"))
        assertEquals("Saved MergeIntervalsDistilledTest.kt", vm.state.distill?.message)

        vm.onUiEvent(RulingsUiEvent.CloseDistill)
        assertNull(vm.state.distill)
        assertEquals(RulingsView.Deck, vm.state.view)
    }

    @Test
    fun `reset deletes the rulings, restores every lane and opens a fresh arbitration`() = runTest(timeout = 3.minutes) {
        val e = env(MERGE)
        val vm = fuzzed(e, MERGE)
        val card = vm.state.cards.first { it.blocks.size >= 2 }
        vm.onUiEvent(RulingsUiEvent.Decide(card.classId, ArbitrateDecision.Block(0)))
        advanceUntilIdle()
        assertTrue(vm.state.struck.isNotEmpty())

        vm.onUiEvent(RulingsUiEvent.ResetArbitration)
        advanceUntilIdle()

        val s = vm.state
        assertFalse(s.loading)
        assertTrue(s.lanes.none { it.struck })
        assertTrue(s.cards.isEmpty())
        assertTrue(s.classes.isEmpty())
        assertEquals(0, s.fuzz.executions)
        assertFalse(s.fuzz.running)
        assertEquals(emptyList(), e.a.rulings.byCase(MERGE).getOrThrow())
        assertTrue(e.a.cases.getLanes(MERGE).getOrThrow().none { it.isStruck })
        assertEquals((0..6).toSet(), vm.currentSession?.activeLanes)
    }

    @Test
    fun `the bench's fuzz request starts the rulings of its case, even before they open`() = runTest(timeout = 3.minutes) {
        val e = env(MERGE)
        e.holder.requestFuzzToggle("another-case")
        e.holder.requestFuzzToggle(MERGE)
        val vm = e.viewModel(MERGE, maxEpochs = 2)
        advanceUntilIdle()

        assertEquals(StopReason.MaxEpochs, vm.state.fuzz.finished)
        assertTrue(vm.state.fuzz.executions > 0)
        assertNull(e.holder.fuzzToggle.value, "consumed")
    }

    @Test
    fun `cards carry guard violations and preselect the clean block`() = runTest(timeout = 3.minutes) {
        val e = env(MERGE)
        val vm = fuzzed(e, MERGE)

        for (card in vm.state.cards) {
            val row = vm.state.classes.first { it.classId == card.classId }
            val fromCard = card.blocks.flatMap { b -> b.violations.map { "Block ${b.index + 1} violates $it" } }
            assertEquals(row.guardTexts.distinct(), fromCard, "class ${card.classId}")
            val flagged = card.blocks.any { it.violations.isNotEmpty() }
            val clean = card.blocks.firstOrNull { it.violations.isEmpty() }?.index
            assertEquals(if (flagged) clean else null, card.preselected)
        }
    }

    @Test
    fun `a card names a guard broken by the majority and preselects the clean minority`() {
        val schema = InputSchema(listOf(ParamSpec("intervals", ParamType.IntervalsP(0, 8, 0, 9))))
        val probe = Probe(ProbeValue.IntervalsV(listOf(IntervalV(2, 3), IntervalV(0, 1))))
        val cls = EquivalenceClass(
            id = 4,
            key = "0,1,3|2#00",
            partition = Partition(listOf(listOf(0, 1, 3), listOf(2))),
            representative = probe,
            outputsByBlock = listOf("[[0, 1], [2, 3]]", "[[2, 3], [0, 1]]"),
            count = 6,
            firstEpoch = 0,
            guardFlags = listOf(GuardFlag(0, Guard.OrderInsensitive("intervals"))),
            status = ClassStatus.Open,
        )

        val card = RulingText.cardOf(cls, schema)

        assertEquals(4, card.classId)
        assertTrue(card.swipeable)
        assertEquals("Majority (3 options) violates Order-insensitive", card.blocks[0].badge)
        assertNull(card.blocks[1].badge)
        assertEquals(1, card.preselected)
        assertEquals(probe.values.single(), card.params.single().value)
        assertEquals(6, card.hits)
        assertEquals(listOf("Block 1 violates Order-insensitive"), RulingText.rowOf(cls, null).guardTexts)
        assertEquals("Violates Idempotent", RulingText.cardOf(cls.copy(guardFlags = listOf(GuardFlag(1, Guard.Idempotent))), schema).blocks[1].badge)
        assertNull(RulingText.cardOf(cls.copy(guardFlags = emptyList()), schema).preselected, "no guard, no suggestion")
    }

    @Test
    fun `live classes are keyed by id across re-keying updates and drops`() {
        fun cls(id: Int, key: String, status: ClassStatus = ClassStatus.Open) = EquivalenceClass(
            id, key, Partition(listOf(listOf(0), listOf(1))), Probe(ProbeValue.IntervalsV(emptyList())), listOf("a", "b"), 1, 0, emptyList(), status,
        )
        var live = LiveClasses.apply(emptyMap(), FuzzEvent.ClassFound(cls(1, "k1")))
        live = LiveClasses.apply(live, FuzzEvent.ClassFound(cls(2, "k2")))
        live = LiveClasses.apply(live, FuzzEvent.ClassUpdated(cls(1, "k1-struck", ClassStatus.Ruled)))
        assertEquals(listOf(1, 2), live.keys.sorted())
        assertEquals("k1-struck", live.getValue(1).key, "a strike re-keys a class; its id stays")
        live = LiveClasses.apply(live, FuzzEvent.ClassDropped(2, "k2"))
        assertEquals(listOf(1), live.keys.toList())
        assertEquals(live, LiveClasses.apply(live, FuzzEvent.Finished(StopReason.Stable, 10)))
    }

    @Test
    fun `sort-variants strikes lanes 1 to 3 by the complexity guard and explains why, on open and on reopen`() = runTest(timeout = 3.minutes) {
        val e = env(SORT_VARIANTS)
        val vm = e.viewModel(SORT_VARIANTS, withWitnesses = true)
        advanceUntilIdle()

        var s = vm.state
        assertNull(s.error)
        assertEquals(listOf(1, 2, 3), s.struck.map { it.index }, "insertion, bubble and first-pivot quicksort fit n^2")
        assertEquals(listOf(0, 4), s.survivors.map { it.index })
        assertEquals(listOf(1, 2, 3), s.guardAlerts.map { it.lane })
        assertTrue(s.guardAlerts.all { it.guard == "Complexity-bounded" && it.detail.isNotEmpty() })
        assertTrue(s.guardAlerts.all { it.probeText.contains(" · n = ") }, "the alerts name the sweep recipe: ${s.guardAlerts}")
        assertTrue(s.guardAlerts.all { it.text.startsWith("Auto-Check: Option ") && "ruled out" in it.text }, "${s.guardAlerts.map { it.text }}")

        // Reopened: the struck lanes are not swept again, so their stored GUARD witnesses explain them.
        val again = e.viewModel(SORT_VARIANTS, withWitnesses = true)
        advanceUntilIdle()
        s = again.state
        assertEquals(listOf(1, 2, 3), s.struck.map { it.index })
        assertTrue(assertNotNull(again.currentSession).guardWitnesses.isEmpty(), "no lane was swept on reopen")
        assertEquals(listOf(1, 2, 3), s.guardAlerts.map { it.lane })
        assertTrue(s.guardAlerts.all { it.guard == "Complexity-bounded" && it.probeText.contains(" · n = ") })

        // Without the witness repository (the old wiring) a reopen has nothing to explain the strikes with.
        val bare = e.viewModel(SORT_VARIANTS)
        advanceUntilIdle()
        assertTrue(bare.state.guardAlerts.isEmpty())
        assertEquals(listOf(1, 2, 3), bare.state.struck.map { it.index })
    }

    @Test
    fun `sort-variants reset re-strikes lanes 1 to 3 once, with three alerts, no new guard witnesses and hidden truth`() = runTest(timeout = 3.minutes) {
        val e = env(SORT_VARIANTS)
        val vm = e.viewModel(SORT_VARIANTS, withWitnesses = true)
        advanceUntilIdle()
        suspend fun guardRows() = e.a.witnesses.observeByCase(SORT_VARIANTS).first()
        assertEquals(3, guardRows().size)

        vm.onUiEvent(RulingsUiEvent.ResetArbitration)
        advanceUntilIdle()
        var s = vm.state
        assertNull(s.error)
        assertEquals(listOf(1, 2, 3), s.struck.map { it.index })
        assertEquals(listOf(1, 2, 3), s.guardAlerts.map { it.lane }, "one alert per struck lane: ${s.guardAlerts}")
        assertFalse(assertNotNull(vm.currentSession).isTruthRevealed)
        assertEquals(3, guardRows().size, "the same recipes are not stored twice")

        val again = e.viewModel(SORT_VARIANTS, withWitnesses = true)
        advanceUntilIdle()
        s = again.state
        assertEquals(listOf(1, 2, 3), s.struck.map { it.index })
        assertEquals(listOf(1, 2, 3), s.guardAlerts.map { it.lane })
        assertFalse(assertNotNull(again.currentSession).isTruthRevealed)
        assertEquals(3, guardRows().size)
    }

    private companion object {
        const val SORT_VARIANTS = "sort-variants"
    }
}
