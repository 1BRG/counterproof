@file:OptIn(ExperimentalUuidApi::class)

package dev.counterproof.app.presentation.screens.tunnel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.TunnelRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.data.telemetry.putProbe
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.ProbeAttempt
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.TunnelRun
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.engine.bots.ProberStep
import dev.counterproof.app.engine.bots.SaboteurProber
import dev.counterproof.app.engine.bots.SaboteurSession
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.distill.KotlinTestEmitter
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.brush.BrushRegistry
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.engine.tunnel.BudgetChecker
import dev.counterproof.app.engine.tunnel.BudgetVerdict
import dev.counterproof.app.engine.tunnel.ComplexityGuard
import dev.counterproof.app.engine.tunnel.CurveFitter
import dev.counterproof.app.engine.tunnel.FitResult
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import dev.counterproof.app.engine.tunnel.SizeSweep
import dev.counterproof.app.engine.tunnel.SweepPoint
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.presentation.components.tunnel.TunnelBudgetUi
import dev.counterproof.app.presentation.components.tunnel.TunnelMarker
import dev.counterproof.app.presentation.components.tunnel.TunnelPlotMath
import dev.counterproof.app.presentation.components.tunnel.TunnelSeriesUi
import dev.counterproof.app.presentation.components.tunnel.tunnelPoints
import dev.counterproof.app.presentation.screens.bench.BenchViewModel
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * The Wind Tunnel of one case (blueprint Sections 4.5 and 7.1).
 *
 * - **Opening.** Loads and compiles the case on [engineDispatcher], reads the session seed and reduced motion, restores
 *   the newest stored [TunnelRun] of every `(lane, family)` (its fit and budget verdict recomputed from the stored
 *   points, so curve constants, truncation and the witness recipe come back without a schema change) and watches the
 *   case's `COST` witnesses and closed flag.
 * - **Families.** The manifest's `sweepFamilies`, else every brush of the size parameter's type except the fixed-size
 *   ones ([ComplexityGuard.FIXED_SIZE_FAMILIES]). Up to two featured families plus `random` start selected.
 * - **Sweeps.** [TunnelUiEvent.RunSweep] / [TunnelUiEvent.RunFamily] stream `BenchEngine.sweep` point by point on
 *   [engineDispatcher], refit with [fitter] and re-judge with [BudgetChecker] after every point, and store each finished
 *   sweep (id `tunnel:<case>:<lane>:<family>:<seed>`, so a re-run replaces it). [TunnelUiEvent.StopSweep] and
 *   [cancelSweep] cancel between runs; the partial series stays on screen unsaved. One sweep at a time: a run asked for
 *   while a stopped sweep still unwinds its last lane run is ignored. Storing a finished sweep and its breach is not
 *   cancellable.
 * - **Stress breaches.** A finished sweep of a Stress case whose verdict has a witness recipe expands it, stores the
 *   `COST` witness (recipe, probe = minimal probe = the expansion, minimal; once per recipe) and, the first time in this
 *   Tunnel, opens a `HUMAN` / `"me"` session, records the breaching probe as one valid split attempt (`viaBrush` =
 *   family) and concludes it as `WITNESS` through [ConcludeSessionUseCase], which closes the case and rates it. Once the
 *   case is closed with a `COST` witness, later breaches (any family, lane or seed, here or in a reopened Tunnel) are
 *   stored without a session, so re-sweeping never re-rates; witnesses found after this Tunnel's session concluded
 *   belong to no session.
 * - **Seal recipe** seals the verdict's witness through [SealWitnessUseCase] and emits [TunnelEffect.OpenCapsule].
 * - **Saboteur.** [TunnelUiEvent.RunSaboteur] (Stress cases) opens a [SaboteurProber] session with the session seed and
 *   steps it on [engineDispatcher], one `next()` per dispatch, streaming its phase, probes, leading family and peak fuel
 *   into [TunnelUiState.saboteur]. It is a sweep for every other purpose: one at a time with sweeps, stopped by
 *   [TunnelUiEvent.StopSweep] / [cancelSweep] between steps. A breach found by a family at a size (race or report)
 *   becomes that family's series (the Saboteur's points merged into a stored sweep of the same seed) and is stored like a
 *   finished sweep, recipe and all; a breach found by the climb is an evolved probe with no recipe, stored as a `COST`
 *   witness of that probe. Both follow the breach rules above (one rated session, never a re-rate) and are stored
 *   non-cancellably.
 * - **Telemetry.** Every stored sweep logs `tunnel.fit`; the breach that opens this Tunnel's session logs
 *   `witness.found`; a Saboteur run that ends (breach or budget spent) logs `prober.session`.
 */
