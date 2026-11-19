@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.Capsule
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.DistilledSuite
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.UseCaseTestEnv
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.MINIMAL
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.RAW
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.ints
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.useCaseEnv
import dev.counterproof.app.engine.capsule.SealGlyphBits
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.rating.RatingBands
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus
import dev.counterproof.app.presentation.components.common.FaultFamilies
import dev.counterproof.app.presentation.components.ledger.FamilyTileUi
import dev.counterproof.app.presentation.screens.ledger.LedgerEffect
import dev.counterproof.app.presentation.screens.ledger.LedgerUiEvent
import dev.counterproof.app.presentation.screens.ledger.LedgerViewModel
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
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Ledger over the real repositories ([UseCaseTestEnv]: in-memory DAOs, the real engine and the bundled
 * `longest-run`), with sessions concluded by the real [ConcludeSessionUseCase].
 */
class LedgerViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Runs the ViewModel and the settings store (launched on `backgroundScope`) until both are idle. */
    private fun TestScope.settle() {
        advanceUntilIdle()
        runCurrent()
        advanceUntilIdle()
    }

    private fun UseCaseTestEnv.viewModel() = LedgerViewModel(ratings, sessions, capsules, db.suiteRepository(context), cases)

    private fun TestScope.effectsOf(vm: LedgerViewModel): List<LedgerEffect> {
        val list = mutableListOf<LedgerEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(list) }
        return list
    }

    /** The judge path on `longest-run`: an Advance, then the raw witness reduced to `[0, 0]`, concluded as a witness. */
    private suspend fun UseCaseTestEnv.concludedSession(): String {
        val sid = start()
        attempt(sid, 1, ints(3, 9, 4))
        attempt(sid, 2, RAW)
        witness(sid, RAW, MINIMAL, isMinimal = true, id = "$sid#w2")
        ConcludeSessionUseCase(sessions, witnesses, cases, ratings)(sid, SessionOutcome.WITNESS, now).getOrThrow()
        return sid
    }

    @Test
    fun `a new player sees the provisional default rigor, an empty history and fourteen unprobed families`() = runTest {
        val e = useCaseEnv(main)
        val vm = e.viewModel()
        settle()

        val s = vm.uiState.value
        assertFalse(s.loading)
        assertEquals(1500, s.rigor.rating)
        assertEquals(350, s.rigor.deviation)
        assertTrue(s.rigor.provisional)
        assertEquals("1500?", s.rigor.text)
        assertEquals("Auditor", s.rigor.band)
        assertTrue(s.history.isEmpty())
        assertEquals(FaultFamilies.canonical, s.families.map { it.id })
        assertTrue(s.families.none { it.probed })
        assertEquals(FamilyTileUi.NOT_PROBED, s.families.first().stateText)
        assertEquals(1, s.caseCount)
        assertEquals(0, s.solvedCount)
        assertTrue(s.recentSessions.isEmpty())
        assertTrue(s.capsules.isEmpty())
        assertTrue(s.suites.isEmpty())
    }

    @Test
    fun `a concluded session updates rigor, history, its family and the recent sessions`() = runTest {
        val e = useCaseEnv(main)
        val vm = e.viewModel()
        settle()
        val sid = e.concludedSession()
        settle()

        val s = vm.uiState.value
        val rigor = e.ratings.currentRigor()
        assertEquals(rigor.rating.roundToInt(), s.rigor.rating)
        assertEquals(rigor.deviation.roundToInt(), s.rigor.deviation)
        assertTrue(s.rigor.rating > 1500)
        assertTrue(s.rigor.provisional, "one game leaves RD above 110: ${s.rigor.deviation}")
        assertEquals("${s.rigor.rating}?", s.rigor.text)
        assertEquals(RatingBands.of(rigor.rating).label, s.rigor.band)
        assertEquals(1, s.history.size)
        assertEquals(rigor.rating.toFloat(), s.history.single().rating, 0.01f)
        assertEquals(1, s.solvedCount)

        val stored = e.sessions.get(sid).getOrThrow()!!
        val duplicates = s.families.first { it.id == "duplicates" }
        assertEquals(1, duplicates.played)
        assertEquals(1, duplicates.won)
        assertEquals(stored.efficiency, duplicates.meanEfficiency)
        assertEquals(14, s.families.size)
        assertEquals(13, s.families.count { !it.probed })

        val row = s.recentSessions.single()
        assertEquals(sid, row.id)
        assertEquals("Longest increasing run", row.caseTitle)
        assertEquals(ClaimKind.REFUTE, row.claim)
        assertEquals(SessionOutcome.WITNESS, row.outcome)
        assertEquals(stored.efficiency, row.efficiency)
        assertEquals(1500, row.ratingBefore)
        assertEquals(s.rigor.rating - 1500, row.ratingDelta)
    }

    @Test
    fun `history keeps recording order and a settled rating drops the provisional mark`() = runTest {
        val e = useCaseEnv(main)
        val vm = e.viewModel()
        val ratings = listOf(1562.0 to 290.0, 1611.0 to 251.0, 1588.0 to 228.0, 1850.4 to 95.0)
        ratings.forEachIndexed { i, (r, d) ->
            e.ratings.recordRating(BenchSession.ACTOR_ME, RatingSnapshot(r, d, 0.06), sessionId = "s$i", at = i.toLong(), lastPlayedDay = 100).getOrThrow()
        }
        // Another actor's rows never reach the chart.
        e.ratings.recordRating("case:longest-run", RatingSnapshot(900.0, 80.0, 0.06), sessionId = null, at = 9, lastPlayedDay = 100).getOrThrow()
        settle()

        val s = vm.uiState.value
        assertEquals(ratings.map { it.first.toFloat() }, s.history.map { it.rating })
        assertEquals(ratings.map { it.second.toFloat() }, s.history.map { it.deviation })
        assertEquals(1850, s.rigor.rating)
        assertEquals(95, s.rigor.deviation)
        assertFalse(s.rigor.provisional)
        assertEquals("1850", s.rigor.text)
        assertEquals("Red-Teamer", s.rigor.band)
    }

    @Test
    fun `family stats merge onto the canonical families, extras last, and only your finished sessions count`() = runTest {
        val e = useCaseEnv(main)
        val custom = CaseFixtures.refute("custom-case", suspect = "fun solve(a: IntArray): Int { return 0 }", reference = "fun solve(a: IntArray): Int { return 1 }")
        e.cases.install(custom.copy(manifest = custom.manifest.copy(family = "custom_family", title = "Custom case")), CaseSource.IMPORTED, 1, sortOrder = 1, createdAt = 0).getOrThrow()
        val vm = e.viewModel()

        e.concludedSession()
        // Two more of yours on the custom family: one abandoned without Efficiency, one with a witness at 60.
        e.now += 10
        val a = e.sessions.start("custom-case", ActorKind.HUMAN, BenchSession.ACTOR_ME, 42, "desktop-jvm").getOrThrow().id
        e.sessions.finish(a, SessionOutcome.ABANDONED).getOrThrow()
        e.now += 10
        val b = e.sessions.start("custom-case", ActorKind.HUMAN, BenchSession.ACTOR_ME, 42, "desktop-jvm").getOrThrow().id
        e.sessions.finish(b, SessionOutcome.WITNESS, efficiency = 60).getOrThrow()
        // A prober's finished session and your open one count for nothing.
        e.now += 10
        val bot = e.sessions.start("longest-run", ActorKind.PROBER, "gradient", 42, "desktop-jvm").getOrThrow().id
        e.sessions.finish(bot, SessionOutcome.WITNESS, efficiency = 10).getOrThrow()
        e.now += 10
        e.sessions.start("longest-run", ActorKind.HUMAN, BenchSession.ACTOR_ME, 42, "desktop-jvm").getOrThrow()
        settle()

        val s = vm.uiState.value
        assertEquals(FaultFamilies.canonical + "custom_family", s.families.map { it.id })
        val extra = s.families.last()
        assertEquals("Custom family", extra.label)
        assertEquals(2, extra.played)
        assertEquals(1, extra.won)
        assertEquals(60, extra.meanEfficiency, "AVG skips sessions without Efficiency")
        assertEquals(1, s.families.first { it.id == "duplicates" }.played, "the prober's session is not yours")

        assertEquals(listOf(b, a), s.recentSessions.take(2).map { it.id }, "newest first")
        assertEquals(3, s.recentSessions.size, "prober and unfinished sessions are left out")
        assertEquals("Custom case", s.recentSessions.first().caseTitle)
        assertNull(s.recentSessions.first().ratingDelta, "an unrated session has no Rigor change")
        assertEquals(2, s.caseCount)
    }

    @Test
    fun `capsules show their glyph, hash, origin and verification, and suites their case`() = runTest {
        val e = useCaseEnv(main)
        val vm = e.viewModel()
        fun capsule(id: String, at: Long, hashHi: Long, origin: CapsuleOriginKind, platform: String, verified: Boolean, detail: String? = null) = Capsule(
            id = id,
            caseId = "longest-run",
            witnessId = null,
            title = "Capsule $id",
            token = "cp1.$id",
            origin = origin,
            originPlatform = platform,
            hashHi = hashHi,
            hashLo = 7,
            verifiedHere = verified,
            verifyDetail = detail,
            createdAt = at,
        )
        e.capsules.save(capsule("c1", 1, 0x1A2B3C4D5E6F7788L, CapsuleOriginKind.LOCAL, "android", verified = true)).getOrThrow()
        e.capsules.save(capsule("c2", 2, -1L, CapsuleOriginKind.IMPORTED, "desktop-jvm", verified = false, detail = "lane 0 steps differ")).getOrThrow()
        e.capsules.save(capsule("c3", 3, 42L, CapsuleOriginKind.BUNDLED, "android", verified = false)).getOrThrow()
        e.db.suiteRepository(e.context).save(DistilledSuite("suite1", "longest-run", "[]", candidateCount = 9, obligationCount = 4, uncoverableCount = 0, kotlinSource = "", createdAt = 5)).getOrThrow()
        settle()

        val s = vm.uiState.value
        assertEquals(listOf("c3", "c2", "c1"), s.capsules.map { it.id }, "newest first")
        val c1 = s.capsules.last()
        assertEquals(SealGlyphBits.of(0x1A2B3C4D5E6F7788L), c1.glyph)
        assertEquals("1A2B-3C4D-5E6F-7788", c1.hashText)
        assertEquals("Sealed on Android", c1.originText)
        assertEquals(CapsuleVerifyStatus.Verified, c1.status)
        assertEquals("FFFF-FFFF-FFFF-FFFF", s.capsules[1].hashText)
        assertEquals("Imported · sealed on Desktop JVM", s.capsules[1].originText)
        assertEquals(CapsuleVerifyStatus.Mismatch, s.capsules[1].status)
        assertEquals("Bundled · sealed on Android", s.capsules[0].originText)
        assertEquals(CapsuleVerifyStatus.Idle, s.capsules[0].status)

        val suite = s.suites.single()
        assertEquals("Longest increasing run", suite.caseTitle)
        assertEquals(4, suite.obligationCount)
        assertEquals(9, suite.candidateCount)
    }

    @Test
    fun `events become effects for the host, and Open suite opens the Distill route on its case`() = runTest {
        val e = useCaseEnv(main)
        val vm = e.viewModel()
        val effects = effectsOf(vm)
        e.db.suiteRepository(e.context).save(DistilledSuite("suite1", "longest-run", "[]", candidateCount = 2, obligationCount = 2, uncoverableCount = 0, kotlinSource = "", createdAt = 5)).getOrThrow()
        settle()

        vm.onUiEvent(LedgerUiEvent.OpenDebrief("s1"))
        vm.onUiEvent(LedgerUiEvent.OpenCapsule("cap1"))
        vm.onUiEvent(LedgerUiEvent.ImportCapsule)
        vm.onUiEvent(LedgerUiEvent.OpenSuite("suite1"))
        settle()
        assertEquals(
            listOf(LedgerEffect.OpenDebrief("s1"), LedgerEffect.OpenCapsule("cap1"), LedgerEffect.ImportCapsule, LedgerEffect.OpenSuite("longest-run", "suite1")),
            effects,
        )
        assertNull(vm.uiState.value.message)

        vm.onUiEvent(LedgerUiEvent.OpenSuite("gone"))
        settle()
        assertEquals(LedgerViewModel.SUITE_MISSING, vm.uiState.value.message)
        assertEquals(4, effects.size, "an unknown suite does not navigate")
        vm.onUiEvent(LedgerUiEvent.MessageShown)
        assertNull(vm.uiState.value.message)
    }
}
