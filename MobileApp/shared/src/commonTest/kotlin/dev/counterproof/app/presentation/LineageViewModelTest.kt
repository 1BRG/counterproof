@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.repository.BenchFocus
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.presentation.BenchAppEnv.Companion.freshSettings
import dev.counterproof.app.presentation.screens.bench.BenchEffect
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.lineage.LineageEffect
import dev.counterproof.app.presentation.screens.lineage.LineageUiEvent
import dev.counterproof.app.presentation.screens.lineage.LineageViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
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
 * The Lineage ladder and the Bench focused on one pair, on the bundled L03 `lineage-max-subarray`: `[-1]` separates
 * only `(S1, S2)` (S1 returns 0, S2 and S3 return -1); `[-1, 2]` separates both pairs (S1 2, S2 1, S3 2).
 */
class LineageViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun TestScope.app(): BenchAppEnv {
        val app = BenchAppEnv(main, freshSettings())
        app.installLongestRun()
        app.cases.install(CaseFixtures.loadSpec(L03), CaseSource.BUNDLED, corpusVersion = 5, sortOrder = 1, createdAt = 0).getOrThrow()
        return app
    }

    private fun BenchAppEnv.lineage(caseId: String = L03) = LineageViewModel(caseId, cases, engine, witnesses, holder, engineDispatcher = main)

    private suspend fun BenchAppEnv.storeWitness(id: String, probe: Probe) {
        witnesses.save(
            Witness(
                id = id,
                caseId = L03,
                sessionId = null,
                probe = probe,
                minimalProbe = probe,
                isMinimal = true,
                splitKind = SplitKind.OUTPUT,
                partitionSignature = "0|1",
                reductionEvaluations = 0,
                createdAt = now++,
            ),
        ).getOrThrow()
    }

    @Test
    fun theLadderListsRevisionsAndMarksEachPairAWitnessSeparates() = runTest {
        val app = app()
        val vm = app.lineage()
        advanceUntilIdle()

        val s = vm.uiState.value
        assertFalse(s.loading)
        assertEquals(listOf("S1 zero seed", "S2 prefix only", "S3 Kadane"), s.revisions.map { it.label })
        assertEquals(listOf(0, 1), s.pairs.map { it.index })
        assertEquals("S2 prefix only", s.pairs[1].fromLabel)
        assertTrue(s.pairs.none { it.witnessFound })

        app.storeWitness("w1", ints(-1))
        advanceUntilIdle()
        assertEquals(listOf(true, false), vm.uiState.value.pairs.map { it.witnessFound })
        assertEquals("[-1]", vm.uiState.value.pairs[0].probeText)
        assertEquals(1, vm.uiState.value.separatedCount)

        app.storeWitness("w2", ints(-1, 2))
        advanceUntilIdle()
        assertEquals(listOf(true, true), vm.uiState.value.pairs.map { it.witnessFound })
        assertEquals("[-1, 2]", vm.uiState.value.pairs[1].probeText)
    }

    @Test
    fun selectingAPairFocusesTheBenchOnIt() = runTest {
        val app = app()
        val vm = app.lineage()
        val effects = mutableListOf<LineageEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        advanceUntilIdle()

        vm.onUiEvent(LineageUiEvent.PairSelected(1))
        advanceUntilIdle()
        assertEquals(BenchFocus(L03, 1), app.holder.focus.value)
        assertEquals(L03, app.holder.openCaseId.value)
        assertEquals(listOf<LineageEffect>(LineageEffect.ShowBench), effects)
        assertEquals(1, vm.uiState.value.activePair)

        vm.onUiEvent(LineageUiEvent.PairSelected(7))
        assertEquals(BenchFocus(L03, 1), app.holder.focus.value, "an unknown pair is ignored")
    }

    @Test
    fun aCaseThatIsNotLineageShowsAnError() = runTest {
        val app = app()
        val vm = app.lineage("longest-run")
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.error)
        assertTrue(vm.uiState.value.pairs.isEmpty())
    }

    @Test
    fun theBenchFocusedOnAPairShowsItsTwoRevisionsAndSplitsOnlyOnIt() = runTest {
        val app = app()
        val bench = app.newBench(reductionFrameMillis = 0)
        val effects = mutableListOf<BenchEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { bench.effects.toList(effects) }

        app.holder.open(L03, lineagePair = 1)
        advanceUntilIdle()
        var s = bench.uiState.value
        assertTrue(s.isLineage)
        assertEquals(1, s.lineagePair)
        assertEquals("S2 prefix only → S3 Kadane", s.lineagePairText)
        assertEquals(listOf(false, true, true), s.lanes.map { it.visible })
        assertEquals(1, s.selectedLane)

        // [-1] separates S1 from S2, not the pair on the Bench.
        bench.onUiEvent(BenchUiEvent.ProbeChanged(0, ProbeValue.IntArrV(listOf(-1))))
        bench.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        assertNull(bench.uiState.value.split)

        bench.onUiEvent(BenchUiEvent.ProbeChanged(0, ProbeValue.IntArrV(listOf(-1, 2))))
        bench.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        s = bench.uiState.value
        assertNotNull(s.split)
        assertNotNull(s.witness)

        bench.onUiEvent(BenchUiEvent.OpenLineage)
        advanceUntilIdle()
        assertTrue(BenchEffect.OpenLineage(L03) in effects)
    }

    /**
     * Audit of Epic 10: solving pair 0 closes the case; picking pair 1 on the Lineage screen refocuses the Bench on
     * `(S2, S3)`, whose split marker names those two (shown) revisions, its witness is stored, and the ladder reads 2 of 2.
     */
    @Test
    fun aSecondPairSolvedAfterTheFirstMarksItsOwnLanesAndCompletesTheLadder() = runTest {
        val app = app()
        val bench = app.newBench(reductionFrameMillis = 0)
        val ladder = app.lineage()
        app.holder.open(L03, lineagePair = 0)
        advanceUntilIdle()
        bench.onUiEvent(BenchUiEvent.ProbeChanged(0, ProbeValue.IntArrV(listOf(-1))))
        bench.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        assertTrue(bench.uiState.value.case!!.closed)
        assertEquals(1, ladder.uiState.value.separatedCount)

        ladder.onUiEvent(LineageUiEvent.PairSelected(1))
        advanceUntilIdle()
        assertEquals(1, bench.uiState.value.lineagePair)
        assertNull(bench.uiState.value.split, "a fresh focus")
        bench.onUiEvent(BenchUiEvent.ProbeChanged(0, ProbeValue.IntArrV(listOf(-1, 2))))
        bench.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val split = assertNotNull(bench.uiState.value.split)
        assertEquals(1 to 2, split.laneA to split.laneB, "the divergence of the pair on show, not of (S1, S2)")
        assertNotNull(bench.uiState.value.witness)
        assertEquals(listOf(true, true), ladder.uiState.value.pairs.map { it.witnessFound })
        assertEquals(2, ladder.uiState.value.separatedCount)
        // Each pair's session is its own game: one Rigor row per session, none written twice.
        val rows = app.ratings.observeHistory(BenchSession.ACTOR_ME).first().map { it.sessionId }
        assertEquals(rows.distinct(), rows)
        assertEquals(2, rows.size)
    }

    /**
     * Audit of Epic 10: on L01 `[1, 2], [0, 3]` separates both `(S1, S2)` and `(S3, S4)`, and both pairs are aligned.
     * Focused on `(S3, S4)` the Bench marked the first divergence of `(S1, S2)`, two revisions it hides.
     */
    @Test
    fun theFocusedBenchMarksTheDivergenceOfItsOwnPair() = runTest {
        val app = app()
        app.cases.install(CaseFixtures.loadSpec(L01), CaseSource.BUNDLED, corpusVersion = 5, sortOrder = 2, createdAt = 0).getOrThrow()
        val bench = app.newBench(reductionFrameMillis = 0, autoReduce = false)
        app.holder.open(L01, lineagePair = 2)
        advanceUntilIdle()
        assertEquals(listOf(false, false, true, true), bench.uiState.value.lanes.map { it.visible })

        bench.onUiEvent(BenchUiEvent.ProbeChanged(0, ProbeValue.IntervalsV(listOf(IntervalV(1, 2), IntervalV(0, 3)))))
        bench.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val split = assertNotNull(bench.uiState.value.split)
        assertEquals(2 to 3, split.laneA to split.laneB)
        assertNotNull(split.step)
    }

    @Test
    fun withoutAPairTheBenchSplitsOnTheFirstPairThatSeparates() = runTest {
        val app = app()
        val bench = app.newBench(reductionFrameMillis = 0)
        app.holder.open(L03)
        advanceUntilIdle()
        assertNull(bench.uiState.value.lineagePair)
        assertTrue(bench.uiState.value.lanes.all { it.visible })

        bench.onUiEvent(BenchUiEvent.ProbeChanged(0, ProbeValue.IntArrV(listOf(-1))))
        bench.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        assertNotNull(bench.uiState.value.split)
    }

    private companion object {
        const val L03 = "lineage-max-subarray"
        const val L01 = "lineage-merge-intervals"

        fun ints(vararg xs: Int) = Probe(ProbeValue.IntArrV(xs.toList()))
    }
}
