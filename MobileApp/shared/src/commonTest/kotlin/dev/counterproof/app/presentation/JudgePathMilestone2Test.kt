@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.corpus.CorpusInstaller
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.usecase.CapsuleCheck
import dev.counterproof.app.domain.usecase.InstallCorpusUseCase
import dev.counterproof.app.domain.usecase.VerifyCapsuleUseCase
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.capsule.ProofCapsule
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.fixtures.readBundledBytes
import dev.counterproof.app.presentation.BenchAppEnv.Companion.freshSettings
import dev.counterproof.app.presentation.BenchAppEnv.Companion.record
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchEffect
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.debrief.DebriefViewModel
import dev.counterproof.app.presentation.screens.debrief.WitnessComparison
import dev.counterproof.app.presentation.screens.docket.DocketViewModel
import dev.counterproof.app.presentation.screens.ledger.LedgerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * **Milestone 2** (blueprint Section 1.2, "The judge's first 15 seconds" and "The first 90 seconds"), end to end below
 * the UI: the real corpus and bundled capsules installed by the real installer, the real engine, the real repositories
 * over one in-memory database, and the real Bench, Debrief, Ledger and Docket ViewModels and use cases.
 *
 * The device seals as `android`, so the capsule's cross-platform check runs against the committed
 * `referenceSeals["desktop-jvm"]` exactly as it does on a phone.
 */
class JudgePathMilestone2Test {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(main)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun ints(vararg xs: Int) = ProbeValue.IntArrV(xs.toList())

