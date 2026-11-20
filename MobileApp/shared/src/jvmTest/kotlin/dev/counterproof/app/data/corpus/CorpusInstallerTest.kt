package dev.counterproof.app.data.corpus

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CapsuleRepository
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.local.AppDatabase
import dev.counterproof.app.data.source.local.inMemoryDatabase
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.usecase.InstallCorpusUseCase
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.readBundledBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Installs the real bundled corpus (`files/corpus/`) into an in-memory Room database. */
class CorpusInstallerTest {
    private lateinit var database: AppDatabase
    private lateinit var cases: CaseRepository
    private lateinit var capsules: CapsuleRepository
    private val prefs = FakeUserPreferences()
    private val engine = BenchEngine()

    @BeforeTest
    fun setUp() {
        database = inMemoryDatabase()
        cases = CaseRepository(database.caseDao(), database.laneDao(), BackgroundExecutor(Dispatchers.Default))
        capsules = CapsuleRepository(database.capsuleDao(), BackgroundExecutor(Dispatchers.Default))
    }

    @AfterTest
    fun tearDown() {
        database.close()
    }

    private fun CoroutineScope.settings() = SettingsRepository(prefs, this)

    private fun installer(
        settings: SettingsRepository,
        readBytes: suspend (String) -> ByteArray = ::readBundledBytes,
        withCapsules: Boolean = false,
    ) = CorpusInstaller(engine, cases, settings, readBytes, clock = { 1_000L }, capsules = if (withCapsules) capsules else null)

    @Test
    fun `fresh install writes every bundled case, longest-run first, and records the version`() = runTest {
        val settings = backgroundScope.settings()
        val ids = CaseFixtures.corpusIds()
        val version = CaseFixtures.corpusVersion()
        val installedOrder = mutableListOf<String>()

        val report = installer(settings).install { installedOrder += it }

        assertEquals(40, ids.size)
        assertEquals(5, version)
        assertEquals(false, report.upToDate)
        assertTrue(report.skipped.isEmpty(), "skipped: ${report.skipped}")
        assertEquals(CorpusInstaller.FIRST_CASE_ID, report.installed.first())
        assertEquals(report.installed, installedOrder)
        assertEquals(ids.toSet(), report.installed.toSet())
        assertEquals(ids.size, cases.countBundled(version).getOrThrow())
        assertEquals(version, settings.current().corpusVersion)

        // Display order follows index.json, not install order.
        assertEquals(ids, cases.getAll().getOrThrow().map { it.id })
    }

    @Test
    fun `installed rows rebuild the bundled spec and compile`() = runTest {
        val settings = backgroundScope.settings()
        installer(settings).install()

        val summary = cases.getCase("longest-run").getOrThrow()
        assertNotNull(summary)
        assertEquals(ClaimKind.REFUTE, summary.claim)
        assertEquals("duplicates", summary.family)
        assertEquals(CaseSource.BUNDLED, summary.source)
        assertEquals(950.0, summary.resilience.rating)
        assertEquals(5, summary.parProbes)
        assertEquals(1_000L, summary.createdAt)

        val lanes = cases.getLanes("longest-run").getOrThrow()
        assertEquals(listOf("longest-run#0", "longest-run#1"), lanes.map { it.id })
        assertEquals(listOf(LaneRole.SUSPECT, LaneRole.REFERENCE), lanes.map { it.role })
        assertEquals(listOf(false, true), lanes.map { it.sealed })

        for (id in CaseFixtures.corpusIds()) {
            val stored = cases.loadSpec(id).getOrThrow()
            assertEquals(CaseFixtures.loadSpec(id), stored, id)
            assertIs<CompileOutcome.Success>(engine.compile(stored!!), id)
        }
        assertNull(cases.loadSpec("missing").getOrThrow())
    }

    @Test
    fun `a current corpus is not reinstalled`() = runTest {
        val settings = backgroundScope.settings()
        installer(settings).install()

        val again = installer(settings).install()

        assertTrue(again.upToDate)
        assertTrue(again.installed.isEmpty())
    }

