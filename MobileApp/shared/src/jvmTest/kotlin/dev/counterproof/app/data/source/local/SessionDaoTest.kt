package dev.counterproof.app.data.source.local

import dev.counterproof.app.data.source.local.entity.CaseEntity
import dev.counterproof.app.data.source.local.entity.FamilyStatRow
import dev.counterproof.app.data.source.local.entity.ProbeAttemptEntity
import dev.counterproof.app.data.source.local.entity.SessionEntity
import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Room 3 tests for `SessionDao`, `ProbeAttemptDao` and `WitnessDao` on an in-memory database. */
class SessionDaoTest {
    private lateinit var database: AppDatabase

    @BeforeTest
    fun setUp() {
        database = inMemoryDatabase()
    }

    @AfterTest
    fun tearDown() {
        database.close()
    }

    @Test
    fun `finish records the outcome and maps it`() = runTest {
        val dao = database.sessionDao()
        dao.upsert(session("s1", "c1"))

        dao.finish("s1", endedAt = 500, outcome = SessionOutcome.WITNESS.name, score = 0.8, efficiency = 72, ratingBefore = 1500.0, ratingAfter = 1530.0)

        val model = dao.getById("s1")!!.toModel()
        assertEquals(500L, model.endedAt)
        assertEquals(SessionOutcome.WITNESS, model.outcome)
        assertEquals(0.8, model.score)
        assertEquals(72, model.efficiency)
        assertEquals(1530.0, model.ratingAfter)
        assertEquals(model.toEntity(), dao.getById("s1"))
    }

    @Test
    fun `bumpCounts adds to the counters`() = runTest {
        val dao = database.sessionDao()
        dao.upsert(session("s1", "c1"))

        dao.bumpCounts("s1", total = 1, valid = 1, reveals = 0)
        dao.bumpCounts("s1", total = 1, valid = 0, reveals = 1)
        dao.bumpCounts("s1", total = 2, valid = 2, reveals = 0)

        val row = dao.getById("s1")!!
        assertEquals(4, row.probesTotal)
        assertEquals(3, row.probesValid)
        assertEquals(1, row.revealsUsed)
    }

    @Test
    fun `observeRecent returns the newest sessions first, up to the limit`() = runTest {
        val dao = database.sessionDao()
        dao.upsert(session("old", "c1", startedAt = 1))
        dao.upsert(session("mid", "c1", startedAt = 2))
        dao.upsert(session("new", "c1", startedAt = 3))

        assertEquals(listOf("new", "mid"), dao.observeRecent(2).first().map { it.id })
    }

    @Test
    fun `observeFamilyStats groups finished sessions of one actor by case family`() = runTest {
        val cases = database.caseDao()
        cases.upsert(case("a", family = "duplicates"))
        cases.upsert(case("b", family = "duplicates"))
        cases.upsert(case("c", family = "overflow"))
        val dao = database.sessionDao()
        dao.upsert(session("s1", "a", outcome = "WITNESS", efficiency = 80))
        dao.upsert(session("s2", "b", outcome = "ABANDONED", efficiency = null))
        dao.upsert(session("s3", "b", outcome = "WITNESS", efficiency = 60))
        dao.upsert(session("s4", "c", outcome = "BUDGET", efficiency = null))
        dao.upsert(session("open", "c", endedAt = null)) // not finished: ignored
        dao.upsert(session("bot", "a", actorId = "scatter", outcome = "WITNESS", efficiency = 10)) // other actor

        val stats = dao.observeFamilyStats("me").first()

        assertEquals(
            listOf(
                FamilyStatRow(family = "duplicates", played = 3, won = 2, meanEfficiency = 70.0),
                FamilyStatRow(family = "overflow", played = 1, won = 0, meanEfficiency = null),
            ),
            stats,
        )
        assertEquals("duplicates", stats.first().toModel().family)
    }

