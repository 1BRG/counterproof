package dev.counterproof.app.domain.usecase

import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.MINIMAL
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.RAW
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.ints
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.useCaseEnv
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.rating.RatingBands
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [ConcludeSessionUseCase] end to end on the real `longest-run` case: grades, Efficiency, Rigor, Resilience, closing. */
class ConcludeSessionUseCaseTest {
    private suspend fun TestScope.env(install: Boolean = true) = useCaseEnv(StandardTestDispatcher(testScheduler), install)

    private fun UseCaseTestEnv.useCase() = ConcludeSessionUseCase(sessions, witnesses, cases, ratings)

    @Test
    fun `a witness session is graded, scored, rated and closes the case`() = runTest {
        val e = env()
        val sid = e.start()
        e.attempt(sid, 1, ints(3, 9, 4))
        e.attempt(sid, 2, RAW)
        val witness = e.witness(sid, RAW, MINIMAL, isMinimal = true)

        val c = e.useCase()(sid, SessionOutcome.WITNESS, e.now).getOrThrow()

        assertEquals(SessionOutcome.WITNESS, c.outcome)
        assertEquals(AttemptGrade.Witness, c.grades[1].grade, "reduced from 9 to 2 elements: a Witness, not yet the minimal one")
        assertEquals(1f - 2f / 9f, c.grades[1].reducibleBy!!, 1e-6f)
        assertEquals("Witness", e.db.attempts.value.getValue("$sid#2").grade, "grades are written back")
        // S_size = 3/10, all 2 probes valid within par 5: 100 * (0.15 + 0.3 + 0.2).
        assertEquals(65, c.efficiency)
        assertEquals(1.0, c.score)
        assertTrue(c.rated)
        assertEquals(RatingSnapshot.Default, c.ratingBefore)
        val after = assertNotNull(c.ratingAfter)
        assertTrue(after.rating > 1500.0, "beating a case raises Rigor: $after")
        assertTrue(after.deviation < 350.0)
        assertEquals(RatingBands.of(after.rating), c.band)
        val resilience = assertNotNull(c.resilienceAfter)
        assertEquals(950.0, c.resilienceBefore?.rating)
        assertTrue(resilience.rating < 950.0, "a broken case loses Resilience: $resilience")
        assertEquals(witness, c.witness)

        val settings = e.settings.current()
        assertEquals(after, settings.rigor)
        assertEquals(100L, settings.rigorLastDay)
        assertEquals(listOf(sid), e.ratings.observeHistory().first().map { it.sessionId })
        assertEquals(listOf(resilience), e.ratings.observeHistory("case:longest-run").first().map { it.rating })
        val case = e.cases.getCase("longest-run").getOrThrow()!!
        assertEquals(resilience, case.resilience)
        assertEquals(e.now, case.closedAt)
        assertEquals(65, case.bestEfficiency)
        val session = e.sessions.get(sid).getOrThrow()!!
        assertEquals(e.now, session.endedAt)
        assertEquals(SessionOutcome.WITNESS, session.outcome)
        assertEquals(1.0, session.score)
        assertEquals(65, session.efficiency)
        assertEquals(1500.0, session.ratingBefore)
        assertEquals(after.rating, session.ratingAfter)
    }

    @Test
    fun `a clock that went back never rewinds the rigor's last played day`() = runTest {
        val e = env()
        e.settings.update { it.copy(rigor = RatingSnapshot(1600.0, 120.0, 0.06), rigorLastDay = 150) }
        val sid = e.start()
        e.attempt(sid, 1, RAW)

        // Day 100 is before the stored day 150 (the device clock was set back).
        val c = e.useCase()(sid, SessionOutcome.WITNESS, e.now).getOrThrow()

        assertTrue(c.rated)
        assertEquals(150L, e.settings.current().rigorLastDay, "the next session must not see 50 phantom days of inactivity")
        assertEquals(120.0, c.ratingBefore?.deviation)
        assertTrue(c.ratingAfter!!.deviation < 120.0, "no inactivity growth was applied")
    }

    @Test
    fun `concurrent conclusions of one session rate it once`() = runTest {
        val e = env()
        val sid = e.start()
        e.attempt(sid, 1, RAW)
        val useCase = e.useCase()

        val first = async { useCase(sid, SessionOutcome.WITNESS, e.now).getOrThrow() }
        val second = async { useCase(sid, SessionOutcome.ABANDONED, e.now).getOrThrow() }
        val results = listOf(first.await(), second.await())

        assertEquals(1, results.count { it.rated }, "the mutex lets one call rate; the other summarises")
        assertEquals(1, results.count { it.alreadyConcluded })
        assertEquals(2, e.db.ratingRows.value.size, "one Rigor row and one Resilience row")
        assertTrue(results.all { it.outcome == SessionOutcome.WITNESS })
    }

    @Test
    fun `concluding twice returns the stored summary without re-rating`() = runTest {
        val e = env()
        val sid = e.start()
        e.attempt(sid, 1, RAW)
        e.witness(sid, RAW, MINIMAL, isMinimal = true)
        val useCase = e.useCase()
        val first = useCase(sid, SessionOutcome.WITNESS, e.now).getOrThrow()
        val endedAt = e.now
        e.now += 60_000

        val again = useCase(sid, SessionOutcome.ABANDONED, e.now).getOrThrow()

        assertTrue(again.alreadyConcluded)
        assertFalse(again.rated)
        assertEquals(SessionOutcome.WITNESS, again.outcome)
        assertEquals(first.efficiency, again.efficiency)
        assertEquals(first.score, again.score)
        assertEquals(first.ratingBefore, again.ratingBefore)
        assertEquals(first.ratingAfter, again.ratingAfter)
        assertEquals(first.resilienceAfter, again.resilienceAfter)
        assertEquals(first.grades.map { it.grade }, again.grades.map { it.grade })
        assertEquals(first.ratingAfter, e.settings.current().rigor)
        assertEquals(1, e.ratings.observeHistory().first().size, "no second history row")
        assertEquals(endedAt, e.sessions.get(sid).getOrThrow()!!.endedAt)
    }

