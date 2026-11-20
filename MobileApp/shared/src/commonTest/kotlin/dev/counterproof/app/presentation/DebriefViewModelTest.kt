@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv.Companion.awaitClass
import dev.counterproof.app.domain.usecase.ArbitrateUseCase
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.domain.usecase.UseCaseTestEnv
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.MINIMAL
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.RAW
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.ints
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.useCaseEnv
import dev.counterproof.app.engine.bots.BotRoster
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.rating.RatingBands
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.presentation.screens.debrief.DebriefEffect
import dev.counterproof.app.presentation.screens.debrief.DebriefUiEvent
import dev.counterproof.app.presentation.screens.debrief.DebriefViewModel
import dev.counterproof.app.presentation.screens.debrief.WitnessComparison
import kotlinx.coroutines.Dispatchers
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
import kotlin.time.Duration.Companion.minutes

/**
 * The Debrief on a real concluded `longest-run` session (real engine, real repositories over in-memory DAOs): grades,
 * Efficiency, Rigor before and after with its band, the reference witness, Seal and Next case.
 */
class DebriefViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Env(val use: UseCaseTestEnv, val holder: BenchSessionHolder, val sealer: SealWitnessUseCase)

    private suspend fun TestScope.env(): Env {
        val use = useCaseEnv(main)
        var ids = 0
        val sealer = SealWitnessUseCase(
            cases = use.cases,
            witnesses = use.witnesses,
            capsules = use.capsules,
            engine = use.engine,
            engineDispatcher = main,
            platform = "desktop-jvm",
            clock = { use.now },
            newId = { "cap${++ids}" },
        )
        return Env(use, BenchSessionHolder(), sealer)
    }

    /** The judge path: an Advance, then the raw witness reduced to `[0, 0]`; concluded as a witness. */
    private suspend fun Env.concludedSession(): String {
        val sid = use.start()
        use.attempt(sid, 1, ints(3, 9, 4))
        use.attempt(sid, 2, RAW)
        use.witness(sid, RAW, MINIMAL, isMinimal = true, id = "$sid#w2")
        ConcludeSessionUseCase(use.sessions, use.witnesses, use.cases, use.ratings)(sid, SessionOutcome.WITNESS, use.now).getOrThrow()
        return sid
    }

    private fun Env.viewModel(sessionId: String) = DebriefViewModel(sessionId, use.sessions, use.witnesses, use.cases, use.ratings, sealer, holder)

    private fun TestScope.effectsOf(vm: DebriefViewModel): List<DebriefEffect> {
        val list = mutableListOf<DebriefEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(list) }
        return list
    }

    @Test
    fun `loads grades, efficiency, rigor change and band from the concluded session`() = runTest {
        val e = env()
        val sid = e.concludedSession()
        val vm = e.viewModel(sid)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertFalse(s.loading)
        assertNull(s.error)
        assertEquals("Longest increasing run", s.caseTitle)
        assertEquals("duplicates", s.family)
        assertEquals(ClaimKind.REFUTE, s.claim)
        assertEquals(SessionOutcome.WITNESS, s.outcome)
        assertTrue(s.finished)
        assertEquals(listOf(1, 2), s.attempts.map { it.ordinal })
        assertEquals(listOf(AttemptGrade.Advance, AttemptGrade.Witness), s.attempts.map { it.grade })
        assertEquals("[7, 3, 3, 9, 4, 4, 8, 1, 6]", s.attempts[1].probeText)
        assertEquals(1f - 2f / 9f, s.attempts[1].reducibleBy!!, 0.001f, "9 elements reduce to 2")
        assertNull(s.attempts[0].reducibleBy)

        val stored = e.use.sessions.get(sid).getOrThrow()!!
        assertEquals(stored.efficiency, s.efficiency)
        assertEquals(2, s.totalProbes)
        assertEquals(2, s.validProbes)
        assertEquals(5, s.parProbes)

        val before = assertNotNull(s.ratingBefore)
        val after = assertNotNull(s.ratingAfter)
        assertEquals(1500, before.rating)
        assertEquals(350, before.deviation)
        assertTrue(after.rating > before.rating, "a witness raises Rigor: ${after.rating}")
        assertTrue(after.deviation < 350)
        assertEquals(after.rating - before.rating, s.rigorDelta)
        assertEquals(RatingBands.of(stored.ratingAfter!!).label, after.band)
        assertEquals(950, s.resilienceBefore, "longest-run ships at Resilience 950")
        assertTrue(s.resilienceAfter!! < 950, "the case lost to the player: ${s.resilienceAfter}")
    }

    @Test
    fun `compares your witness with the case's reference witness`() = runTest {
        val e = env()
        val vm = e.viewModel(e.concludedSession())
        advanceUntilIdle()

        val s = vm.uiState.value
        assertEquals("[0, 0]", s.yourWitness)
        assertEquals(2, s.yourWitnessElements)
        assertTrue(s.yourWitnessMinimal)
        assertEquals("[0, 0]", s.referenceWitness)
        assertEquals(2, s.referenceElements)
        assertEquals(WitnessComparison.Equal, s.witnessComparison)
        assertTrue(s.canReplay)
        assertTrue(s.canSeal)
    }

    @Test
    fun `seal stores a verified capsule and asks the host to open it`() = runTest {
        val e = env()
        val vm = e.viewModel(e.concludedSession())
        val effects = effectsOf(vm)
        advanceUntilIdle()

        vm.onUiEvent(DebriefUiEvent.Seal)
        assertTrue(vm.uiState.value.sealing)
        advanceUntilIdle()

        val capsuleId = assertNotNull(vm.uiState.value.capsuleId)
        assertFalse(vm.uiState.value.sealing)
        assertEquals(listOf<DebriefEffect>(DebriefEffect.OpenCapsule(capsuleId)), effects)
        val capsule = e.use.capsules.get(capsuleId).getOrThrow()!!
        assertTrue(capsule.verifiedHere)
        assertEquals("s1#w2", capsule.witnessId)

        vm.onUiEvent(DebriefUiEvent.Seal)
        advanceUntilIdle()
        assertEquals(1, e.use.db.capsules.value.size, "sealing again reopens the same capsule")
        assertEquals(2, effects.size)
    }

    @Test
    fun `open replay asks the host for the witness`() = runTest {
        val e = env()
        val vm = e.viewModel(e.concludedSession())
        val effects = effectsOf(vm)
        advanceUntilIdle()

        vm.onUiEvent(DebriefUiEvent.OpenReplay)
        advanceUntilIdle()

        assertEquals(listOf<DebriefEffect>(DebriefEffect.OpenReplay("s1#w2")), effects)
    }

    @Test
    fun `next case opens the next unsolved case in corpus order`() = runTest {
        val e = env()
        val sid = e.concludedSession()
        e.use.cases.install(CaseFixtures.loadSpec("mean-empty"), CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 1, createdAt = 0).getOrThrow()
        e.use.cases.install(CaseFixtures.loadSpec("sum-int"), CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 2, createdAt = 0).getOrThrow()
        e.use.cases.markClosed("mean-empty", at = 1, efficiency = 90).getOrThrow()
        val vm = e.viewModel(sid)
        val effects = effectsOf(vm)
        advanceUntilIdle()

        vm.onUiEvent(DebriefUiEvent.NextCase)
        advanceUntilIdle()

        assertEquals("sum-int", e.holder.openCaseId.value, "the solved mean-empty is skipped")
        assertEquals(listOf<DebriefEffect>(DebriefEffect.ShowBench), effects)
    }

    @Test
    fun `next case falls back to the next case when every other one is solved`() = runTest {
        val e = env()
        val sid = e.concludedSession()
        e.use.cases.install(CaseFixtures.loadSpec("mean-empty"), CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 1, createdAt = 0).getOrThrow()
        e.use.cases.markClosed("mean-empty", at = 1, efficiency = 90).getOrThrow()
        val vm = e.viewModel(sid)
        advanceUntilIdle()

        vm.onUiEvent(DebriefUiEvent.NextCase)
        advanceUntilIdle()

        assertEquals("mean-empty", e.holder.openCaseId.value)
    }

    @Test
    fun `with no other case installed next case says so and stays`() = runTest {
        val e = env()
        val vm = e.viewModel(e.concludedSession())
        advanceUntilIdle()

        vm.onUiEvent(DebriefUiEvent.NextCase)
        advanceUntilIdle()

        assertNull(e.holder.openCaseId.value)
        assertNotNull(vm.uiState.value.message)
    }

    @Test
    fun `a session closed without probes shows no rating change`() = runTest {
        val e = env()
        val sid = e.use.start()
        ConcludeSessionUseCase(e.use.sessions, e.use.witnesses, e.use.cases, e.use.ratings)(sid, SessionOutcome.ABANDONED, e.use.now).getOrThrow()
        val vm = e.viewModel(sid)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertEquals(SessionOutcome.ABANDONED, s.outcome)
        assertTrue(s.attempts.isEmpty())
        assertNull(s.efficiency)
        assertNull(s.ratingBefore)
        assertNull(s.ratingAfter)
        assertNull(s.rigorDelta)
        assertFalse(s.canSeal)
    }

    @Test
    fun `an arbitrate session lists its rulings, hides matched truth until the case is closed and opens distill`() = runTest(timeout = 3.minutes) {
        val e = env()
        val merge = "merge-intervals"
        e.use.cases.install(CaseFixtures.loadSpec(merge), CaseSource.BUNDLED, corpusVersion = 3, sortOrder = 1, createdAt = 0).getOrThrow()
        val rulings = e.use.db.rulingRepository(main)
        var ids = 0
        val arbitrate = ArbitrateUseCase(e.use.engine, e.use.cases, rulings, e.use.sessions, e.use.witnesses, engineDispatcher = main, platform = "desktop-jvm", clock = { e.use.now }, newId = { "r${++ids}" })
        val session = arbitrate.open(merge, seed = 7) { it.copy(batchSize = 64, batchesPerEpoch = 4, maxEpochs = 40) }.getOrThrow()
        val cls = session.awaitClass { open -> open.firstOrNull { it.partition.blocks.size >= 2 } }
        val keep = cls.partition.blockOf(0)
        session.rule(cls.id, ArbitrateDecision.Block(keep)).getOrThrow()
        val sid = assertNotNull(session.sessionId)
        fun viewModel() = DebriefViewModel(sid, e.use.sessions, e.use.witnesses, e.use.cases, e.use.ratings, e.sealer, e.holder, rulings)

        val open = viewModel()
        val effects = effectsOf(open)
        advanceUntilIdle()

        var s = open.uiState.value
        assertEquals(ClaimKind.ARBITRATE, s.claim)
        assertTrue(s.isArbitrate)
        assertFalse(s.caseClosed)
        val ruling = s.rulings.single()
        assertEquals("Kept block ${keep + 1}", ruling.decision)
        assertEquals(cls.partition.blocks.joinToString(" | ") { it.joinToString(",") }, ruling.partition)
        assertEquals((0..6).filter { it !in cls.partition.blocks[keep] }, ruling.struckLanes)
        assertNull(ruling.matchedTruth, "the stored truth is hidden before the case is closed")
        assertEquals(true, rulings.byCase(merge).getOrThrow().single().matchedTruth, "it is stored")

        open.onUiEvent(DebriefUiEvent.Distill)
        advanceUntilIdle()
        assertEquals(listOf<DebriefEffect>(DebriefEffect.OpenDistill(merge)), effects)

        e.use.cases.markClosed(merge, at = e.use.now, efficiency = null).getOrThrow()
        val closed = viewModel()
        advanceUntilIdle()
        s = closed.uiState.value
        assertTrue(s.caseClosed)
        assertEquals(true, s.rulings.single().matchedTruth, "revealed once the case is closed")
    }

    @Test
    fun `start bout opens a bout against the prober rated closest to your rigor`() = runTest {
        val e = env()
        val sid = e.concludedSession()
        val vm = DebriefViewModel(sid, e.use.sessions, e.use.witnesses, e.use.cases, e.use.ratings, e.sealer, e.holder, roster = BotRoster.default())
        val effects = effectsOf(vm)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertTrue(s.canBout)
        // Rigor rose above 1500 after the witness: Gradient (1500) is the closest prober.
        assertEquals("gradient", s.boutOpponentId)
        assertEquals("Gradient", s.boutOpponentName)
        vm.onUiEvent(DebriefUiEvent.StartBout)
        assertEquals(listOf<DebriefEffect>(DebriefEffect.OpenBout("longest-run", "gradient")), effects)

        // Without a roster there is nobody to play.
        val none = e.viewModel(sid)
        advanceUntilIdle()
        assertFalse(none.uiState.value.canBout)
    }

    @Test
    fun `a missing session is an error`() = runTest {
        val e = env()
        val vm = e.viewModel("nope")
        advanceUntilIdle()

        assertFalse(vm.uiState.value.loading)
        assertNotNull(vm.uiState.value.error)
    }
}
