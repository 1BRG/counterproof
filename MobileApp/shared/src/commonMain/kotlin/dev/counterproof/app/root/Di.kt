package dev.counterproof.app.root

import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.provider.ExecutorFactory
import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.corpus.CaseJsonImporter
import dev.counterproof.app.data.corpus.CorpusInstaller
import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CapsuleRepository
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.RatingRepository
import dev.counterproof.app.data.repository.RulingRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.SuiteRepository
import dev.counterproof.app.data.repository.TelemetryRepository
import dev.counterproof.app.data.repository.TunnelRepository
import dev.counterproof.app.data.repository.UserDataRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.source.preferences.PreferencesDataStoreProvider
import dev.counterproof.app.data.source.preferences.UserPreferences
import dev.counterproof.app.data.source.preferences.UserPreferencesImpl
import dev.counterproof.app.data.source.remote.HttpClientFactory
import dev.counterproof.app.data.telemetry.TelemetryExporter
import dev.counterproof.app.data.telemetry.TelemetryImporter
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.data.telemetry.ThesisSummary
import dev.counterproof.app.domain.usecase.ArbitrateUseCase
import dev.counterproof.app.domain.usecase.ClearUserDataUseCase
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.DistillResultCache
import dev.counterproof.app.domain.usecase.DistillSuiteUseCase
import dev.counterproof.app.domain.usecase.InstallCorpusUseCase
import dev.counterproof.app.domain.usecase.RunAgentUseCase
import dev.counterproof.app.domain.usecase.RunBoutUseCase
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.domain.usecase.VerifyCapsuleUseCase
import dev.counterproof.app.domain.usecase.capsulePlatformName
import dev.counterproof.app.engine.bots.BotRoster
import dev.counterproof.app.engine.bots.Prober
import dev.counterproof.app.engine.bots.SaboteurProber
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.debrief.AttemptClassifier
import dev.counterproof.app.engine.distill.SetCoverDistiller
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.tunnel.CurveFitter
import dev.counterproof.app.presentation.screens.agentrun.AgentRunViewModel
import dev.counterproof.app.presentation.screens.bench.BenchViewModel
import dev.counterproof.app.presentation.screens.bout.BoutViewModel
import dev.counterproof.app.presentation.screens.capsule.CapsuleViewModel
import dev.counterproof.app.presentation.screens.debrief.DebriefViewModel
import dev.counterproof.app.presentation.screens.distill.DistillViewModel
import dev.counterproof.app.presentation.screens.docket.DocketViewModel
import dev.counterproof.app.presentation.screens.foundry.FoundryViewModel
import dev.counterproof.app.presentation.screens.importdata.ImportDataViewModel
import dev.counterproof.app.presentation.screens.lab.LabViewModel
import dev.counterproof.app.presentation.screens.ledger.LedgerViewModel
import dev.counterproof.app.presentation.screens.lineage.LineageViewModel
import dev.counterproof.app.presentation.screens.replay.ReplayViewModel
import dev.counterproof.app.presentation.screens.rulings.RulingsViewModel
import dev.counterproof.app.presentation.screens.settings.SettingsViewModel
import dev.counterproof.app.presentation.screens.telemetry.TelemetryConsentViewModel
import dev.counterproof.app.presentation.screens.telemetry.TelemetryViewModel
import dev.counterproof.app.presentation.screens.tunnel.TunnelViewModel
import dev.counterproof.app.util.AppUtil
import dev.counterproof.app.util.ApplicationScope
import dev.counterproof.app.util.defaultAsyncDispatcher
import dev.counterproof.app.util.logging.Logger
import dev.counterproof.app.util.logging.NapierLogger
import dev.counterproof.app.util.logging.TelegramLogger
import dev.counterproof.app.util.platformEngineParallelism
import dev.counterproof.app.util.platformModule
import kotlinx.coroutines.Dispatchers
import org.koin.core.module.Module
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module
import kotlin.coroutines.CoroutineContext

/**
 * Koin module graph for the shared app. [AppInitializer] loads [appModules] at startup.
 * Layered by concern: [domainModule] (pure, empty), [engineModule] (the pure verification engine),
 * [dataModule] (infra + repositories), [useCaseModule] (multi-repository use cases),
 * [presentationModule] (ViewModels), plus the per-target expect/actual `platformModule`
 * (which includes the Room `databaseModule`), and [aiModule] (Koog executors, blueprint Section 2.2).
 */