    @Test
    fun `reinstall keeps closedAt, bestEfficiency and Resilience`() = runTest {
        val settings = backgroundScope.settings()
        installer(settings).install()
        cases.markClosed("sum-int", at = 77, efficiency = 64).getOrThrow()
        cases.updateResilience("sum-int", RatingSnapshot(1234.0, 120.0, 0.05)).getOrThrow()
        settings.update { it.copy(corpusVersion = 0) } // force a reinstall

        val report = installer(settings).install()

        assertEquals(false, report.upToDate)
        val row = cases.getCase("sum-int").getOrThrow()!!
        assertEquals(77L, row.closedAt)
        assertEquals(64, row.bestEfficiency)
        assertEquals(RatingSnapshot(1234.0, 120.0, 0.05), row.resilience)
    }

    @Test
    fun `bundled cases of an older corpus are removed`() = runTest {
        val settings = backgroundScope.settings()
        val stale = CaseFixtures.loadSpec("max-zero-seed").let { it.copy(manifest = it.manifest.copy(id = "retired-case")) }
        cases.install(stale, CaseSource.BUNDLED, corpusVersion = 0, sortOrder = 99, createdAt = 0).getOrThrow()

        val report = installer(settings).install()

        assertEquals(1, report.removed)
        assertNull(cases.getCase("retired-case").getOrThrow())
        assertTrue(cases.getLanes("retired-case").getOrThrow().isEmpty())
    }

    @Test
    fun `a case that does not compile is skipped and the rest install`() = runTest {
        val settings = backgroundScope.settings()
        val broken: suspend (String) -> ByteArray = { path ->
            if (path == "files/corpus/sum-int/lane_0.kite") "fun solve(".encodeToByteArray() else readBundledBytes(path)
        }

        val report = installer(settings, broken).install()

        assertEquals(setOf("sum-int"), report.skipped.keys)
        assertTrue(report.skipped.getValue("sum-int").startsWith("does not compile"))
        assertEquals(39, report.installed.size)
        assertNull(cases.getCase("sum-int").getOrThrow())
    }

    @Test
    fun `the use case opens longest-run on first launch`() = runTest {
        val settings = backgroundScope.settings()
        val holder = BenchSessionHolder()

        val report = InstallCorpusUseCase(installer(settings), cases, settings, holder)().getOrThrow()

        assertEquals(40, report.installed.size)
        assertEquals("longest-run", holder.openCaseId.value)
    }

    @Test
    fun `the use case reopens the last case and never replaces an open one`() = runTest {
        val settings = backgroundScope.settings()
        installer(settings).install()
        settings.update { it.copy(lastCaseId = "coins-greedy") }

        val holder = BenchSessionHolder()
        InstallCorpusUseCase(installer(settings), cases, settings, holder)().getOrThrow()
        assertEquals("coins-greedy", holder.openCaseId.value)

        val busy = BenchSessionHolder().apply { open("mean-empty") }
        InstallCorpusUseCase(installer(settings), cases, settings, busy)().getOrThrow()
        assertEquals("mean-empty", busy.openCaseId.value)
    }

    @Test
    fun `on an upgrade the last case opens only once its new version is written`() = runTest {
        val settings = backgroundScope.settings()
        val version = CaseFixtures.corpusVersion()
        installer(settings).install()
        // The device holds coins-greedy from an older corpus; the bundled one is newer.
        cases.install(CaseFixtures.loadSpec("coins-greedy"), CaseSource.BUNDLED, corpusVersion = version - 1, sortOrder = 0, createdAt = 0).getOrThrow()
        settings.update { it.copy(corpusVersion = version - 1, lastCaseId = "coins-greedy") }
        val holder = BenchSessionHolder()
        val openWhileReading = mutableListOf<String?>()
        val spying: suspend (String) -> ByteArray = { path ->
            if (path == "files/corpus/coins-greedy/case.json") openWhileReading += holder.openCaseId.value
            readBundledBytes(path)
        }

        InstallCorpusUseCase(installer(settings, spying), cases, settings, holder)().getOrThrow()

        assertEquals(listOf<String?>(null), openWhileReading, "the stale coins-greedy must not be on the Bench while it is being replaced")
        assertEquals("coins-greedy", holder.openCaseId.value, "the upgrade reopens the last case, not longest-run")
        assertEquals(version, cases.getCase("coins-greedy").getOrThrow()?.corpusVersion)
    }

