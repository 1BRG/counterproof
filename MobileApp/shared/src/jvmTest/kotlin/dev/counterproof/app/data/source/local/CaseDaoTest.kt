package dev.counterproof.app.data.source.local

import dev.counterproof.app.data.source.local.entity.CaseEntity
import dev.counterproof.app.data.source.local.entity.LaneEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.LaneStatus
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneRole
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Room 3 tests for [dev.counterproof.app.data.source.local.dao.CaseDao] and `LaneDao` on an in-memory database. */
class CaseDaoTest {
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
    fun `upsert then getById round-trips and maps to the domain model`() = runTest {
        val dao = database.caseDao()
        val row = case("max-zero-seed", sortOrder = 0, tags = """["R01","arrays"]""")
        dao.upsert(row)

        assertEquals(row, dao.getById("max-zero-seed"))
        val model = row.toModel()
        assertEquals(ClaimKind.REFUTE, model.claim)
        assertEquals(CaseSource.BUNDLED, model.source)
        assertEquals(listOf("R01", "arrays"), model.tags)
        assertEquals(950.0, model.resilience.rating)
    }

    @Test
    fun `observeAll orders by sortOrder`() = runTest {
        val dao = database.caseDao()
        dao.upsert(case("c", sortOrder = 2))
        dao.upsert(case("a", sortOrder = 0))
        dao.upsert(case("b", sortOrder = 1))

        assertEquals(listOf("a", "b", "c"), dao.observeAll().first().map { it.id })
    }

    @Test
    fun `observeByKind keeps only that claim, in order`() = runTest {
        val dao = database.caseDao()
        dao.upsert(case("r2", sortOrder = 3))
        dao.upsert(case("a1", sortOrder = 1, claim = ClaimKind.ARBITRATE))
        dao.upsert(case("r1", sortOrder = 2))

        assertEquals(listOf("r1", "r2"), dao.observeByKind(ClaimKind.REFUTE.name).first().map { it.id })
        assertEquals(listOf("a1"), dao.observeByKind(ClaimKind.ARBITRATE.name).first().map { it.id })
        assertTrue(dao.observeByKind(ClaimKind.STRESS.name).first().isEmpty())
    }

    @Test
    fun `updateResilience writes the triple`() = runTest {
        val dao = database.caseDao()
        dao.upsert(case("x"))

        dao.updateResilience("x", 1012.5, 210.0, 0.059)

        val row = dao.getById("x")!!
        assertEquals(1012.5, row.resilience)
        assertEquals(210.0, row.resilienceDeviation)
        assertEquals(0.059, row.resilienceVolatility)
    }

    @Test
    fun `markClosed keeps the first close time and the larger bestEfficiency`() = runTest {
        val dao = database.caseDao()
        dao.upsert(case("x"))

        dao.markClosed("x", at = 100, efficiency = 60)
        assertEquals(100L, dao.getById("x")!!.closedAt)
        assertEquals(60, dao.getById("x")!!.bestEfficiency)

        dao.markClosed("x", at = 200, efficiency = 40)
        assertEquals(100L, dao.getById("x")!!.closedAt)
        assertEquals(60, dao.getById("x")!!.bestEfficiency)

        dao.markClosed("x", at = 300, efficiency = 85)
        assertEquals(85, dao.getById("x")!!.bestEfficiency)

        dao.markClosed("x", at = 400, efficiency = null)
        assertEquals(85, dao.getById("x")!!.bestEfficiency)
    }

    @Test
    fun `countBundled and deleteOldBundled only touch bundled rows of older versions`() = runTest {
        val dao = database.caseDao()
        val lanes = database.laneDao()
        dao.upsert(case("old", corpusVersion = 1))
        lanes.upsert(lane("old", 0))
        dao.upsert(case("new-a", corpusVersion = 2))
        dao.upsert(case("new-b", corpusVersion = 2))
        dao.upsert(case("imported", corpusVersion = 0, source = CaseSource.IMPORTED))

        assertEquals(1, dao.countBundled(1))
        assertEquals(2, dao.countBundled(2))

        assertEquals(1, dao.deleteOldBundled(2))

        assertNull(dao.getById("old"))
        assertTrue(lanes.getByCase("old").isEmpty())
        assertEquals(setOf("new-a", "new-b", "imported"), dao.getAll().map { it.id }.toSet())
    }