// Empty by design — the domain layer is pure (models), nothing to inject.
private val domainModule = module {
}

// Pure engine services: stateless or internally confined, safe as singletons.
private val engineModule = module {
    single { BenchEngine(parallelism = platformEngineParallelism()) }
    single { Glicko2() }
    single { AttemptClassifier }
    single { CapsuleCodec }
    single { CapsuleVerifier(get()) }
    factory { SetCoverDistiller() }
    factory { CurveFitter() }

    // The four local probers (blueprint Section 6.1); the Wind Tunnel runs the roster's Saboteur.
    single<List<Prober>> { BotRoster.default() }
    single { get<List<Prober>>().filterIsInstance<SaboteurProber>().first() }
}

// The AI layer: Koog executors built from the provider settings, and the runner that runs and replays the agents.
private val aiModule = module {
    single { ExecutorFactory() }
    single {
        AgentRunner(
            executors = get(),
            settings = get(),
            cases = get(),
            runs = get(),
            sessions = get(),
            witnesses = get(),
            ratings = get(),
            engine = get(),
            glicko = get(),
            engineDispatcher = Dispatchers.Default, // CPU-bound: every tool runs the engine
            telemetry = get(),
        )
    }
}

// Infrastructure + repositories: scopes/dispatchers, preferences, network and loggers.
private val dataModule = module {
    singleOf(::ApplicationScope)
    factory { defaultAsyncDispatcher } bind CoroutineContext::class
    factory { BackgroundExecutor.IO } bind BackgroundExecutor::class

    // Preferences Source. The DataStore instance stays out of the Koin graph on
    // purpose — generic types erase to `DataStore`, so a second DataStore<T>
    // registered later would silently collide with this one.
    single { UserPreferencesImpl(get<PreferencesDataStoreProvider>().providePreferencesDataStore()) } bind UserPreferences::class

    // Remote source
    single { HttpClientFactory.default() }

    // Loggers
    factory { TelegramLogger(get(), get(), get()) } bind Logger::class
    factory { NapierLogger() } bind Logger::class

    // Repositories
    single { SettingsRepository(get(), get<ApplicationScope>()) }
    singleOf(::CaseRepository)
    single { SessionRepository(get(), get(), get()) }
    singleOf(::WitnessRepository)
    single { BenchSessionHolder() } // StateFlow<String?> of the open case id
    single { RatingRepository(get(), get(), get()) }
    singleOf(::CapsuleRepository)
    singleOf(::SuiteRepository)
    singleOf(::RulingRepository)
    singleOf(::TunnelRepository)
    singleOf(::AgentRunRepository)
    singleOf(::UserDataRepository)

    // Opt-in telemetry (blueprint Section 5.4): one buffered single writer on the application scope; the exporter
    // stamps lines with the capsule platform name and the app version.
    singleOf(::TelemetryRepository)
    single { TelemetryLogger(dao = get(), settings = get(), scope = get<ApplicationScope>()) }
    single {
        TelemetryExporter(
            dao = get(),
            settings = get(),
            appVersion = get<AppUtil>().getAppVersionInfo(),
            platform = capsulePlatformName(),
        )
    }

    // Bundled corpus
    single { CorpusInstaller(engine = get(), cases = get(), settings = get(), capsules = get(), agentRuns = get()) }

    // Desktop Import & Thesis Export (blueprint Sections 5.3 and 5.4): datasets and telemetry exports are read in memory.
    factory {
        CaseJsonImporter(
            engine = get(),
            cases = get(),
            engineDispatcher = Dispatchers.Default, // CPU-bound: every case compiles and runs its witnesses
            telemetry = get(),
        )
    }
    factory { TelemetryImporter(dao = get(), dispatcher = Dispatchers.Default, telemetry = get()) }
    factory { ThesisSummary(telemetry = get(), cases = get(), localPlatform = capsulePlatformName(), dispatcher = Dispatchers.Default) }
}

