@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.domain.usecase

import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.BoutWinner
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.MINIMAL
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.ints
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.useCaseEnv
import dev.counterproof.app.engine.bots.BotRoster
import dev.counterproof.app.engine.bots.GradientProber
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Bouts on the real `longest-run` case with the shipped probers: precomputed sessions, the extra Glicko-2 result. */
class RunBoutUseCaseTest {
    private fun TestScope.useCase(env: UseCaseTestEnv) = RunBoutUseCase(
        cases = env.cases,
        engine = env.engine,
        roster = BotRoster.default(),
        sessions = env.sessions,
        ratings = env.ratings,
        concludeSession = ConcludeSessionUseCase(env.sessions, env.witnesses, env.cases, env.ratings),
        glicko = Glicko2(),
        engineDispatcher = StandardTestDispatcher(testScheduler),
        clock = { env.now },
    )

    @Test
    fun prepareComputesTheProbersWholeSessionDeterministically() = runTest {
        val env = useCaseEnv(StandardTestDispatcher(testScheduler))
        val bouts = useCase(env)

        val first = bouts.prepare(UseCaseTestEnv.CASE_ID, GradientProber.ID, seed = 7).getOrThrow()
        val again = bouts.prepare(UseCaseTestEnv.CASE_ID, GradientProber.ID, seed = 7).getOrThrow()

        assertTrue(first.steps.isNotEmpty())
        assertEquals(first.steps.map { it.probe }, again.steps.map { it.probe }, "same seed, same session")
        assertEquals((1..first.steps.size).toList(), first.steps.map { it.ordinal })
        assertTrue(first.steps.dropLast(1).none { it.split }, "a session stops at its first split")
        assertEquals(first.foundSplit, first.steps.last().split)
        assertEquals(125L, first.paceMs, "Gradient reveals 8 probes a second")
        assertTrue(first.id != again.id, "every prepared Bout has its own id")
    }

    @Test
    fun prepareRejectsAnUnknownProberAndArbitrateCases() = runTest {
        val env = useCaseEnv(StandardTestDispatcher(testScheduler))
        env.cases.install(CaseFixtures.loadSpec("count-components"), CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 1, createdAt = 0).getOrThrow()
        val bouts = useCase(env)

        assertTrue(bouts.prepare(UseCaseTestEnv.CASE_ID, "nobody", seed = 1).isFailure)
        assertTrue(bouts.prepare("count-components", GradientProber.ID, seed = 1).isFailure)
        assertTrue(bouts.prepare("missing-case", GradientProber.ID, seed = 1).isFailure)
    }

    @Test
    fun aWinConcludesTheSessionThenRecordsOneExtraResultAgainstTheProberOnce() = runTest {
        val env = useCaseEnv(StandardTestDispatcher(testScheduler))
        val bouts = useCase(env)
        val bout = bouts.prepare(UseCaseTestEnv.CASE_ID, GradientProber.ID, seed = 7).getOrThrow()
        val sid = env.start()
        env.attempt(sid, 1, ints(1, 2))
        env.attempt(sid, 2, MINIMAL)
        env.witness(sid, MINIMAL, isMinimal = true)

        val c = bouts.conclude(bout, sid, BoutWinner.Human, proberProbes = 3).getOrThrow()

        assertEquals(BoutWinner.Human, c.winner)
        assertEquals(1.0, c.boutScore)
        assertEquals(2, c.humanProbes)
        assertEquals(3, c.proberProbes)
        val session = assertNotNull(c.caseConclusion)
        assertEquals(SessionOutcome.WITNESS, session.outcome)
        assertTrue(session.rated)
        val history = env.ratings.observeHistory(BenchSession.ACTOR_ME).first()
        assertEquals(listOf(sid, "$sid#bout"), history.map { it.sessionId }, "the case session's row, then the Bout's")
        assertEquals(RatingSnapshot.Default.rating, c.ratingBefore?.rating, "before the whole Bout")
        assertEquals(history.last().rating, c.ratingAfter)
        assertTrue(history.last().rating.rating > history.first().rating.rating, "beating a 1500 prober raises Rigor further")
        assertEquals(history.last().rating, env.ratings.currentRigor(), "the extra result is the current Rigor")
        assertTrue(env.cases.getCase(UseCaseTestEnv.CASE_ID).getOrThrow()!!.isClosed)

        val again = bouts.conclude(bout, sid, BoutWinner.Human, proberProbes = 3).getOrThrow()
        assertTrue(again.alreadyConcluded)
        assertEquals(c.ratingAfter, again.ratingAfter)
        assertEquals(2, env.ratings.observeHistory(BenchSession.ACTOR_ME).first().size, "nothing is rated twice")
    }

    @Test
    fun aLossWithoutAProbeRatesOnlyTheBoutAndADrawScoresAHalf() = runTest {
        val env = useCaseEnv(StandardTestDispatcher(testScheduler))
        val bouts = useCase(env)
        val lost = bouts.prepare(UseCaseTestEnv.CASE_ID, GradientProber.ID, seed = 7).getOrThrow()

        val loss = bouts.conclude(lost, sessionId = null, BoutWinner.Prober, proberProbes = lost.probesUsed).getOrThrow()
        assertNull(loss.caseConclusion)
        assertEquals(0, loss.humanProbes)
        assertEquals(0.0, loss.boutScore)
        val after = assertNotNull(loss.ratingAfter).rating
        assertTrue(after < RatingSnapshot.Default.rating)
        assertEquals(listOf(lost.id), env.ratings.observeHistory(BenchSession.ACTOR_ME).first().map { it.sessionId })

        val drawn = bouts.prepare(UseCaseTestEnv.CASE_ID, GradientProber.ID, seed = 7).getOrThrow()
        val draw = bouts.conclude(drawn, sessionId = null, BoutWinner.Draw, proberProbes = drawn.probesUsed).getOrThrow()
        assertEquals(0.5, draw.boutScore)
        assertEquals(after, draw.ratingBefore?.rating)
        assertEquals(2, env.ratings.observeHistory(BenchSession.ACTOR_ME).first().size)
    }

    @Test
    fun theSuggestedOpponentIsTheProberRatedClosestTiesGoingLower() {
        val roster = BotRoster.default()
        assertEquals("gradient", RunBoutUseCase.suggestOpponent(roster, 1500.0)?.id)
        assertEquals("edgewalker", RunBoutUseCase.suggestOpponent(roster, 1200.0)?.id)
        assertEquals("edgewalker", RunBoutUseCase.suggestOpponent(roster, 1225.0)?.id, "75 either way: the lower rigor")
        assertEquals("scatter", RunBoutUseCase.suggestOpponent(roster, 300.0)?.id)
        assertNull(RunBoutUseCase.suggestOpponent(emptyList(), 1500.0))
    }
}