class TunnelViewModel(
    private val caseId: String,
    private val cases: CaseRepository,
    private val engine: BenchEngine,
    private val tunnels: TunnelRepository,
    private val sessions: SessionRepository,
    private val witnesses: WitnessRepository,
    private val concludeSession: ConcludeSessionUseCase,
    private val sealWitness: SealWitnessUseCase,
    private val settings: SettingsRepository,
    private val engineDispatcher: CoroutineDispatcher,
    private val fitter: CurveFitter = CurveFitter(),
    private val clock: () -> Long = ::nowEpochMillis,
    private val newId: () -> String = { Uuid.random().toString() },
    private val platform: String = BenchViewModel.platformName(),
    private val saboteur: SaboteurProber = SaboteurProber(),
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) : ViewModel() {
    /** When this Tunnel opened: `witness.found` reports the time to its first breach from it. */
    private val openedAt = clock()
    private val _uiState = MutableStateFlow(TunnelUiState(caseId = caseId))
    val uiState: StateFlow<TunnelUiState> = _uiState.asStateFlow()

    private val _effects = Channel<TunnelEffect>(Channel.BUFFERED)
    val effects: Flow<TunnelEffect> = _effects.receiveAsFlow()

    /** One `(lane, family)` sweep as measured: its points, fit and budget verdict. */
    private class SeriesData(
        val lane: Int,
        val family: String,
        val seed: Long,
        val points: List<SweepPoint>,
        val fit: FitResult?,
        val verdict: BudgetVerdict?,
        val running: Boolean,
    )

    // Main thread only.
    private var case: CompiledCase? = null
    private var seed: Long = BenchEngine.SWEEP_SEED
    private var budget: TunnelBudgetUi? = null
    private var lanes: List<Int> = emptyList()
    private var familyIds: List<String> = emptyList()
    private var familyLabels: Map<String, String> = emptyMap()
    private var selected: Set<String> = emptySet()
    private val series = LinkedHashMap<String, SeriesData>()
    private var hidden: Set<String> = emptySet()

    /** The guide series the user picked; until then the failing series (else the first) carries the guides. */
    private var pickedKey: String? = null
    private var costWitnesses: List<Witness> = emptyList()

    /** A budget breach on a probe with no recipe (the Saboteur's climb): it states the verdict when no series fails. */
    private var climbBreach: Breach? = null
    private var runningFamily: String? = null
    private var sweepJob: Job? = null

    /** The player's session opened by this Tunnel for its first breach; concluded once. */
    private var sessionId: String? = null
    private var concluded = false
    private var attemptOrdinal = 0

    init {
        viewModelScope.launch {
            settings.settings.filterNotNull().collect { s -> _uiState.update { it.copy(reduceMotion = s.reduceMotion) } }
        }
        viewModelScope.launch { load() }
    }

    fun onUiEvent(event: TunnelUiEvent) {
        when (event) {
            is TunnelUiEvent.FamilyToggled -> {
                if (event.family !in familyIds) return
                selected = if (event.family in selected) selected - event.family else selected + event.family
                publish()
            }

            is TunnelUiEvent.RunFamily -> if (event.family in familyIds) runSweep(listOf(event.family))

            TunnelUiEvent.RunSweep -> runSweep(familyIds.filter { it in selected })

            TunnelUiEvent.StopSweep -> cancelSweep()

            is TunnelUiEvent.SeriesVisibilityToggled -> {
                if (event.key !in series) return
                hidden = if (event.key in hidden) hidden - event.key else hidden + event.key
                publish()
            }

            is TunnelUiEvent.SeriesSelected -> if (event.key in series) {
                pickedKey = event.key
                _uiState.update { it.copy(selectedSeriesKey = event.key) }
            }

            is TunnelUiEvent.PointHovered -> _uiState.update { it.copy(hovered = event.point) }

            TunnelUiEvent.SealRecipe -> seal()

            TunnelUiEvent.MessageShown -> _uiState.update { it.copy(message = null) }

            TunnelUiEvent.RunSaboteur -> runSaboteur()

            // Back is the host's.
            TunnelUiEvent.Back -> Unit
        }
    }

    /**
     * Cancels the sweep or Saboteur run in flight (the Bench Inspector calls it when the Tunnel panel leaves the screen). The job is kept:
     * a lane run on the engine cannot be interrupted, so the sweep completes only after it, and no other sweep starts
     * before that (the Tunnel shows running until then).
     */
    fun cancelSweep() {
        sweepJob?.cancel()
    }

    // ── Opening ───────────────────────────────────────────────────────────────

    private suspend fun load() {
        val spec = cases.loadSpec(caseId).getOrNull()
        if (spec == null) {
            _uiState.update { it.copy(loading = false, error = "Case $caseId is not installed.") }
            return
        }
        val compiled = when (val r = withContext(engineDispatcher) { engine.compile(spec) }) {
            is CompileOutcome.Success -> r.case

            is CompileOutcome.Failure -> {
                _uiState.update { it.copy(loading = false, error = "Case $caseId does not compile.") }
                return
            }
        }
        val sizeParam = SizeSweep.sizeParamName(compiled)
        val sizes = SizeSweep.defaultSizes(compiled)
        val header = { s: TunnelUiState ->
            s.copy(caseTitle = compiled.manifest.title, statement = compiled.manifest.statement, claim = compiled.manifest.claim, sizeParam = sizeParam, sizes = sizes)
        }
        if (sizeParam == null || sizes.isEmpty()) {
            _uiState.update { header(it).copy(loading = false, error = "${compiled.manifest.title} has no size parameter to sweep.") }
            return
        }
        case = compiled
        seed = settings.current().sessionSeed
        budget = (compiled.claim as? Claim.Stress)?.budget?.let(::TunnelBudgetUi)
        lanes = (compiled.claim as? Claim.Stress)?.stressed ?: compiled.lanes.indices.toList()
        val type = compiled.param(sizeParam)?.type
        val brushes = type?.let { BrushRegistry.forType(it) }.orEmpty()
        familyIds = compiled.manifest.sweepFamilies.ifEmpty { brushes.map { it.id }.filter { it !in ComplexityGuard.FIXED_SIZE_FAMILIES } }
        familyLabels = familyIds.associateWith { id -> brushes.firstOrNull { it.id == id }?.label ?: id }
        selected = defaultSelection(familyIds, compiled.manifest.featuredBrushes)

        // Stored sweeps: the newest per (lane, family), refitted and re-judged from their points.
        val defaults = SizeSweep.defaults(compiled)
        for (run in tunnels.observeByCase(caseId).first()) {
            val key = TunnelSeriesUi.keyOf(run.laneOrdinal, run.family)
            if (key in series || run.points.isEmpty()) continue
            val fit = fitter.fit(run.points)
            val verdict = budget?.let { BudgetChecker.check(it.budget, run.points, run.family, run.seed, defaults, fit) }
            series[key] = SeriesData(run.laneOrdinal, run.family, run.seed, run.points, fit, verdict, running = false)
        }
        _uiState.update { header(it).copy(loading = false, error = null, budget = budget) }
        publish()

        viewModelScope.launch {
            witnesses.observeByCase(caseId).collect { all ->
                costWitnesses = all.filter { it.splitKind == SplitKind.COST }.sortedByDescending { it.createdAt }
                publish()
            }
        }
        viewModelScope.launch {
            cases.observeCase(caseId).collect { c -> _uiState.update { it.copy(closed = c?.isClosed == true) } }
        }
    }

    // ── Sweeps ────────────────────────────────────────────────────────────────

    private fun runSweep(families: List<String>) {
        val c = case ?: return
        // A stopped sweep that has not completed (still unwinding its last lane run) holds the Tunnel: two sweeps never
        // overlap, and its cleanup below never lands on a newer sweep.
        if (families.isEmpty() || sweepJob?.isCompleted == false || _uiState.value.loading) return
        _uiState.update { it.copy(running = true, message = null) }
        // Undispatched: the body (and so its cleanup) runs even when the job is cancelled before its first dispatch.
        sweepJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                for (family in families) {
                    for (lane in lanes) {
                        currentCoroutineContext().ensureActive()
                        sweepOne(c, lane, family)
                    }
                }
            } finally {
                runningFamily = null
                for ((key, data) in series.entries.toList()) {
                    if (data.running) series[key] = SeriesData(data.lane, data.family, data.seed, data.points, data.fit, data.verdict, running = false)
                }
                // Series first, so no state shows the Tunnel idle beside a series still marked running.
                publish()
                _uiState.update { it.copy(running = false) }
            }
        }
    }

    private suspend fun sweepOne(c: CompiledCase, lane: Int, family: String) {
        val key = TunnelSeriesUi.keyOf(lane, family)
        val sweepSeed = seed
        val defaults = SizeSweep.defaults(c)
        runningFamily = family
        series[key] = SeriesData(lane, family, sweepSeed, emptyList(), null, null, running = true)
        hidden = hidden - key
        publish()
        val points = ArrayList<SweepPoint>()
        // Rendezvous: the engine measures at most one size ahead, and a cancelled collector drops what it measured.
        engine.sweep(c, lane, family, _uiState.value.sizes, sweepSeed).buffer(Channel.RENDEZVOUS).flowOn(engineDispatcher).collect { p ->
            currentCoroutineContext().ensureActive()
            points += p
            val snapshot = points.toList()
            val fit = fitter.fit(snapshot)
            val verdict = budget?.let { BudgetChecker.check(it.budget, snapshot, family, sweepSeed, defaults, fit) }
            series[key] = SeriesData(lane, family, sweepSeed, snapshot, fit, verdict, running = true)
            publish()
        }
        val done = series[key] ?: return
        series[key] = SeriesData(lane, family, sweepSeed, done.points, done.fit, done.verdict, running = false)
        publish()
        if (done.points.isEmpty()) return
        // The sweep finished: storing it and its breach is one step a Stop or a dispose must not cut in half (an
        // opened player session would otherwise never be concluded).
        withContext(NonCancellable) { persist(c, lane, family, sweepSeed, done) }
    }

    private suspend fun persist(c: CompiledCase, lane: Int, family: String, sweepSeed: Long, done: SeriesData) {
        val fit = done.fit
        tunnels.save(
            TunnelRun(
                id = "tunnel:$caseId:$lane:$family:$sweepSeed",
                caseId = caseId,
                laneOrdinal = lane,
                family = family,
                seed = sweepSeed,
                points = done.points,
                fittedClass = fit?.best,
                runnerUpClass = fit?.runnerUp,
                confident = fit?.confident ?: false,
                exponent = fit?.exponent,
                r2 = fit?.r2,
                overBudgetAtN = done.verdict?.overBudgetAtN,
                createdAt = clock(),
            ),
        ).onFailure { e -> _uiState.update { it.copy(message = "Could not store the $family sweep: ${e.message}") } }
        telemetry.log(TelemetryEvents.TUNNEL_FIT, sessionId = sessionId, caseId = caseId) {
            put("lane", lane)
            put("family", family)
            put("points", done.points.size)
            put("best", fit?.best?.name)
            put("runnerUp", fit?.runnerUp?.name)
            put("confident", fit?.confident ?: false)
            put("exponent", fit?.exponent)
            put("r2", fit?.r2)
            put("overBudgetAtN", done.verdict?.overBudgetAtN)
        }
        val verdict = done.verdict
        val recipe = verdict?.witnessRecipe
        val violation = verdict?.violation
        if (c.claim is Claim.Stress && verdict != null && recipe != null && violation != null) {
            val probe = withContext(engineDispatcher) { engine.expand(c, recipe) } ?: return
            recordBreach(Breach(lane, family, probe, recipe, violation.n, violation.fuel, verdict.budget.at(violation.n), violation.trap))
        }
    }

    /** One budget breach to store: the breaching [probe] of [lane] at size [n], from [family] (null: an evolved probe). */
    private class Breach(
        val lane: Int,
        val family: String?,
        val probe: Probe,
        val recipe: ProbeRecipe?,
        val n: Int,
        val fuel: Long,
        val budget: Long,
        val trap: TrapKind?,
    ) {
        /** How the breach is named in messages: its family, or the Saboteur's climb. */
        val source: String get() = family ?: SABOTEUR_CLIMB
    }

    /**
     * Stores the breach as a `COST` witness and, the first time, concludes a player session with it. A case that is
     * already closed and holds a Stress witness is solved: a later breach (another family or seed, or a reopened Tunnel)
     * is stored without a session, so it never rates again. Witnesses found after this Tunnel's session was concluded
     * belong to no session (that session's Debrief shows the breach it committed).
     */
    private suspend fun recordBreach(breach: Breach) {
        val probe = breach.probe
        val known = witnesses.observeByCase(caseId).first().filter { it.splitKind == SplitKind.COST }
        // A recipe witness is known by its recipe; an evolved one by its probe.
        val stored = known.firstOrNull { if (breach.recipe != null) it.recipe == breach.recipe else it.recipe == null && it.minimalProbe == probe }
        val closed = cases.getCase(caseId).getOrNull()?.isClosed == true
        if (sessionId == null && closed && known.isNotEmpty()) {
            if (stored == null && saveWitness(breach, owner = null)) {
                _uiState.update { it.copy(message = "${breach.source} breaks the budget at n = ${breach.n}: witness stored") }
            }
            return
        }

        var sid = sessionId
        if (sid == null && !concluded) {
            sid = sessions.start(caseId, ActorKind.HUMAN, BenchSession.ACTOR_ME, seed, platform).getOrElse { e ->
                _uiState.update { it.copy(message = "Could not open a session: ${e.message}") }
                return
            }.id
            sessionId = sid
        }
        if (sid != null && !concluded) {
            attemptOrdinal += 1
            sessions.recordAttempt(
                ProbeAttempt(
                    id = SessionRepository.attemptId(sid, attemptOrdinal),
                    sessionId = sid,
                    ordinal = attemptOrdinal,
                    probe = probe,
                    valid = true,
                    split = true,
                    proximity = 1f,
                    gateIndex = 0,
                    gateCount = 0,
                    pathSignature = 0L,
                    elements = ProbeSize.of(probe).elements,
                    viaBrush = breach.family,
                    thinkMillis = 0L,
                    createdAt = clock(),
                ),
            ).onFailure { e -> _uiState.update { it.copy(message = "Could not record the breach: ${e.message}") } }
        }
        if (stored == null && !saveWitness(breach, owner = sid.takeIf { !concluded })) return
        if (sid != null && !concluded) {
            concluded = true
            telemetry.log(TelemetryEvents.WITNESS_FOUND, sessionId = sid, caseId = caseId) {
                putProbe("probe", probe)
                put("splitKind", SplitKind.COST.name)
                put("probesTotal", attemptOrdinal)
                put("probesValid", attemptOrdinal)
                put("elapsedMs", (clock() - openedAt).coerceAtLeast(0))
            }
            concludeSession(sid, SessionOutcome.WITNESS, clock()).fold(
                onSuccess = { r ->
                    val note = if (r.rated) "case closed" else "witness stored"
                    _uiState.update { it.copy(message = "${breach.source} breaks the budget at n = ${breach.n}: $note") }
                },
                onFailure = { e ->
                    concluded = false
                    _uiState.update { it.copy(message = "Could not conclude the session: ${e.message}") }
                },
            )
        }
    }

    /** Stores the `COST` witness of a breach under [owner] (a session, or none); false (with a message) on failure. */
    private suspend fun saveWitness(breach: Breach, owner: String?): Boolean {
        val n = breach.n
        val lane = breach.lane
        val on = breach.family ?: "a probe the Saboteur climbed to"
        val detail = TunnelPlotMath.trapLabel(breach.trap)?.let { "lane $lane hit the $it on $on at n = $n" }
            ?: "lane $lane spent ${KotlinTestEmitter.formatCount(breach.fuel)} fuel on $on at n = $n (budget ${KotlinTestEmitter.formatCount(breach.budget)})"
        return witnesses.save(
            Witness(
                id = newId(),
                caseId = caseId,
                sessionId = owner,
                probe = breach.probe,
                minimalProbe = breach.probe,
                recipe = breach.recipe,
                isMinimal = true,
                splitKind = SplitKind.COST,
                partitionSignature = lane.toString(),
                splitText = detail,
                reductionEvaluations = 0,
                createdAt = clock(),
            ),
        ).fold(
            onSuccess = { true },
            onFailure = { e ->
                _uiState.update { it.copy(message = "Could not store the witness: ${e.message}") }
                false
            },
        )
    }

    // ── Saboteur ──────────────────────────────────────────────────────────────

    private fun runSaboteur() {
        val c = case ?: return
        val b = budget ?: return
        val now = _uiState.value
        // Shares the sweep's single-job guard: never beside a sweep, nor before a stopped one has unwound.
        if (!now.canRunSaboteur || sweepJob?.isCompleted == false) return
        val runSeed = seed
        _uiState.update { it.copy(running = true, message = null, saboteur = TunnelSaboteurUi(running = true, maxProbes = saboteur.maxProbes)) }
        sweepJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var finished = false
            try {
                val session = withContext(engineDispatcher) { saboteur.open(c, engine, runSeed) }
                val steps = ArrayList<ProberStep>()
                var breach: ProberStep? = null
                while (true) {
                    currentCoroutineContext().ensureActive()
                    // One step per dispatch: Stop lands between steps (a step itself is an uninterruptible lane run).
                    val step = withContext(engineDispatcher) { session.next() } ?: break
                    steps += step
                    publishSaboteur(session)
                    if (step.outcome.split != null) {
                        breach = step.takeIf { it.outcome.split is Split.Cost }
                        break
                    }
                }
                val found = breach
                telemetry.log(TelemetryEvents.PROBER_SESSION, sessionId = sessionId, caseId = caseId) {
                    put("prober", saboteur.id)
                    put("seed", runSeed)
                    put("probes", session.probesUsed)
                    put("found", found != null)
                    put("witnessElements", found?.let { ProbeSize.of(it.probe).elements })
                }
                if (found != null) {
                    // A found breach is stored whole even if Stop or a dispose arrives now.
                    withContext(NonCancellable) { recordSaboteurBreach(c, b, runSeed, found, steps) }
                } else {
                    _uiState.update { it.copy(message = "The Saboteur found no breach in ${session.probesUsed} probes") }
                }
                finished = true
            } finally {
                // Series first (see runSweep), then the run's end.
                publish()
                _uiState.update { s -> s.copy(running = false, saboteur = s.saboteur?.copy(running = false, finished = finished)) }
            }
        }
    }

    private fun publishSaboteur(session: SaboteurSession) {
        val leader = session.leader?.let { familyLabels[it] ?: it }
        _uiState.update { s ->
            val prior = s.saboteur ?: TunnelSaboteurUi(maxProbes = saboteur.maxProbes)
            s.copy(saboteur = prior.copy(running = true, phase = session.phase, probesUsed = session.probesUsed, leader = leader, peakFuel = session.peakFuel))
        }
    }

    /**
     * Stores the Saboteur's breach. With a recipe (a family at a size), the Saboteur's points of that family become its
     * series (merged into a finished sweep of the same seed), judged and stored exactly like a finished sweep. Without
     * one (the climb), the evolved probe is stored as a `COST` witness with no recipe and states the verdict.
     */
    private suspend fun recordSaboteurBreach(c: CompiledCase, b: TunnelBudgetUi, runSeed: Long, step: ProberStep, steps: List<ProberStep>) {
        val split = step.outcome.split as? Split.Cost ?: return
        val lane = split.lane
        val run = step.outcome.lane(lane) ?: return
        val recipe = step.recipe
        val n = (c.claim as? Claim.Stress)?.let { claim -> step.probe.values.getOrNull(claim.sizeParam)?.let { ProbeSize.elementsOf(it) } } ?: 0
        _uiState.update { s ->
            s.copy(saboteur = s.saboteur?.copy(breachAtN = recipe?.size ?: n, breachFuel = run.fuel, breachBudget = split.budget, climbed = recipe == null))
        }
        if (recipe == null) {
            val breach = Breach(lane, null, step.probe, null, n, run.fuel, split.budget, run.trap?.kind)
            climbBreach = breach
            publish()
            recordBreach(breach)
            return
        }
        val family = recipe.family
        val key = TunnelSeriesUi.keyOf(lane, family)
        val measured = steps.mapNotNull { s ->
            val r = s.recipe ?: return@mapNotNull null
            val laneRun = s.outcome.lane(lane)
            if (r.family != family || !s.outcome.valid || laneRun == null) return@mapNotNull null
            SweepPoint(r.size, laneRun.fuel, laneRun.steps, laneRun.trap?.kind, if (family == SizeSweep.RANDOM_FAMILY) r.seed else null)
        }
        // A finished sweep of the same family and seed keeps its points (measured the same way); the Saboteur adds sizes.
        val prior = series[key]?.takeIf { it.seed == runSeed && !it.running }?.points.orEmpty()
        val points = (prior + measured).distinctBy { it.n }.sortedBy { it.n }
        val fit = fitter.fit(points)
        val verdict = BudgetChecker.check(b.budget, points, family, runSeed, SizeSweep.defaults(c), fit)
        val data = SeriesData(lane, family, runSeed, points, fit, verdict, running = false)
        series[key] = data
        hidden = hidden - key
        publish()
        persist(c, lane, family, runSeed, data)
    }

    // ── Seal ──────────────────────────────────────────────────────────────────

    private fun seal() {
        val now = _uiState.value
        val witnessId = now.verdict?.witnessId ?: return
        if (now.sealing || now.running) return
        _uiState.update { it.copy(sealing = true, message = null) }
        viewModelScope.launch {
            sealWitness(witnessId).fold(
                onSuccess = { sealed ->
                    _uiState.update { it.copy(sealing = false) }
                    _effects.trySend(TunnelEffect.OpenCapsule(sealed.capsule.id))
                },
                onFailure = { e -> _uiState.update { it.copy(sealing = false, message = "Could not seal the recipe: ${e.message}") } },
            )
        }
    }

    // ── State ─────────────────────────────────────────────────────────────────

    private fun publish() {
        val c = case ?: return
        val familyIndex = familyIds.withIndex().associate { it.value to it.index }
        val singleLane = c.lanes.size <= 1
        val ordered = series.values.sortedWith(compareBy<SeriesData> { familyIndex[it.family] ?: Int.MAX_VALUE }.thenBy { it.lane })
        // Hues (single-lane cases) and markers by the order families were first plotted: stable, distinct up to six.
        val slot = series.values.map { it.family }.distinct().withIndex().associate { it.value to it.index }
        val ui = ordered.map { d ->
            val key = TunnelSeriesUi.keyOf(d.lane, d.family)
            val index = slot[d.family] ?: 0
            TunnelSeriesUi(
                key = key,
                lane = d.lane,
                laneLabel = c.lanes.getOrNull(d.lane)?.label ?: "Lane ${d.lane}",
                family = d.family,
                familyLabel = familyLabels[d.family] ?: d.family,
                points = tunnelPoints(d.points, budget),
                fit = d.fit,
                visible = key !in hidden,
                running = d.running,
                hue = if (singleLane) index else d.lane,
                marker = TunnelMarker.forIndex(index),
            )
        }
        val failing = ordered.filter { it.verdict?.failed == true }
            .minWithOrNull(compareBy<SeriesData> { it.verdict?.overBudgetAtN ?: Int.MAX_VALUE }.thenBy { familyIndex[it.family] ?: Int.MAX_VALUE }.thenBy { it.lane })
        val families = familyIds.map { id ->
            TunnelFamilyUi(
                id = id,
                label = familyLabels[id] ?: id,
                selected = id in selected,
                swept = ordered.any { it.family == id && !it.running && it.points.isNotEmpty() },
                overBudget = ordered.any { it.family == id && it.verdict?.failed == true },
                running = runningFamily == id && ordered.any { it.family == id && it.running },
            )
        }
        _uiState.update { s ->
            val keys = ui.map { it.key }
            val selectedKey = pickedKey?.takeIf { it in keys }
                ?: failing?.let { TunnelSeriesUi.keyOf(it.lane, it.family) }
                ?: s.selectedSeriesKey?.takeIf { it in keys }
                ?: keys.firstOrNull()
            val focus = failing ?: ordered.firstOrNull { TunnelSeriesUi.keyOf(it.lane, it.family) == selectedKey }
            s.copy(
                families = families,
                series = ui,
                selectedSeriesKey = selectedKey,
                verdict = verdict(ordered, failing, focus),
                hovered = s.hovered?.takeIf { h -> h.seriesKey in keys },
            )
        }
    }

    private fun verdict(all: List<SeriesData>, failing: SeriesData?, focus: SeriesData?): TunnelVerdictUi? {
        val b = budget ?: return null
        val climb = climbBreach
        if (failing == null && climb != null) {
            // The Saboteur's climb broke the budget on an evolved probe: no recipe, but a witness to seal.
            return TunnelVerdictUi(
                withinBudget = false,
                overBudgetAtN = climb.n,
                failingFamily = SABOTEUR_CLIMB,
                failingLane = climb.lane,
                fittedLabel = focus?.fit?.label,
                witnessId = costWitnesses.firstOrNull { it.recipe == null && it.minimalProbe == climb.probe }?.id,
                hasRecipe = false,
                fuelAtBreak = climb.fuel,
                budgetAtBreak = climb.budget,
                trapLabel = TunnelPlotMath.trapLabel(climb.trap),
            )
        }
        val storedWithRecipe = costWitnesses.firstOrNull { it.recipe != null }
        if (all.none { it.points.isNotEmpty() }) {
            // Nothing swept here yet: a stored Stress witness still states the verdict.
            val r = storedWithRecipe?.recipe ?: return null
            return TunnelVerdictUi(withinBudget = false, overBudgetAtN = r.size, failingFamily = r.family, witnessId = storedWithRecipe.id, hasRecipe = true, budgetAtBreak = b.at(r.size))
        }
        val v = failing?.verdict
        val violation = v?.violation
        val recipe = v?.witnessRecipe
        val witnessId = recipe?.let { r -> costWitnesses.firstOrNull { it.recipe == r }?.id } ?: storedWithRecipe?.id
        return TunnelVerdictUi(
            withinBudget = failing == null,
            overBudgetAtN = violation?.n,
            failingFamily = failing?.family?.let { familyLabels[it] ?: it },
            failingLane = failing?.lane,
            classExceeded = focus?.verdict?.classExceeded == true,
            fittedLabel = focus?.fit?.label,
            witnessId = witnessId,
            hasRecipe = recipe != null || witnessId != null,
            fuelAtBreak = violation?.fuel,
            budgetAtBreak = violation?.let { b.at(it.n) },
            trapLabel = TunnelPlotMath.trapLabel(violation?.trap),
        )
    }

    companion object {
        /** How a breach found by the Saboteur's climb is named in the verdict and messages. */
        const val SABOTEUR_CLIMB = "Saboteur climb"

        /** Up to two featured families (in featured order) plus `random`; else the first families, at most three. */
        fun defaultSelection(families: List<String>, featured: List<String>): Set<String> {
            val picks = LinkedHashSet<String>()
            featured.filter { it in families && it != SizeSweep.RANDOM_FAMILY }.take(2).forEach { picks += it }
            if (SizeSweep.RANDOM_FAMILY in families) picks += SizeSweep.RANDOM_FAMILY
            for (f in families) {
                if (picks.size >= 2) break
                picks += f
            }
            return picks
        }
    }
}