    @Test
    fun `ProbeAttemptDao round-trips the probe, orders by ordinal and sets grades`() = runTest {
        val dao = database.probeAttemptDao()
        val probe = Probe(ProbeValue.IntArrV(listOf(3, 9, 9)))
        dao.upsert(attempt("s1#2", "s1", 2, probe))
        dao.upsert(attempt("s1#1", "s1", 1, Probe(ProbeValue.IntArrV(listOf(1)))))
        dao.upsert(attempt("s2#1", "s2", 1, probe))

        val rows = dao.getBySession("s1")
        assertEquals(listOf(1, 2), rows.map { it.ordinal })
        assertEquals(probe, rows[1].toModel().probe)
        assertEquals(rows[1], rows[1].toModel().toEntity())

        dao.setGrade("s1#2", "SHARP")
        assertEquals("SHARP", dao.getById("s1#2")!!.grade)
        assertNull(dao.getById("s1#1")!!.grade)
        assertEquals(2, dao.observeBySession("s1").first().size)
    }

    @Test
    fun `WitnessDao observes by case newest first and finds the latest minimal witness`() = runTest {
        val dao = database.witnessDao()
        val found = Probe(ProbeValue.IntArrV(listOf(7, 3, 3, 9)))
        val minimal = Probe(ProbeValue.IntArrV(listOf(0, 0)))
        dao.upsert(witness("w1", "c1", found, found, isMinimal = false, createdAt = 1).toEntity())
        dao.upsert(witness("w2", "c1", found, minimal, isMinimal = true, createdAt = 2).toEntity())
        dao.upsert(witness("w3", "c1", found, minimal, isMinimal = true, createdAt = 3).toEntity())
        dao.upsert(witness("w4", "c2", found, minimal, isMinimal = true, createdAt = 4).toEntity())

        assertEquals(listOf("w3", "w2", "w1"), dao.observeByCase("c1").first().map { it.id })
        val best = dao.minimalForCase("c1")!!.toModel()
        assertEquals("w3", best.id)
        assertEquals(minimal, best.minimalProbe)
        assertEquals(found, best.probe)
        assertNull(dao.minimalForCase("none"))
    }

    @Test
    fun `WitnessDao round-trips a Stress recipe`() = runTest {
        val dao = database.witnessDao()
        val recipe = ProbeRecipe(family = "sorted-up", size = 2048, seed = 42, defaults = Probe(ProbeValue.IntArrV(emptyList())))
        val witness = witness("w", "s01", Probe(ProbeValue.IntArrV(listOf(1, 2))), Probe(ProbeValue.IntArrV(listOf(1, 2))), true, 1)
            .copy(recipe = recipe, splitKind = SplitKind.COST)

        dao.upsert(witness.toEntity())

        assertEquals(witness, dao.getById("w")!!.toModel())
    }

    private fun case(id: String, family: String) = CaseEntity(
        id = id,
        title = id,
        claimKind = "REFUTE",
        family = family,
        tagsJson = "[]",
        source = "BUNDLED",
        manifestJson = "{}",
        contractSource = "",
        resilience = 1500.0,
        resilienceDeviation = 350.0,
        resilienceVolatility = 0.06,
        parProbes = 6,
        sortOrder = 0,
        corpusVersion = 1,
        createdAt = 0,
    )

    private fun session(
        id: String,
        caseId: String,
        startedAt: Long = 0,
        actorId: String = "me",
        outcome: String? = null,
        efficiency: Int? = null,
        endedAt: Long? = if (outcome != null) 10 else null,
    ) = SessionEntity(
        id = id,
        caseId = caseId,
        actorKind = if (actorId == "me") "HUMAN" else "PROBER",
        actorId = actorId,
        seed = 42,
        platform = "desktop-jvm",
        startedAt = startedAt,
        endedAt = endedAt,
        outcome = outcome,
        efficiency = efficiency,
    )

    private fun attempt(id: String, sessionId: String, ordinal: Int, probe: Probe) = ProbeAttemptEntity(
        id = id,
        sessionId = sessionId,
        ordinal = ordinal,
        probeJson = ProbeJson.encode(probe),
        valid = true,
        split = false,
        proximity = 0.5f,
        gateIndex = 1,
        gateCount = 2,
        pathSignature = -123456789L,
        elements = 3,
        thinkMillis = 4120,
        createdAt = 0,
    )

    private fun witness(id: String, caseId: String, probe: Probe, minimal: Probe, isMinimal: Boolean, createdAt: Long) = Witness(
        id = id,
        caseId = caseId,
        sessionId = "s1",
        probe = probe,
        minimalProbe = minimal,
        isMinimal = isMinimal,
        splitKind = SplitKind.OUTPUT,
        partitionSignature = "0|1",
        reductionEvaluations = 12,
        createdAt = createdAt,
    )
}
