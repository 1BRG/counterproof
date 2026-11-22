package dev.counterproof.app.presentation.screens.rulings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.RulingRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.Ruling
import dev.counterproof.app.domain.model.RulingDecision
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.domain.usecase.ArbitrateUseCase
import dev.counterproof.app.domain.usecase.ArbitrationSession
import dev.counterproof.app.domain.usecase.DistillInputs
import dev.counterproof.app.domain.usecase.DistillSuiteUseCase
import dev.counterproof.app.engine.fuzz.EquivalenceClass
import dev.counterproof.app.engine.fuzz.FuzzConfig
import dev.counterproof.app.engine.fuzz.FuzzEvent
import dev.counterproof.app.engine.fuzz.guards.GuardViolation
import dev.counterproof.app.presentation.components.rulings.ArbitrationSummaryUi
import dev.counterproof.app.presentation.components.rulings.GuardAlertUi
import dev.counterproof.app.presentation.components.rulings.RulingText
import dev.counterproof.app.presentation.screens.bench.state.RunController
import dev.counterproof.app.presentation.screens.distill.DistillUiState
import dev.counterproof.app.util.AppUtil
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.extensions.nowEpochMillis
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.put
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The Rulings of one Arbitrate case (blueprint Sections 4.3 and 7.1). This ViewModel is the single owner of the live
 * [ArbitrationSession]: the Bench never fuzzes, it only asks through [BenchSessionHolder.requestFuzzToggle] and
 * watches the lanes in Room.
 *
 * - **Fuzzing.** [RulingsUiEvent.ToggleFuzz] collects `session.events` (pausing cancels the collection; the next one
 *   resumes at the same epoch). Executions per second are measured on [timeSource] over the current run.
 * - **Two event sources.** Class events arrive on the event flow while fuzzing and in `RulingOutcome.events` after a
 *   ruling (a status change and a strike are not repeated on the flow). Both go through one reducer that keys live
 *   classes by `EquivalenceClass.id` (stable, while a strike may change the key).
 * - **Hidden truth.** Lane truth and `Ruling.matchedTruth` are shown only when `ArbitrationSession.isTruthRevealed`
 *   (the case closed by a concluded arbitration, never during a re-run after a reset): stored rulings are always
 *   masked through `Ruling.revealedIf`.
 * - **One decision at a time.** Deciding, resetting and distilling exclude each other; a decision that arrives while
 *   another is in flight counts as a rejection, so its card comes back instead of staying sent off.
 * - **Distill** pauses the fuzzer and hands the live classes, queue, guard witnesses and seed to [DistillSuiteUseCase];
 *   the suite shows inline with Copy and Save `.kt`.
 */