// Use cases that coordinate two or more repositories with the engine. No pass-through use cases.
private val useCaseModule = module {
    factoryOf(::InstallCorpusUseCase)
    factoryOf(::ClearUserDataUseCase)
    // The presentation layer's only door to the Koog agents (Lab, agent runs).
    factoryOf(::RunAgentUseCase)
    // Single: its mutex serialises concurrent conclusions of the same session.
    single {
        ConcludeSessionUseCase(
            sessions = get(),
            witnesses = get(),
            cases = get(),
            ratings = get(),
            classifier = get(),
            glicko = get(),
            telemetry = get(),
        )
    }
    factory {
        SealWitnessUseCase(
            cases = get(),
            witnesses = get(),
            capsules = get(),
            engine = get(),
            engineDispatcher = Dispatchers.Default, // CPU-bound: reduce, seal and verify
            codec = get(),
            verifier = get(),
            appVersion = get<AppUtil>().getAppVersionInfo(),
            telemetry = get(),
        )
    }
    factory {
        ArbitrateUseCase(
            engine = get(),
            cases = get(),
            rulings = get(),
            sessions = get(),
            witnesses = get(),
            engineDispatcher = Dispatchers.Default, // CPU-bound: fuzz epochs, strikes and reductions
            telemetry = get(),
        )
    }
    // Single: the newest distilled matrices, so the Ledger reopens a suite with its matrix.
    single { DistillResultCache() }
    factory {
        DistillSuiteUseCase(
            engine = get(),
            cases = get(),
            witnesses = get(),
            rulings = get(),
            suites = get(),
            engineDispatcher = Dispatchers.Default, // CPU-bound: every candidate runs on every lane
            cache = get(),
            telemetry = get(),
        )
    }
    // Single: its mutex serialises Bout conclusions (a Back and the ViewModel's clearing may both settle one).
    single {
        RunBoutUseCase(
            cases = get(),
            engine = get(),
            roster = get(),
            sessions = get(),
            ratings = get(),
            concludeSession = get(),
            glicko = get(),
            engineDispatcher = Dispatchers.Default, // CPU-bound: the prober's whole session runs up front
            telemetry = get(),
        )
    }
    factory {
        VerifyCapsuleUseCase(
            capsules = get(),
            cases = get(),
            verifier = get(),
            engineDispatcher = Dispatchers.Default,
            codec = get(),
            telemetry = get(),
        )
    }
}