    @Test
    fun `opening and leaving a case without probing never touches a rating`() = runTest {
        val e = env()
        val sid = e.start()

        val c = e.useCase()(sid, SessionOutcome.ABANDONED, e.now).getOrThrow()

        assertNull(c.efficiency)
        assertNull(c.score)
        assertFalse(c.rated)
        assertNull(c.ratingAfter)
        assertEquals(RatingSnapshot.Default, e.settings.current().rigor)
        assertTrue(e.ratings.observeHistory().first().isEmpty())
        val case = e.cases.getCase("longest-run").getOrThrow()!!
        assertEquals(950.0, case.resilience.rating)
        assertNull(case.closedAt)
        val session = e.sessions.get(sid).getOrThrow()!!
        assertEquals(SessionOutcome.ABANDONED, session.outcome)
        assertEquals(e.now, session.endedAt)
        assertNull(session.score)
    }

    @Test
    fun `abandoning after probing scores zero and strengthens the case`() = runTest {
        val e = env()
        val sid = e.start()
        e.attempt(sid, 1, ints(3, 9, 4))

        val c = e.useCase()(sid, SessionOutcome.ABANDONED, e.now).getOrThrow()

        assertEquals(SessionOutcome.ABANDONED, c.outcome)
        assertEquals(0, c.efficiency)
        assertEquals(0.0, c.score)
        assertTrue(c.ratingAfter!!.rating < 1500.0)
        assertTrue(c.resilienceAfter!!.rating > 950.0)
        assertNull(e.cases.getCase("longest-run").getOrThrow()!!.closedAt, "an abandoned case stays open")
        assertNull(c.witness)
    }

    @Test
    fun `leaving a case after finding a witness concludes it as a witness`() = runTest {
        val e = env()
        val sid = e.start()
        e.attempt(sid, 1, RAW)

        val c = e.useCase()(sid, SessionOutcome.ABANDONED, e.now).getOrThrow()

        assertEquals(SessionOutcome.WITNESS, c.outcome)
        assertEquals(AttemptGrade.Witness, c.grades.single().grade, "never reduced: no reducedSize")
        // The manifest's referenceWitness [0, 0] is the reference size.
        assertEquals(65, c.efficiency)
        assertEquals(1.0, c.score)
        assertNotNull(e.cases.getCase("longest-run").getOrThrow()!!.closedAt)
    }

    @Test
    fun `a reveal or too many probes scores 0_75`() = runTest {
        val e = env()
        val sid = e.start()
        e.sessions.bumpCounts(sid, reveals = 1).getOrThrow()
        e.attempt(sid, 1, RAW)

        assertEquals(0.75, e.useCase()(sid, SessionOutcome.WITNESS, e.now).getOrThrow().score)

        val sid2 = e.start()
        for (i in 1..15) e.attempt(sid2, i, ints(3, 9, 4))
        e.attempt(sid2, 16, RAW)
        val slow = e.useCase()(sid2, SessionOutcome.WITNESS, e.now).getOrThrow()
        assertEquals(0.75, slow.score, "16 valid probes is beyond 3 * par (15)")
    }

    @Test
    fun `a bundled case keeps a deviation of at least 60, another case does not`() = runTest {
        for ((source, floor) in listOf(CaseSource.BUNDLED to true, CaseSource.IMPORTED to false)) {
            val e = env(install = false)
            e.install(source = source)
            e.cases.updateResilience("longest-run", RatingSnapshot(1500.0, 60.0, 0.01)).getOrThrow()
            e.settings.update { it.copy(rigor = RatingSnapshot(1500.0, 40.0, 0.06), rigorLastDay = 100) }
            val sid = e.start()
            e.attempt(sid, 1, RAW)

            val c = e.useCase()(sid, SessionOutcome.WITNESS, e.now).getOrThrow()

            val deviation = c.resilienceAfter!!.deviation
            if (floor) assertEquals(60.0, deviation, "bundled floor") else assertTrue(deviation < 60.0, "imported: $deviation")
            assertEquals(deviation, e.cases.getCase("longest-run").getOrThrow()!!.resilience.deviation)
            assertTrue(c.ratingAfter!!.deviation >= 30.0)
        }
    }

    @Test
    fun `a prober session is scored but rates nobody and closes nothing`() = runTest {
        val e = env()
        val sid = e.start(ActorKind.PROBER, "scatter")
        e.attempt(sid, 1, RAW)

        val c = e.useCase()(sid, SessionOutcome.WITNESS, e.now).getOrThrow()

        assertFalse(c.rated)
        assertEquals(1.0, c.score)
        assertEquals(65, c.efficiency)
        assertNull(c.ratingAfter)
        assertNull(c.band)
        assertEquals(RatingSnapshot.Default, e.settings.current().rigor)
        assertTrue(e.db.ratingRows.value.isEmpty())
        assertNull(e.cases.getCase("longest-run").getOrThrow()!!.closedAt)
        assertEquals(1.0, e.sessions.get(sid).getOrThrow()!!.score)
    }

    @Test
    fun `an unknown session is a failure`() = runTest {
        val e = env()
        assertTrue(e.useCase()("nope", SessionOutcome.ABANDONED, e.now).isFailure)
    }
}
