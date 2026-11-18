package dev.counterproof.app.data.source.local

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.CapsuleRepository
import dev.counterproof.app.data.repository.RatingRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.SuiteRepository
import dev.counterproof.app.data.source.local.entity.CapsuleEntity
import dev.counterproof.app.data.source.local.entity.DistilledSuiteEntity
import dev.counterproof.app.data.source.local.entity.RatingHistoryEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.Capsule
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.domain.model.DistilledSuite
import dev.counterproof.app.domain.model.RatingSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Room 3 tests for `RatingHistoryDao`, `CapsuleDao` and `DistilledSuiteDao`, and their repositories. */
class RatingAndCapsuleDaoTest {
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

    private fun rating(actor: String, rating: Double, at: Long, session: String? = "s$at") = RatingHistoryEntity(actorId = actor, rating = rating, deviation = 200.0, volatility = 0.06, sessionId = session, at = at)

    private fun capsule(id: String, token: String, createdAt: Long, origin: String = "LOCAL") = CapsuleEntity(
        id = id,
        caseId = "longest-run",
        witnessId = "w-$id",
        title = "Longest increasing run",
        token = token,
        origin = origin,
        originPlatform = "android",
        hashHi = -42L,
        hashLo = 7L,
        verifiedHere = true,
        verifyDetail = "Verified",
        createdAt = createdAt,
    )

    private fun suite(id: String, caseId: String, createdAt: Long) = DistilledSuiteEntity(id, caseId, """[{"probe":1}]""", 12, 5, 1, "class XDistilledTest", createdAt)

    @Test
    fun `rating history appends with increasing seq per actor and returns the latest`() = runTest {
        val dao = database.ratingHistoryDao()
        val a = dao.insert(rating("me", 1500.0, 1))
        val b = dao.insert(rating("case:longest-run", 950.0, 2))
        val c = dao.insert(rating("me", 1520.0, 3, session = null))

        assertTrue(a < b && b < c)
        assertEquals(listOf(1500.0, 1520.0), dao.observe("me").first().map { it.rating })
        assertEquals(1520.0, dao.latest("me")?.rating)
        assertNull(dao.latest("me")?.sessionId)
        assertEquals(950.0, dao.latest("case:longest-run")?.rating)
        assertNull(dao.latest("nobody"))
        val model = dao.latest("me")!!.toModel()
        assertEquals(RatingSnapshot(1520.0, 200.0, 0.06), model.rating)
        assertEquals(c, model.seq)
    }

    @Test
    fun `capsules are found by token and observed newest first`() = runTest {
        val dao = database.capsuleDao()
        dao.upsert(capsule("old", "cp1.aaa.00000001", createdAt = 10))
        dao.upsert(capsule("new", "cp1.bbb.00000002", createdAt = 20, origin = "IMPORTED"))
        dao.upsert(capsule("tie", "cp1.ccc.00000003", createdAt = 20))

        assertEquals(listOf("new", "tie", "old"), dao.observeAll().first().map { it.id })
        assertEquals("old", dao.findByToken("cp1.aaa.00000001")?.id)
        assertNull(dao.findByToken("cp1.zzz.00000000"))
        val model = dao.getById("new")!!.toModel()
        assertEquals(CapsuleOriginKind.IMPORTED, model.origin)
        assertEquals(-42L, model.hashHi)
        assertEquals(CapsuleOriginKind.IMPORTED, capsule("x", "t", 0, origin = "FROM_THE_FUTURE").toModel().origin, "unknown origins read as imported")
    }

    @Test
    fun `distilled suites give the latest per case`() = runTest {
        val dao = database.distilledSuiteDao()
        dao.upsert(suite("a1", "a", 1))
        dao.upsert(suite("a2", "a", 5))
        dao.upsert(suite("b1", "b", 3))

        assertEquals("a2", dao.latestForCase("a")?.id)
        assertNull(dao.latestForCase("c"))
        assertEquals(listOf("a2", "b1", "a1"), dao.observeAll().first().map { it.id })
    }

    @Test
    fun `rating repository writes the player's Rigor to DataStore and history, a case's to history only`() = runTest {
        val settings = SettingsRepository(FakeUserPreferences(), backgroundScope)
        runCurrent()
        val repo = RatingRepository(settings, database.ratingHistoryDao(), executor)
        val after = RatingSnapshot(1532.5, 190.0, 0.0599)

        repo.recordRating(BenchSession.ACTOR_ME, after, "s1", at = 1_000, lastPlayedDay = 100).getOrThrow()
        repo.recordRating(RatingRepository.caseActorId("longest-run"), RatingSnapshot(930.0, 300.0, 0.06), "s1", at = 1_000, lastPlayedDay = 100).getOrThrow()

        assertEquals(after, repo.currentRigor())
        assertEquals(100, repo.rigorLastDay())
        assertEquals(after, repo.rigor.first())
        assertEquals(listOf(after), repo.observeHistory().first().map { it.rating })
        assertEquals("s1", repo.latest().getOrThrow()?.sessionId)
        assertEquals(930.0, repo.latest("case:longest-run").getOrThrow()?.rating?.rating)
        assertEquals(after, settings.current().rigor, "a case's rating never touches the player's Rigor")
    }

    @Test
    fun `capsule and suite repositories round-trip their models`() = runTest {
        val capsules = CapsuleRepository(database.capsuleDao(), executor)
        val stored = Capsule("c1", "longest-run", null, "Longest", "cp1.x.0000000a", CapsuleOriginKind.LOCAL, "desktop-jvm", 1, 2, verifiedHere = false, createdAt = 5)
        capsules.save(stored).getOrThrow()

        assertEquals(stored, capsules.get("c1").getOrThrow())
        assertEquals(stored, capsules.findByToken("cp1.x.0000000a").getOrThrow())
        val verified = capsules.updateVerification("c1", true, "Verified: 2 lanes").getOrThrow()
        assertEquals(stored.copy(verifiedHere = true, verifyDetail = "Verified: 2 lanes"), verified)
        assertEquals(listOf(verified), capsules.observeAll().first())
        assertNull(capsules.updateVerification("missing", true, null).getOrThrow())
        assertNull(capsules.get("missing").getOrThrow())

        val suites = SuiteRepository(database.distilledSuiteDao(), executor)
        val suite = DistilledSuite("s1", "longest-run", "[]", 4, 3, 0, "class LongestRunDistilledTest", 9)
        suites.save(suite).getOrThrow()
        assertEquals(suite, suites.get("s1").getOrThrow())
        assertEquals(suite, suites.latestForCase("longest-run").getOrThrow())
        assertEquals(listOf(suite), suites.observeAll().first())
    }
}
