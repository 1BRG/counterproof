package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.engine.fuzz.EquivalenceClass
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlin.test.fail

/**
 * The real repositories over [FakeBenchDatabase], the real engine and the real bundled corpus, for the Epic 8 use-case
 * tests ([ArbitrateUseCase], [DistillSuiteUseCase]). Fuzzing uses small epochs (4 batches of 64 probes).
 */
class ArbitrateTestEnv(scope: TestScope, telemetry: TelemetryLogger = TelemetryLogger.NoOp) {
    val db = FakeBenchDatabase()
    val dispatcher = StandardTestDispatcher(scope.testScheduler)
    val engine = BenchEngine()
    var now = 1_000L
    private var ids = 0

    val cases = db.caseRepository(dispatcher)
    val sessions = db.sessionRepository(dispatcher, clock = { now }, newId = { "s${++ids}" })
    val witnesses = db.witnessRepository(dispatcher)
    val rulings = db.rulingRepository(dispatcher)
    val suites = db.suiteRepository(dispatcher)

    val arbitrate = ArbitrateUseCase(
        engine = engine,
        cases = cases,
        rulings = rulings,
        sessions = sessions,
        witnesses = witnesses,
        engineDispatcher = dispatcher,
        platform = "desktop-jvm",
        clock = { now },
        newId = { "id${++ids}" },
        telemetry = telemetry,
    )

    val distill = DistillSuiteUseCase(
        engine = engine,
        cases = cases,
        witnesses = witnesses,
        rulings = rulings,
        suites = suites,
        engineDispatcher = dispatcher,
        clock = { now },
        newId = { "suite${++ids}" },
        telemetry = telemetry,
    )

    suspend fun install(id: String) {
        cases.install(CaseFixtures.loadSpec(id), CaseSource.BUNDLED, corpusVersion = 3, sortOrder = 0, createdAt = 0).getOrThrow()
    }

    suspend fun open(id: String, seed: Long = SEED, maxEpochs: Int = 40): ArbitrationSession = arbitrate.open(id, seed) { it.copy(batchSize = 64, batchesPerEpoch = 4, maxEpochs = maxEpochs) }.getOrThrow()

    companion object {
        const val SEED = 7L
        const val MERGE = "merge-intervals"
        const val ANAGRAMS = "anagrams"

        /** Runs epochs until [found] returns a class (or fails after [epochs]). */
        suspend fun ArbitrationSession.awaitClass(epochs: Int = 12, found: (List<EquivalenceClass>) -> EquivalenceClass?): EquivalenceClass {
            repeat(epochs) {
                found(openClasses)?.let { return it }
                runEpoch()
            }
            return found(openClasses) ?: fail("no matching class after $epochs epochs; open: ${openClasses.map { it.partition.signature }}")
        }
    }
}