    @Test
    fun `a last case already at the bundled version opens before the install`() = runTest {
        val settings = backgroundScope.settings()
        installer(settings).install()
        settings.update { it.copy(corpusVersion = 0, lastCaseId = "coins-greedy") } // forces a same-version reinstall
        val holder = BenchSessionHolder()
        val openAtFirstRead = mutableListOf<String?>()
        val spying: suspend (String) -> ByteArray = { path ->
            if (path == "files/corpus/longest-run/case.json") openAtFirstRead += holder.openCaseId.value
            readBundledBytes(path)
        }

        InstallCorpusUseCase(installer(settings, spying), cases, settings, holder)().getOrThrow()

        assertEquals(listOf<String?>("coins-greedy"), openAtFirstRead)
    }

    @Test
    fun `bundled capsules install once as verified BUNDLED rows`() = runTest {
        val settings = backgroundScope.settings()

        val report = installer(settings, withCapsules = true).install()

        assertEquals(listOf("longest-run.cproof", "midpoint-overflow.cproof"), report.capsulesInstalled)
        assertTrue(report.capsulesSkipped.isEmpty(), "skipped: ${report.capsulesSkipped}")
        val rows = capsules.observeAll().first().sortedBy { it.id }
        assertEquals(listOf("bundled:longest-run", "bundled:midpoint-overflow"), rows.map { it.id })
        for (row in rows) {
            assertEquals(CapsuleOriginKind.BUNDLED, row.origin, row.id)
            assertEquals("desktop-jvm", row.originPlatform)
            assertTrue(row.verifiedHere, "${row.id}: ${row.verifyDetail}")
            assertNull(row.witnessId)
            assertEquals(1_000L, row.createdAt)
        }
        assertEquals(listOf("longest-run", "midpoint-overflow"), rows.map { it.caseId })

        settings.update { it.copy(corpusVersion = 0) } // force a reinstall: the tokens are already stored
        val again = installer(settings, withCapsules = true).install()

        assertTrue(again.capsulesInstalled.isEmpty())
        assertEquals(setOf("longest-run.cproof", "midpoint-overflow.cproof"), again.capsulesSkipped.keys)
        assertEquals(2, capsules.observeAll().first().size)
    }

    @Test
    fun `an installer without a capsule repository or capsule index installs no capsules`() = runTest {
        val settings = backgroundScope.settings()
        assertTrue(installer(settings).install().capsulesInstalled.isEmpty())

        settings.update { it.copy(corpusVersion = 0) }
        val noIndex: suspend (String) -> ByteArray = { path -> if (path.startsWith(CorpusInstaller.CAPSULE_DIR)) error("missing $path") else readBundledBytes(path) }
        val report = installer(settings, noIndex, withCapsules = true).install()

        assertTrue(report.capsulesInstalled.isEmpty())
        assertTrue(report.capsulesSkipped.isEmpty())
        assertTrue(capsules.observeAll().first().isEmpty())
    }

    @Test
    fun `an unreadable index fails the use case without throwing`() = runTest {
        val settings = backgroundScope.settings()
        val missing: suspend (String) -> ByteArray = { error("no such file: $it") }

        val result = InstallCorpusUseCase(installer(settings, missing), cases, settings, BenchSessionHolder())()

        assertTrue(result.isFailure)
    }
}