    @Test
    fun `the judge path runs from the first launch ghost to a verified capsule and an updated Ledger`() = runTest {
        val settings = freshSettings()
        val e = BenchAppEnv(main, settings)
        val bench = e.newBench(sealPlatform = ProofCapsule.PLATFORM_ANDROID)
        val (_, effects) = record(bench)

        // Launch: the corpus and its capsules install, and longest-run opens on the Bench.
        val installer = CorpusInstaller(e.engine, e.cases, settings, ::readBundledBytes, clock = { e.now }, capsules = e.capsules)
        val report = InstallCorpusUseCase(installer, e.cases, settings, e.holder)().getOrThrow()
        assertEquals(31, report.installed.size, "skipped: ${report.skipped}")
        assertEquals(listOf("longest-run.cproof", "midpoint-overflow.cproof"), report.capsulesInstalled)
        assertEquals("longest-run", e.holder.openCaseId.value)
        val installed = e.cases.getCase("longest-run").getOrThrow()!!.resilience
        assertEquals(950.0, installed.rating)
        assertEquals(80.0, installed.deviation, "bundled cases start at RD 80")

        // 1. The first 15 seconds: the ghost plays on the real engine, ends on "Your turn" and stores nothing.
        advanceUntilIdle()
        assertEquals("Your turn", bench.uiState.value.ghost?.text)
        assertTrue(settings.current().introSeen)
        assertTrue(e.db.sessions.value.isEmpty(), "the ghost opened a session")
        assertTrue(e.db.ratingRows.value.isEmpty())

        // 2. The first 90 seconds: drag, release (graded), then a probe that splits; Reduce runs and the session concludes.
        bench.onUiEvent(BenchUiEvent.ProbeChanged(0, ints(3, 9, 4)))
        bench.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()
        assertNull(bench.uiState.value.ghost, "the first touch took over")
        assertEquals(AttemptGrade.Advance, bench.uiState.value.history.single().grade)

        bench.onUiEvent(BenchUiEvent.ProbeChanged(0, ints(7, 3, 3, 9, 4, 4, 8, 1, 6)))
        bench.onUiEvent(BenchUiEvent.ProbeCommitted)
        advanceUntilIdle()

        val s = bench.uiState.value
        val witness = assertNotNull(s.witness)
        assertEquals("[0, 0]", witness.minimalText)
        assertTrue(witness.minimal)
        assertEquals(9, witness.foundElements)
        val sessionId = assertNotNull(s.lastSessionId)
        assertTrue(BenchEffect.OpenDebrief(sessionId) in effects, "the Debrief sheet slides up")
        val summary = assertNotNull(s.debrief)
        assertEquals(1500, summary.ratingBefore)
        assertTrue(summary.ratingAfter!! > 1500, "Rigor 1500 to ${summary.ratingAfter}")
        assertTrue(s.case!!.closed)

        val session = e.sessions.get(sessionId).getOrThrow()!!
        assertEquals(ActorKind.HUMAN, session.actorKind)
        assertEquals(SessionOutcome.WITNESS, session.outcome)
        assertEquals(2, session.probesTotal)
        val rigor = settings.current().rigor
        assertTrue(rigor.rating > 1500.0)
        assertTrue(rigor.deviation < 350.0)
        val case = e.cases.getCase("longest-run").getOrThrow()!!
        assertTrue(case.isClosed)
        assertTrue(case.resilience.rating < 950.0, "the case lost Resilience: ${case.resilience}")
        // Against a provisional player (RD 350) one game barely informs the case: its RD stays near 80, never below 60.
        assertTrue(case.resilience.deviation >= Glicko2.BUNDLED_CASE_MIN_DEVIATION, "RD floored at 60: ${case.resilience}")
        assertEquals(80.0, case.resilience.deviation, 5.0, "RD from 80: ${case.resilience}")

        // 3. The Debrief: graded attempts, Efficiency, the Rigor change and the reference witness.
        val debrief = DebriefViewModel(sessionId, e.sessions, e.witnesses, e.cases, e.ratings, e.sealWitness(ProofCapsule.PLATFORM_ANDROID), e.holder)
        advanceUntilIdle()
        val d = debrief.uiState.value
        assertFalse(d.loading)
        assertTrue(d.finished)
        // The nine-element split reduced to two elements: a Witness (not a Minimal Witness), reducible by 1 - 2/9.
        assertEquals(listOf(AttemptGrade.Advance, AttemptGrade.Witness), d.attempts.map { it.grade })
        assertEquals(1f - 2f / 9f, d.attempts.last().reducibleBy!!, 0.001f)
        assertTrue(d.efficiency!! in 1..100, "Efficiency ${d.efficiency}")
        assertEquals(summary.ratingAfter!! - 1500, d.rigorDelta)
        assertEquals("[0, 0]", d.yourWitness)
        assertEquals("[0, 0]", d.referenceWitness)
        assertEquals(WitnessComparison.Equal, d.witnessComparison)
        assertTrue(d.resilienceAfter!! < d.resilienceBefore!!)

        // 4. Seal on the Bench, verify on this device, and match the seal committed on the other platform.
        bench.onUiEvent(BenchUiEvent.SealPressed(AppWindowClass.Compact))
        advanceUntilIdle()
        val capsuleId = assertNotNull(bench.uiState.value.lastCapsuleId)
        assertTrue(BenchEffect.OpenCapsule(capsuleId) in effects)
        val stored = e.capsules.get(capsuleId).getOrThrow()!!
        assertEquals(CapsuleOriginKind.LOCAL, stored.origin)
        assertEquals(ProofCapsule.PLATFORM_ANDROID, stored.originPlatform)
        assertTrue(stored.verifiedHere)

        val verify = VerifyCapsuleUseCase(e.capsules, e.cases, CapsuleVerifier(e.engine), main, clock = { e.now })
        val onPhone = assertIs<CapsuleCheck.Checked>(verify.verifyStored(capsuleId, ProofCapsule.PLATFORM_ANDROID).getOrThrow())
        assertTrue(onPhone.outcome.isVerified, "verified on this device")
        assertTrue(onPhone.matchesOtherPlatform, "matches the seal recorded on desktop-jvm")
        val desktopSeals = e.cases.loadSpec("longest-run").getOrThrow()!!.manifest.referenceSeals.getValue(ProofCapsule.PLATFORM_DESKTOP)
        assertEquals(desktopSeals, onPhone.proof.expected.sortedBy { it.lane })
        // On desktop itself there is no other platform to match until the Android seals are exported (Epic 13).
        val onDesktop = assertIs<CapsuleCheck.Checked>(verify.verifyStored(capsuleId, ProofCapsule.PLATFORM_DESKTOP).getOrThrow())
        assertTrue(onDesktop.outcome.isVerified)
        assertFalse(onDesktop.matchesOtherPlatform)

        // 5. The Ledger and the Docket reflect the session.
        val ledger = LedgerViewModel(e.ratings, e.sessions, e.capsules, e.db.suiteRepository(main), e.cases)
        val docket = DocketViewModel(e.cases, settings, e.holder, clock = { e.now })
        advanceUntilIdle()
        val l = ledger.uiState.value
        assertEquals(summary.ratingAfter, l.rigor.rating)
        assertEquals(1, l.history.size, "one rating point for one rated session")
        val duplicates = l.families.single { it.id == "duplicates" }
        assertEquals(1, duplicates.played)
        assertEquals(1, duplicates.won)
        assertEquals(d.efficiency, duplicates.meanEfficiency)
        val recent = l.recentSessions.single()
        assertEquals("Longest increasing run", recent.caseTitle)
        assertEquals(SessionOutcome.WITNESS, recent.outcome)
        assertEquals(setOf(capsuleId, "bundled:longest-run", "bundled:midpoint-overflow"), l.capsules.map { it.id }.toSet())
        assertEquals(1, l.solvedCount)
        assertEquals(31, l.caseCount)

        val k = docket.uiState.value
        assertEquals(31, k.totalCount)
        assertEquals(1, k.solvedCount)
        assertTrue(k.cases.single { it.id == "longest-run" }.closed)
        assertTrue(k.cases.filter { it.id != "longest-run" }.none { it.closed })
    }
}