    @Test
    fun `installCase keeps progress and replaces lanes`() = runTest {
        val dao = database.caseDao()
        val lanes = database.laneDao()
        dao.installCase(case("x", createdAt = 10), listOf(lane("x", 0), lane("x", 1), lane("x", 2)))
        dao.markClosed("x", at = 50, efficiency = 70)
        dao.updateResilience("x", 1111.0, 200.0, 0.05)

        dao.installCase(case("x", title = "Renamed", createdAt = 99), listOf(lane("x", 0), lane("x", 1)))

        val row = dao.getById("x")!!
        assertEquals("Renamed", row.title)
        assertEquals(10L, row.createdAt)
        assertEquals(50L, row.closedAt)
        assertEquals(70, row.bestEfficiency)
        assertEquals(1111.0, row.resilience)
        assertEquals(200.0, row.resilienceDeviation)
        assertEquals(listOf(0, 1), lanes.getByCase("x").map { it.ordinal })
    }

    @Test
    fun `LaneDao getByCase orders by ordinal and maps roles`() = runTest {
        val lanes = database.laneDao()
        lanes.upsertAll(listOf(lane("x", 1, role = LaneRole.REFERENCE), lane("x", 0), lane("y", 0)))

        val rows = lanes.getByCase("x")
        assertEquals(listOf("x#0", "x#1"), rows.map { it.id })
        assertEquals(listOf(LaneRole.SUSPECT, LaneRole.REFERENCE), rows.map { it.toModel().role })
        assertEquals(rows, lanes.observeByCase("x").first())
    }

    @Test
    fun `setStatus strikes a lane and resetStatuses restores every lane of the case`() = runTest {
        val lanes = database.laneDao()
        lanes.upsertAll(listOf(lane("x", 0), lane("x", 1), lane("y", 0)))

        lanes.setStatus("x#1", LaneStatus.STRUCK.name, "ruling-1")
        lanes.setStatus("y#0", LaneStatus.STRUCK.name, null)

        val struck = lanes.getById("x#1")!!.toModel()
        assertEquals(LaneStatus.STRUCK, struck.status)
        assertEquals("ruling-1", struck.struckByRulingId)

        lanes.resetStatuses("x")

        assertTrue(lanes.getByCase("x").all { it.status == LaneStatus.ACTIVE.name && it.struckByRulingId == null })
        assertEquals(LaneStatus.STRUCK.name, lanes.getById("y#0")!!.status)
    }

    private fun case(
        id: String,
        sortOrder: Int = 0,
        claim: ClaimKind = ClaimKind.REFUTE,
        source: CaseSource = CaseSource.BUNDLED,
        corpusVersion: Int = 1,
        title: String = "Case $id",
        tags: String = "[]",
        createdAt: Long = 1,
    ) = CaseEntity(
        id = id,
        title = title,
        claimKind = claim.name,
        family = "duplicates",
        tagsJson = tags,
        source = source.name,
        manifestJson = "{}",
        contractSource = "fun contract(a: IntArray) {}",
        resilience = 950.0,
        resilienceDeviation = 350.0,
        resilienceVolatility = 0.06,
        parProbes = 5,
        sortOrder = sortOrder,
        corpusVersion = corpusVersion,
        createdAt = createdAt,
    )

    private fun lane(caseId: String, ordinal: Int, role: LaneRole = LaneRole.SUSPECT) = LaneEntity(
        id = "$caseId#$ordinal",
        caseId = caseId,
        ordinal = ordinal,
        label = "Lane $ordinal",
        role = role.name,
        sealed = role == LaneRole.REFERENCE,
        sourceText = "fun solve(a: IntArray): Int = 0",
        origin = "AUTHORED",
        status = LaneStatus.ACTIVE.name,
    )
}
