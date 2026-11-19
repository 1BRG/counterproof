package dev.counterproof.app.data.source.local

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.TunnelRepository
import dev.counterproof.app.data.source.local.entity.TunnelRunEntity
import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.TunnelRun
import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.engine.tunnel.SweepPoint
import dev.counterproof.app.engine.vm.TrapKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Room 3 tests for `TunnelRunDao` and [TunnelRepository]. */
class TunnelRunDaoTest {
    private lateinit var database: AppDatabase
    private val executor = BackgroundExecutor(Dispatchers.Default)

    @BeforeTest
    fun setUp() {
        database = inMemoryDatabase()
    }

    @AfterTest
    fun tearDown() {
        database.close()
    }

    private val points = listOf(
        SweepPoint(16, 2_674, 410),
        SweepPoint(32, 9_474, 1_420, recipeSeed = 43L),
        SweepPoint(2048, 95_523, 14_143, TrapKind.StackOverflow),
    )

    private fun run(id: String, caseId: String = "tree-height-recursive", createdAt: Long = 10L, fitted: ComplexityClass? = ComplexityClass.N) = TunnelRun(
        id = id,
        caseId = caseId,
        laneOrdinal = 0,
        family = "bamboo",
        seed = 42L,
        points = points,
        fittedClass = fitted,
        runnerUpClass = fitted?.let { ComplexityClass.N_LOG_N },
        confident = fitted != null,
        exponent = fitted?.let { 1.0024 },
        r2 = fitted?.let { 0.99999 },
        overBudgetAtN = 2048,
        createdAt = createdAt,
    )

    @Test
    fun upsertGetAndObserveByCaseNewestFirst() = runTest {
        val dao = database.tunnelRunDao()
        dao.upsert(run("a", createdAt = 10L).toEntity())
        dao.upsert(run("b", createdAt = 30L).toEntity())
        dao.upsert(run("c", createdAt = 20L).toEntity())
        dao.upsert(run("other", caseId = "string-build").toEntity())

        assertEquals(listOf("b", "c", "a"), dao.observeByCase("tree-height-recursive").first().map { it.id })
        assertEquals(listOf("other"), dao.observeByCase("string-build").first().map { it.id })
        assertTrue(dao.observeByCase("nothing").first().isEmpty())

        // Upsert replaces by id.
        dao.upsert(run("a", createdAt = 40L, fitted = null).toEntity())
        val a = dao.getById("a")!!
        assertNull(a.fittedClass)
        assertEquals(listOf("a", "b", "c"), dao.observeByCase("tree-height-recursive").first().map { it.id })
        assertNull(dao.getById("missing"))
    }

    @Test
    fun repositoryRoundTripsEveryField() = runTest {
        val repository = TunnelRepository(database.tunnelRunDao(), executor)
        val fitted = run("fit")
        val unfitted = run("bare", createdAt = 5L, fitted = null)
        repository.save(fitted).getOrThrow()
        repository.save(unfitted).getOrThrow()

        assertEquals(fitted, repository.get("fit").getOrThrow())
        assertEquals(unfitted, repository.get("bare").getOrThrow())
        assertNull(repository.get("missing").getOrThrow())
        assertEquals(listOf(fitted, unfitted), repository.observeByCase("tree-height-recursive").first())
        assertEquals(points, repository.get("fit").getOrThrow()!!.points, "trap kinds and median seeds survive the JSON column")
    }

    @Test
    fun malformedColumnsDecodeSafely() {
        val row = TunnelRunEntity("x", "c", 0, "random", 1L, "not json", "NOT_A_CLASS", null, false, null, null, null, 0L)
        val model = row.toModel()
        assertEquals(emptyList(), model.points)
        assertNull(model.fittedClass)
        assertNull(model.runnerUpClass)
    }
}