class RulingsViewModel(
    private val caseId: String,
    private val arbitrate: ArbitrateUseCase,
    private val rulings: RulingRepository,
    private val distillSuite: DistillSuiteUseCase,
    private val settings: SettingsRepository,
    private val appUtil: AppUtil,
    private val benchSession: BenchSessionHolder? = null,
    private val witnesses: WitnessRepository? = null,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val clock: () -> Long = ::nowEpochMillis,
    private val configure: (FuzzConfig) -> FuzzConfig = { it },
    private val isDesktop: Boolean = getPlatform() == Platform.Desktop,
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) : ViewModel() {
    private val _uiState = MutableStateFlow(RulingsUiState(caseId = caseId))
    val uiState: StateFlow<RulingsUiState> = _uiState.asStateFlow()

    // Main thread only.
    private var session: ArbitrationSession? = null

    /** The live arbitration (tests compare its classes with the state's). */
    internal val currentSession: ArbitrationSession? get() = session
    private var live: Map<Int, EquivalenceClass> = emptyMap()

    /** The case's rulings as stored (with `matchedTruth`); always masked before they reach the state. */
    private var stored: List<Ruling> = emptyList()

    /** Which ruling decided which live class (by class id). */
    private val rulingOfClass = HashMap<Int, String>()
    private var frontOverride: Int? = null
    private var frontId: Int? = null
    private var frontShownAt = 0L
    private var fuzzJob: Job? = null
    private var runMark: TimeMark? = null
    private var runStartExecutions = 0L
    private var toggleWhenOpen = false

    /** Fuzzing wall time of earlier runs of this session (pauses excluded), and its latest progress: `fuzz.finished`. */
    private var fuzzWallMs = 0L
    private var lastProgress: FuzzEvent.Progress? = null

    init {
        viewModelScope.launch {
            settings.settings.filterNotNull().collect { s -> _uiState.update { it.copy(reduceMotion = s.reduceMotion) } }
        }
        viewModelScope.launch {
            open()
            benchSession?.fuzzToggle?.filterNotNull()?.collect { t ->
                if (t.caseId == caseId) {
                    benchSession.consumeFuzzToggle(t)
                    toggleFuzz()
                }
            }
        }
    }

    fun onUiEvent(event: RulingsUiEvent) {
        when (event) {
            RulingsUiEvent.ToggleFuzz -> toggleFuzz()

            is RulingsUiEvent.Decide -> decide(event.classId, event.decision)

            is RulingsUiEvent.OpenClass -> {
                frontOverride = event.classId
                _uiState.update { it.copy(view = RulingsView.Deck) }
                publish()
            }

            is RulingsUiEvent.ViewSelected -> _uiState.update { it.copy(view = event.view) }

            RulingsUiEvent.Distill -> distill()

            RulingsUiEvent.CloseDistill -> _uiState.update { it.copy(distill = null, view = RulingsView.Deck) }

            RulingsUiEvent.CopySuite -> copySuite()

            is RulingsUiEvent.SuiteSaved -> _uiState.update { s ->
                s.copy(distill = s.distill?.copy(message = event.name?.let { "Saved $it" } ?: event.error?.let { "Could not save: $it" }))
            }

            RulingsUiEvent.ResetArbitration -> reset()

            RulingsUiEvent.MessageShown -> _uiState.update { it.copy(message = null) }

            RulingsUiEvent.SaveSuite, RulingsUiEvent.Back -> Unit
        }
    }

    /** Pauses the fuzzer (the Bench Inspector calls it when the Rulings panel leaves the screen). */
    fun pause() {
        fuzzJob?.cancel()
        fuzzJob = null
        closeRunClock()
        _uiState.update { it.copy(fuzz = it.fuzz.copy(running = false)) }
    }

    override fun onCleared() {
        // A Bench fuzz request meant for this ViewModel must not start a later Rulings of the same case.
        benchSession?.fuzzToggle?.value?.takeIf { it.caseId == caseId }?.let(benchSession::consumeFuzzToggle)
        super.onCleared()
    }

    // ── Opening and resetting ──────────────────────────────────────────────────

    private suspend fun open() {
        val seed = settings.current().sessionSeed
        arbitrate.open(caseId, seed = seed, configure = configure).fold(
            onSuccess = { s ->
                session = s
                fuzzWallMs = 0L
                lastProgress = null
                runMark = null
                live = emptyMap()
                rulingOfClass.clear()
                frontOverride = null
                stored = rulings.byCase(caseId).getOrNull().orEmpty()
                val strikes = complexityAlerts(s)
                s.concludeIfDone() // a case whose earlier rulings left one lane is already complete
                _uiState.update {
                    it.copy(
                        loading = false,
                        error = null,
                        caseTitle = s.case.manifest.title,
                        statement = s.case.manifest.statement,
                        fuzz = FuzzStatusUi(),
                        guardAlerts = strikes,
                        distill = null,
                        view = RulingsView.Deck,
                    )
                }
                publish()
                if (toggleWhenOpen) {
                    toggleWhenOpen = false
                    toggleFuzz()
                }
            },
            onFailure = { e -> _uiState.update { it.copy(loading = false, error = "Could not open the arbitration of $caseId: ${e.message ?: e::class.simpleName}") } },
        )
    }

    /**
     * Why lanes were struck without a vote (a `ComplexityBounded` guard, Epic 9). On the first open the session carries
     * the violations; on a reopen the struck lanes are not swept again, so their stored `GUARD` witnesses explain them.
     */
    private suspend fun complexityAlerts(s: ArbitrationSession): List<GuardAlertUi> {
        val fresh = s.guardWitnesses.map { strikeAlert(it) }
        if (fresh.isNotEmpty() || witnesses == null) return fresh
        val unvoted = s.lanes.filter { it.isStruck && it.struckByRulingId == null }.map { it.ordinal }.toSet()
        if (unvoted.isEmpty()) return fresh
        val stored = witnesses.observeByCase(caseId).first().filter { it.splitKind == SplitKind.GUARD }
        return unvoted.sorted().mapNotNull { lane -> stored.filter { it.partitionSignature == lane.toString() }.minByOrNull { it.createdAt }?.let { strikeAlert(lane, it) } }
    }

    private fun reset() {
        val now = _uiState.value
        // A ruling or distill in flight would write to (or read) the arbitration being deleted.
        if (now.loading || now.deciding || now.distilling) return
        _uiState.update { it.copy(loading = true) }
        viewModelScope.launch {
            fuzzJob?.cancelAndJoin()
            fuzzJob = null
            arbitrate.reset(caseId).onFailure { e ->
                _uiState.update { it.copy(loading = false, message = "Could not reset: ${e.message ?: e::class.simpleName}") }
                return@launch
            }
            // The old session is gone: nothing may rule on it or fuzz it while the fresh one opens.
            session = null
            open()
        }
    }

    // ── Fuzzing ───────────────────────────────────────────────────────────────

    private fun toggleFuzz() {
        val s = session
        if (s == null || _uiState.value.loading) {
            toggleWhenOpen = !toggleWhenOpen
            return
        }
        if (fuzzJob?.isActive == true) {
            pause()
            return
        }
        if (s.isComplete) return
        runMark = timeSource.markNow()
        runStartExecutions = s.executions
        _uiState.update { it.copy(fuzz = it.fuzz.copy(running = true)) }
        fuzzJob = viewModelScope.launch {
            try {
                s.events.collect { e ->
                    apply(e)
                    publish()
                }
            } finally {
                if (session === s) _uiState.update { it.copy(fuzz = it.fuzz.copy(running = false)) }
            }
        }
    }

    /** The one reducer for both event sources (the flow and `RulingOutcome.events`). */
    private fun apply(event: FuzzEvent) {
        live = LiveClasses.apply(live, event)
        when (event) {
            is FuzzEvent.ClassFound, is FuzzEvent.ClassUpdated -> Unit

            is FuzzEvent.ClassDropped -> if (frontOverride == event.id) frontOverride = null

            is FuzzEvent.GuardBroken -> {
                val v = event.violation
                val alert = GuardAlertUi(RulingText.guardLabel(v.guard), v.detail, RunController.probeText(v.probe))
                _uiState.update { it.copy(guardAlerts = it.guardAlerts + alert) }
            }

            is FuzzEvent.Progress -> {
                lastProgress = event
                val elapsedMs = runMark?.elapsedNow()?.inWholeMilliseconds ?: 0L
                val ran = (event.executions - runStartExecutions).coerceAtLeast(0)
                val rate = if (elapsedMs > 0) ran * 1000 / elapsedMs else 0L
                _uiState.update {
                    it.copy(
                        fuzz = it.fuzz.copy(
                            executions = event.executions,
                            perSecond = rate,
                            coverage = event.coverage,
                            epochs = event.epoch + 1,
                            queueSize = event.queueSize,
                            openClasses = event.openClasses,
                        ),
                    )
                }
            }

            is FuzzEvent.Finished -> {
                _uiState.update { it.copy(fuzz = it.fuzz.copy(finished = event.reason, executions = event.executions)) }
                logFuzzFinished(event)
            }
        }
    }

    /** Adds the current run's wall time to [fuzzWallMs] (on pause and when the fuzzer finishes). */
    private fun closeRunClock() {
        runMark?.let { fuzzWallMs += it.elapsedNow().inWholeMilliseconds }
        runMark = null
    }

    private fun logFuzzFinished(event: FuzzEvent.Finished) {
        val s = session ?: return
        closeRunClock()
        val progress = lastProgress
        telemetry.log(TelemetryEvents.FUZZ_FINISHED, sessionId = s.sessionId, caseId = caseId) {
            put("seed", s.seed)
            put("epochs", progress?.let { it.epoch + 1 } ?: 0)
            put("executions", event.executions)
            put("rejected", progress?.rejected ?: 0L)
            put("coverage", progress?.coverage ?: 0)
            put("classes", s.classes.size)
            put("reason", event.reason.name)
            put("workers", s.workers)
            put("wallMs", fuzzWallMs)
        }
    }

    // ── Rulings ───────────────────────────────────────────────────────────────

    private fun decide(classId: Int, decision: ArbitrateDecision) {
        val s = session
        val now = _uiState.value
        if (s == null || now.loading || now.deciding) {
            // The deck already sent this card off: count a rejection so it comes back rather than staying gone.
            _uiState.update { it.copy(rejections = it.rejections + 1) }
            return
        }
        _uiState.update { it.copy(deciding = true, message = null) }
        val think = (clock() - frontShownAt).coerceAtLeast(0)
        viewModelScope.launch {
            s.rule(classId, decision, think).fold(
                onSuccess = { outcome ->
                    for (e in outcome.events) apply(e)
                    rulingOfClass[classId] = outcome.ruling.id
                    stored = rulings.byCase(caseId).getOrNull() ?: (stored + outcome.ruling)
                    if (frontOverride == classId) frontOverride = null
                    if (outcome.closed) {
                        fuzzJob?.cancel()
                        fuzzJob = null
                    }
                    _uiState.update { it.copy(deciding = false) }
                },
                onFailure = { e ->
                    _uiState.update { it.copy(deciding = false, rejections = it.rejections + 1, message = "Could not rule: ${e.message ?: e::class.simpleName}") }
                },
            )
            publish()
        }
    }

    /** Rebuilds every derived list from the session, the live classes and the (masked) stored rulings. */
    private fun publish() {
        val s = session ?: return
        val closed = s.isTruthRevealed
        val masked = stored.map { it.revealedIf(closed) }
        val byId = masked.associateBy { it.id }
        val all = live.values.sortedBy { it.id }
        val open = all.filter { it.isOpen }
        val pinned = frontOverride?.let { f -> open.firstOrNull { it.id == f } }
        val ordered = if (pinned != null) listOf(pinned) + open.filter { it.id != pinned.id } else open
        val front = ordered.firstOrNull()?.id
        if (front != frontId) {
            frontId = front
            frontShownAt = clock()
        }
        val linked = all.mapNotNull { rulingOfClass[it.id] }.toSet()
        val rows = all.map { c -> RulingText.rowOf(c, rulingOfClass[c.id]?.let(byId::get)) } + masked.filter { it.id !in linked }.map(RulingText::rowOf)
        val complete = s.isComplete
        val lanes = RulingText.lanesOf(s.lanes, s.activeLanes, closed)
        val summary = if (complete) {
            val truth = s.lanes.takeIf { closed && it.any { l -> l.truthCorrect != null } }?.filter { it.truthCorrect == true }?.map { it.ordinal }
            ArbitrationSummaryUi(
                survivors = s.activeLanes.sorted(),
                rulings = masked.size,
                openClauses = masked.count { it.decision == RulingDecision.BOTH },
                truthLanes = truth,
                matched = masked.count { it.matchedTruth == true },
                judged = masked.count { it.matchedTruth != null },
            )
        } else {
            null
        }
        val schema = s.case.schema
        _uiState.update {
            it.copy(
                lanes = lanes,
                cards = ordered.map { c -> RulingText.cardOf(c, schema) },
                classes = rows,
                closed = closed,
                complete = complete,
                summary = summary,
            )
        }
    }

    // ── Distill ───────────────────────────────────────────────────────────────

    private fun distill() {
        val s = session ?: return
        if (_uiState.value.distilling || _uiState.value.loading) return
        _uiState.update { it.copy(distilling = true, message = null) }
        viewModelScope.launch {
            // The queue is read between epochs: pause the fuzzer first.
            fuzzJob?.cancelAndJoin()
            fuzzJob = null
            _uiState.update { it.copy(fuzz = it.fuzz.copy(running = false)) }
            val inputs = DistillInputs(
                classes = live.values.sortedBy { it.id },
                queueProbes = s.queue(),
                guardWitnesses = s.guardWitnesses.map { it.probe },
                seed = s.seed,
                discriminatingProbes = s.executions.takeIf { it > 0 },
            )
            distillSuite(caseId, inputs).fold(
                onSuccess = { r ->
                    _uiState.update {
                        it.copy(distilling = false, distill = DistillUiState.of(r, it.caseTitle).copy(reduceMotion = it.reduceMotion), view = RulingsView.Distill)
                    }
                },
                onFailure = { e -> _uiState.update { it.copy(distilling = false, message = "Could not distill: ${e.message ?: e::class.simpleName}") } },
            )
        }
    }

    private fun strikeAlert(v: GuardViolation): GuardAlertUi = GuardAlertUi(
        guard = RulingText.guardLabel(v.guard),
        detail = v.detail,
        probeText = v.recipe?.let { "${it.family} · n = ${it.size}" } ?: RunController.probeText(v.probe),
        lane = v.lane,
    )

    private fun strikeAlert(lane: Int, w: Witness): GuardAlertUi = GuardAlertUi(
        guard = COMPLEXITY_GUARD,
        detail = w.splitText.orEmpty(),
        probeText = w.recipe?.let { "${it.family} · n = ${it.size}" } ?: RunController.probeText(w.minimalProbe),
        lane = lane,
    )

    private fun copySuite() {
        val d = _uiState.value.distill ?: return
        if (!d.hasSource) return
        appUtil.shareText(d.fileName, d.source)
        if (isDesktop) _uiState.update { s -> s.copy(distill = s.distill?.copy(message = "Copied")) }
    }
}

private const val COMPLEXITY_GUARD = "Complexity-bounded"

/**
 * Live classes keyed by their stable `EquivalenceClass.id`: found and updated classes replace the entry with that id
 * (a strike may change a class's key, never its id), dropped ones leave. Other events change nothing.
 */
internal object LiveClasses {
    fun apply(live: Map<Int, EquivalenceClass>, event: FuzzEvent): Map<Int, EquivalenceClass> = when (event) {
        is FuzzEvent.ClassFound -> live + (event.cls.id to event.cls)
        is FuzzEvent.ClassUpdated -> live + (event.cls.id to event.cls)
        is FuzzEvent.ClassDropped -> live - event.id
        is FuzzEvent.GuardBroken, is FuzzEvent.Progress, is FuzzEvent.Finished -> live
    }
}