// ViewModels, scoped per NavEntry.
private val presentationModule = module {
    viewModel {
        BenchViewModel(
            sessionHolder = get(),
            cases = get(),
            engine = get(),
            sessions = get(),
            witnesses = get(),
            concludeSession = get(),
            sealWitness = get(),
            settings = get(),
            engineDispatcher = Dispatchers.Default, // CPU-bound engine work; RunController narrows it to one thread for the Gauge
            telemetry = get(),
        )
    }
    viewModel { (sessionId: String) ->
        DebriefViewModel(
            sessionId = sessionId,
            sessions = get(),
            witnesses = get(),
            cases = get(),
            ratings = get(),
            sealWitness = get(),
            benchSession = get(),
            rulings = get(),
            roster = get(),
        )
    }
    viewModel { (capsuleId: String) ->
        CapsuleViewModel(
            capsuleId = capsuleId,
            capsules = get(),
            verifyCapsule = get(),
            benchSession = get(),
            appUtil = get(),
            engineDispatcher = Dispatchers.Default, // decoding a token and re-running its lanes is CPU-bound
        )
    }
    viewModel { DocketViewModel(cases = get(), settings = get(), benchSession = get()) }
    viewModel { LedgerViewModel(ratings = get(), sessions = get(), capsules = get(), suites = get(), cases = get()) }
    viewModel { LabViewModel(runs = get(), settings = get(), cases = get(), benchSession = get()) }
    // A negative initial step (Koin parameters are non-null) opens Replay at its default playhead.
    viewModel { (witnessId: String, initialStep: Long) ->
        ReplayViewModel(
            witnessId = witnessId,
            witnesses = get(),
            cases = get(),
            engine = get(),
            engineDispatcher = Dispatchers.Default,
            initialStep = initialStep.takeIf { it >= 0 },
            telemetry = get(),
        )
    }

    // The single owner of a case's live arbitration (the Bench only asks it to fuzz through BenchSessionHolder).
    viewModel { (caseId: String) ->
        RulingsViewModel(
            caseId = caseId,
            arbitrate = get(),
            rulings = get(),
            distillSuite = get(),
            settings = get(),
            appUtil = get(),
            benchSession = get(),
            witnesses = get(),
            telemetry = get(),
        )
    }
    // An empty suite id distills the case now; otherwise the stored suite opens.
    viewModel { (caseId: String, suiteId: String) ->
        DistillViewModel(
            caseId = caseId,
            suiteId = suiteId.ifEmpty { null },
            distillSuite = get(),
            suites = get(),
            cases = get(),
            appUtil = get(),
            settings = get(),
        )
    }

    // The Wind Tunnel of a case: sweeps, fits, the Stress verdict and the breach's session.
    viewModel { (caseId: String) ->
        TunnelViewModel(
            caseId = caseId,
            cases = get(),
            engine = get(),
            tunnels = get(),
            sessions = get(),
            witnesses = get(),
            concludeSession = get(),
            sealWitness = get(),
            settings = get(),
            engineDispatcher = Dispatchers.Default, // CPU-bound: every sweep point is a lane run
            fitter = get(),
            saboteur = get(),
            telemetry = get(),
        )
    }

    // A Bout: the person's own Bench on the case plus the prober's precomputed session.
    viewModel { (caseId: String, proberId: String) ->
        BoutViewModel(
            caseId = caseId,
            proberId = proberId,
            runBout = get(),
            cases = get(),
            engine = get(),
            sessions = get(),
            witnesses = get(),
            concludeSession = get(),
            settings = get(),
            engineDispatcher = Dispatchers.Default, // CPU-bound; RunController narrows it to one thread for the Gauge
            leaveScope = get<ApplicationScope>(), // a Bout left mid-race is still forfeited and rated
            telemetry = get(),
        )
    }

    // The revision ladder of a Lineage case.
    viewModel { (caseId: String) ->
        LineageViewModel(
            caseId = caseId,
            cases = get(),
            engine = get(),
            witnesses = get(),
            benchSession = get(),
            engineDispatcher = Dispatchers.Default, // re-runs stored witnesses under each pair
        )
    }

    // Settings: provider, keys (masked), the Ollama test (Koko's Ktor client), Bench preferences, Delete all data.
    viewModel { SettingsViewModel(settings = get(), clearUserData = get(), httpClient = get()) }

    // One agent run: a stored run (runId) or a fresh launch on a case (empty runId, caseId): the Detective on witnessId
    // when agentKind is "detective", else the Adversary.
    viewModel { (runId: String, caseId: String, witnessId: String, agentKind: String) ->
        AgentRunViewModel(
            runId = runId,
            caseId = caseId.ifEmpty { null },
            witnessId = witnessId.ifEmpty { null },
            agentKind = agentKind.ifEmpty { null },
            runAgent = get(),
            runs = get(),
            cases = get(),
            witnesses = get(),
            settings = get(),
            benchSession = get(),
        )
    }

    // The Foundry: a statement and contract in, AI-written variants out, saved as a FOUNDRY Arbitrate case.
    viewModel {
        FoundryViewModel(
            runAgent = get(),
            cases = get(),
            settings = get(),
            engine = get(),
            benchSession = get(),
        )
    }

    // Telemetry: the raw log, opt-in, export and Delete all; and the one-time consent sheet over the nav host.
    viewModel {
        TelemetryViewModel(
            telemetry = get(),
            repository = get(),
            exporter = get(),
            settings = get(),
            appUtil = get(),
        )
    }
    viewModel { TelemetryConsentViewModel(settings = get(), cases = get(), telemetry = get()) }

    // Import & Thesis Export (desktop): case datasets, multi-device telemetry, the six thesis CSVs.
    viewModel { ImportDataViewModel(caseImporter = get(), telemetryImporter = get(), summary = get(), telemetry = get()) }

    // Add new view models below — generate_screen.sh inserts here.
}

// All Koin modules loaded at startup. platformModule is the expect/actual per-target module.
internal val appModules: List<Module>
    get() = platformModule + domainModule + engineModule + aiModule + dataModule + useCaseModule + presentationModule
