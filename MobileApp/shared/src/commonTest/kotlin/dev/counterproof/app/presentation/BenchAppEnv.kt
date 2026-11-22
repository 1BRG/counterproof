package dev.counterproof.app.presentation

import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.preferences.FakeUserPreferences
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FakeBenchDatabase
import dev.counterproof.app.fixtures.readBundledBytes
import dev.counterproof.app.presentation.screens.bench.BenchEffect
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.BenchViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlin.time.TestTimeSource

/**
 * The whole app below the UI for ViewModel tests: the real engine, the real repositories over one [FakeBenchDatabase],
 * real use cases and real bundled files ([readBundledBytes]) for the corpus, capsules and ghosts. [newBench] builds a
 * Bench ViewModel the way Koin does, so a second one sharing [settings] is a second launch.
 */
class BenchAppEnv(
    val dispatcher: CoroutineDispatcher,
    val settings: SettingsRepository,
    val db: FakeBenchDatabase = FakeBenchDatabase(),
    val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) {
    private var ids = 0
    var now = DAY_100

    val engine = BenchEngine()
    val holder = BenchSessionHolder()
    val cases = db.caseRepository(dispatcher)
    val sessions = db.sessionRepository(dispatcher, clock = { now }, newId = { "s${++ids}" })
    val witnesses = db.witnessRepository(dispatcher)
    val ratings = db.ratingRepository(dispatcher, settings)
    val capsules = db.capsuleRepository(dispatcher)
    val concludeSession = ConcludeSessionUseCase(sessions, witnesses, cases, ratings, telemetry = telemetry)

    fun sealWitness(platform: String) = SealWitnessUseCase(
        cases = cases,
        witnesses = witnesses,
        capsules = capsules,
        engine = engine,
        engineDispatcher = dispatcher,
        platform = platform,
        clock = { now },
        newId = { "cap${++ids}" },
        telemetry = telemetry,
    )

    suspend fun installLongestRun() {
        cases.install(CaseFixtures.loadSpec("longest-run"), CaseSource.BUNDLED, corpusVersion = 2, sortOrder = 0, createdAt = 0).getOrThrow()
    }

    fun newBench(reductionFrameMillis: Long = 220L, sealPlatform: String = "desktop-jvm", autoReduce: Boolean = true): BenchViewModel = BenchViewModel(
        sessionHolder = holder,
        cases = cases,
        engine = engine,
        sessions = sessions,
        witnesses = witnesses,
        concludeSession = concludeSession,
        sealWitness = sealWitness(sealPlatform),
        settings = settings,
        engineDispatcher = dispatcher,
        clock = { now++ },
        timeSource = TestTimeSource(),
        reductionFrameMillis = reductionFrameMillis,
        autoReduce = autoReduce,
        readBytes = ::readBundledBytes,
        telemetry = telemetry,
    )

    companion object {
        /** Day 100 in epoch millis, so Glicko-2 periods are well defined. */
        const val DAY_100 = 100L * 86_400_000L

        /** Settings over fresh preferences, loaded (first launch: intro not seen, motion allowed). */
        fun TestScope.freshSettings(): SettingsRepository = SettingsRepository(FakeUserPreferences(), backgroundScope).also { runCurrent() }

        /** Every state and effect [vm] publishes, collected without conflation delays. */
        fun TestScope.record(vm: BenchViewModel): Pair<List<BenchUiState>, List<BenchEffect>> {
            val states = mutableListOf<BenchUiState>()
            val effects = mutableListOf<BenchEffect>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.toList(states) }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
            return states to effects
        }
    }
}
