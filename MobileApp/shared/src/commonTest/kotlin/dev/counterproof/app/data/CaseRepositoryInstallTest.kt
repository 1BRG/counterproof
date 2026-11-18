package dev.counterproof.app.data

import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Initial Resilience deviation by case source (blueprint Section 4.5: bundled cases ship calibrated at 80). */
class CaseRepositoryInstallTest {
    @Test
    fun `bundled cases start at deviation 80, other sources at 350`() = runTest {
        val spec = CaseFixtures.loadSpec("longest-run")
        val bundled = FakeBenchDatabase().caseRepository(StandardTestDispatcher(testScheduler))
        bundled.install(spec, CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 0, createdAt = 0).getOrThrow()
        val imported = FakeBenchDatabase().caseRepository(StandardTestDispatcher(testScheduler))
        imported.install(spec, CaseSource.IMPORTED, corpusVersion = 1, sortOrder = 0, createdAt = 0).getOrThrow()

        val b = bundled.getCase("longest-run").getOrThrow()!!.resilience
        assertEquals(80.0, b.deviation)
        assertEquals(spec.manifest.resilience, b.rating)
        assertEquals(RatingSnapshot.DEFAULT_DEVIATION, imported.getCase("longest-run").getOrThrow()!!.resilience.deviation)
    }

    @Test
    fun `reinstalling a bundled case keeps the deviation it earned`() = runTest {
        val spec = CaseFixtures.loadSpec("longest-run")
        val cases = FakeBenchDatabase().caseRepository(StandardTestDispatcher(testScheduler))
        cases.install(spec, CaseSource.BUNDLED, corpusVersion = 1, sortOrder = 0, createdAt = 0).getOrThrow()
        cases.updateResilience("longest-run", RatingSnapshot(910.0, 72.5, 0.06)).getOrThrow()

        cases.install(spec, CaseSource.BUNDLED, corpusVersion = 2, sortOrder = 0, createdAt = 5).getOrThrow()

        assertEquals(RatingSnapshot(910.0, 72.5, 0.06), cases.getCase("longest-run").getOrThrow()!!.resilience)
    }
}
