package dev.counterproof.app.presentation.screens.bench

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.corpus.GhostJson
import dev.counterproof.app.data.corpus.GhostScript
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.InspectorRequest
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.model.CaseSummary
import dev.counterproof.app.domain.model.LaneInfo
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.proximity.GaugeReading
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.shrink.ShrinkFrame
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.presentation.components.common.VisibleSource
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.state.GhostReplayController
import dev.counterproof.app.presentation.screens.bench.state.ProbeEditorState
import dev.counterproof.app.presentation.screens.bench.state.RunController
import dev.counterproof.app.presentation.screens.replay.state.TraceController
import dev.counterproof.app.presentation.screens.replay.state.TraceLaneSpec
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.extensions.nowEpochMillis
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/**
 * The Bench (blueprint Section 7.1). Observes the open case in [BenchSessionHolder], compiles it on [engineDispatcher]
 * and owns three plain state holders per open case: [ProbeEditorState] (the probe and its undo stack), [RunController]
 * (the Gauge pipeline, commits, reduction and persistence) and [GhostReplayController]. State changes go through
 * `_uiState.update`; one-off effects (haptics) through [effects].
 *
 * A committed split is reduced at once ([autoReduce]); frames are paced by [reductionFrameMillis] so the Reduction
 * theatre can play them (no pacing with reduced motion).
 *
 * **Ghost replay.** When [introGhostCaseId] opens and the intro has not been seen (and motion is not reduced), its
 * bundled [GhostScript] (read with [readBytes]) plays through [GhostReplayController] on the real engine without storing
 * anything. Any input but a hover takes over: the ghost stops, its split and reduction leave the screen, the builder
 * starts clean on the script's opening probe, and the input then applies as usual. Skipping or finishing marks
 * `introSeen`, so the ghost never plays again.
 */
class BenchViewModel(
    private val sessionHolder: BenchSessionHolder,
    private val cases: CaseRepository,
    private val engine: BenchEngine,
    private val sessions: SessionRepository,
    private val witnesses: WitnessRepository,
    private val concludeSession: ConcludeSessionUseCase,
    private val sealWitness: SealWitnessUseCase,
    private val settings: SettingsRepository,
    private val engineDispatcher: CoroutineDispatcher,
    private val clock: () -> Long = ::nowEpochMillis,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val platform: String = platformName(),
    private val reductionFrameMillis: Long = REDUCTION_FRAME_MS,
    private val autoReduce: Boolean = true,
    private val readBytes: suspend (String) -> ByteArray = { Res.readBytes(it) },
    private val introGhostCaseId: String = GhostScript.INTRO_CASE_ID,
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) : ViewModel() {
    private val _uiState = MutableStateFlow(BenchUiState())
    val uiState: StateFlow<BenchUiState> = _uiState.asStateFlow()

    private val _effects = Channel<BenchEffect>(Channel.BUFFERED)
    val effects: Flow<BenchEffect> = _effects.receiveAsFlow()

    private val ghost = GhostReplayController(engine, engineDispatcher, reductionFrameMillis)

    // Written on the main thread, read by haptic() on the gauge dispatcher.
    @Volatile
    private var hapticsEnabled = true

    /** The open case's state holders; main thread only. */
    private var open: OpenCase? = null

    private class OpenCase(
        val controller: RunController,
        val editor: ProbeEditorState,
        val scope: CoroutineScope,
        val trace: TraceController,
        /** How each lane shows in Trace Replay (sealed lanes of an open case hide their locals). */
        val laneSpecs: List<TraceLaneSpec>,
        var lastCommitAt: Long,
        /** The recording in flight; a newer commit cancels it. */
        var recordJob: Job? = null,
        var currentOrdinal: Int? = null,
        var reducibleOrdinal: Int? = null,
        /** A release arrived while a commit was running; it is committed when that run finishes. */
        var pendingCommit: Boolean = false,
        /** The session was (or is being) concluded: on a witness, on Abandon, or when the case was switched away. */
        var concluded: Boolean = false,
        /** Sealed lanes' source, revealed in the Lanes pane once the case closes. */
        val sealedLines: Map<Int, List<String>> = emptyMap(),
        /** Each lane's source as shown (no `//@target`); engine line numbers go through it. */
        val sources: Map<Int, VisibleSource> = emptyMap(),
        /** Where the builder restarts when the user takes over from a ghost (the script's opening probe). */
        var ghostReset: Probe? = null,
        /** The user has acted on this case: a ghost that is still loading must not start. */
        var touched: Boolean = false,
        /** The witness's minimal probe, once this session found one (the probe the Trace tab replays for it). */
        var witnessProbe: Probe? = null,
        /** The probe whose recording the Trace tab shows (set when its load completes). */
        var tracedProbe: Probe? = null,
        /** An evidence step asked for while the witness's recording was still loading: applied once it is on screen. */
        var pendingSeek: Pair<Probe, Long>? = null,
        /** Builder edits since the last commit (`probe.committed`'s `dragSamples`). */
        var dragSamples: Int = 0,
    ) {
        /** [line] of [lane] (original numbering) as numbered on screen. */
        fun displayLine(lane: Int, line: Int): Int? = (sources[lane] ?: VisibleSource.Identity).displayLine(line)
    }

    init {
        viewModelScope.launch {
            settings.settings.filterNotNull().collect { s ->
                hapticsEnabled = s.haptics
                _uiState.update {
                    it.copy(reduceMotion = s.reduceMotion, rigor = RatingUi(s.rigor.rating.roundToInt(), s.rigor.deviation.roundToInt()))
                }
            }
        }
        viewModelScope.launch { ghost.ghost.collect { g -> _uiState.update { it.copy(ghost = g) } } }
        viewModelScope.launch {
            sessionHolder.focus.collectLatest { focus ->
                // collectLatest has already cancelled the previous case's scope; its session is concluded here.
                if (ghost.skip()) markIntroSeen()
                open?.let(::concludeLeft)
                open = null
                if (focus == null) _uiState.update { fresh(it, loading = false) } else openCase(focus.caseId, focus.lineagePair)
            }
        }
        viewModelScope.launch {
            sessionHolder.inspectorRequest.filterNotNull().collect { request ->
                showInInspector(request)
                sessionHolder.consumeInspectorRequest(request)
            }
        }
    }

    fun onUiEvent(event: BenchUiEvent) {
        // Hovering is not an input; anything else takes over from a ghost before it applies.
        if (event !is BenchUiEvent.TraceHoverVar) {
            open?.touched = true
            takeOverFromGhost()
        }
        when (event) {
            is BenchUiEvent.ProbeChanged -> onProbeChanged(event.param, event.value)

            BenchUiEvent.ProbeCommitted -> withOpen { o ->
                when {
                    idle() -> if (o.editor.commit()) runCommit(o, viaBrush = null)
                    o.editor.isDirty -> o.pendingCommit = true // committing now would skip the run and lose the release
                }
            }

            BenchUiEvent.RunPressed -> withOpen {
                if (_uiState.value.busy == BenchBusy.Idle) {
                    it.editor.commit()
                    runCommit(it, viaBrush = null)
                }
            }

            is BenchUiEvent.BrushApplied -> onBrush(event.param, event.brushId)

            is BenchUiEvent.HintRequested -> onHintRequested(event.param)

            is BenchUiEvent.ParamSelected -> _uiState.update { it.copy(selectedParam = event.index.coerceIn(0, max(0, it.params.size - 1))) }

            is BenchUiEvent.LaneSelected -> {
                _uiState.update { it.copy(selectedLane = event.index.coerceIn(0, max(0, it.lanes.size - 1))) }
                withOpen { it.trace.selectLane(_uiState.value.selectedLane) }
            }

            is BenchUiEvent.LaneVisibilityToggled -> _uiState.update { s ->
                val lanes = s.lanes.map { if (it.index == event.index) it.copy(visible = !it.visible) else it }
                if (lanes.none { it.visible }) s else s.copy(lanes = lanes)
            }

            is BenchUiEvent.HistorySelected -> onHistorySelected(event.ordinal)

            is BenchUiEvent.PanelSelected -> _uiState.update { it.copy(panel = event.panel) }

            is BenchUiEvent.InspectorSelected -> _uiState.update { it.copy(inspector = event.tab) }

            BenchUiEvent.Undo -> withOpen { o -> if (idle()) o.editor.undo()?.let { probeReplaced(o, it) } }

            BenchUiEvent.Redo -> withOpen { o -> if (idle()) o.editor.redo()?.let { probeReplaced(o, it) } }

            BenchUiEvent.ReducePressed -> withOpen { o ->
                if (idle()) o.reducibleOrdinal?.let { startReduction(o, it) }
            }

            BenchUiEvent.RevealGate -> onReveal()

            // Handled above: the ghost has already stopped.
            BenchUiEvent.GhostSkipped -> Unit

            BenchUiEvent.AbandonCase -> withOpen { o ->
                o.concluded = true
                viewModelScope.launch {
                    o.controller.abandon()?.onFailure { e -> _effects.trySend(BenchEffect.Message("Could not close the session: ${e.message}")) }
                    sessionHolder.close()
                }
            }

            is BenchUiEvent.SealPressed -> onSeal(event.windowClass)

            is BenchUiEvent.OpenDebrief -> {
                val sessionId = _uiState.value.lastSessionId ?: return
                if (event.windowClass == AppWindowClass.Expanded) {
                    _uiState.update { it.copy(inspector = InspectorTab.Debrief) }
                } else {
                    _effects.trySend(BenchEffect.OpenDebrief(sessionId))
                }
            }

            BenchUiEvent.ImportCapsule -> _effects.trySend(BenchEffect.OpenCapsule(""))

            BenchUiEvent.OpenTelemetry -> _effects.trySend(BenchEffect.OpenTelemetry)

            is BenchUiEvent.OpenReplay -> onOpenReplay(event.windowClass)

            is BenchUiEvent.TraceSeek -> withOpen { it.trace.seek(event.step) }

            is BenchUiEvent.TraceStepBy -> withOpen { it.trace.stepBy(event.delta) }

            BenchUiEvent.TraceJumpToSplit -> withOpen { it.trace.jumpToSplit() }

            BenchUiEvent.TraceToggleSlice -> withOpen { it.trace.toggleSlice() }

            BenchUiEvent.TraceTogglePlay -> withOpen { it.trace.togglePlay() }

            BenchUiEvent.TraceCycleSpeed -> withOpen { it.trace.cycleSpeed() }

            is BenchUiEvent.TraceHoverVar -> withOpen { it.trace.hover(event.name) }

            is BenchUiEvent.TraceFork -> withOpen { it.trace.fork(event.lane, event.slot, event.name, event.newValue) }

            BenchUiEvent.TraceClearFork -> withOpen { it.trace.clearFork() }

            is BenchUiEvent.ToggleFuzz -> {
                val case = _uiState.value.case?.takeIf { _uiState.value.isArbitrate } ?: return
                // The Rulings own the live fuzzer; the Bench only asks (a Rulings created later still picks it up).
                sessionHolder.requestFuzzToggle(case.id)
                showRulings(case.id, event.windowClass)
            }

            is BenchUiEvent.OpenRulings -> {
                val case = _uiState.value.case?.takeIf { _uiState.value.isArbitrate } ?: return
                showRulings(case.id, event.windowClass)
            }

            BenchUiEvent.OpenLineage -> {
                val case = _uiState.value.case?.takeIf { _uiState.value.isLineage } ?: return
                _effects.trySend(BenchEffect.OpenLineage(case.id))
            }

            is BenchUiEvent.OpenTunnel -> {
                val case = _uiState.value.case?.takeIf { _uiState.value.isStress } ?: return
                if (event.windowClass == AppWindowClass.Expanded) {
                    _uiState.update { it.copy(inspector = InspectorTab.Tunnel) }
                } else {
                    _effects.trySend(BenchEffect.OpenTunnel(case.id))
                }
            }
        }
    }

    /** The Inspector's Rulings tab on Expanded; otherwise the pushed Rulings route. */
    private fun showRulings(caseId: String, windowClass: AppWindowClass) {
        if (windowClass == AppWindowClass.Expanded) {
            _uiState.update { it.copy(inspector = InspectorTab.Rulings) }
        } else {
            _effects.trySend(BenchEffect.OpenRulings(caseId))
        }
    }

    // ── Case lifecycle ──────────────────────────────────────────────────────────

    /**
     * Opens case [id]. A Lineage case opened from the Lineage screen is focused on [lineagePair] `(S_i, S_i+1)`: only
     * that pair splits, and only its two revisions are shown.
     */
    private suspend fun openCase(id: String, lineagePair: Int?): Unit = coroutineScope {
        _uiState.update { fresh(it, loading = true) }
        val spec = cases.loadSpec(id).getOrNull()
        if (spec == null) {
            _uiState.update { it.copy(loading = false, error = "Case $id is not installed.") }
            return@coroutineScope
        }
        val summary = cases.getCase(id).getOrNull()
        val laneInfos = cases.getLanes(id).getOrNull().orEmpty()
        val compiled = when (val r = withContext(engineDispatcher) { engine.compile(spec) }) {
            is CompileOutcome.Success -> r.case

            is CompileOutcome.Failure -> {
                val first = r.diagnostics.firstOrNull()
                val detail = first?.let { "${it.file}:${it.diagnostic.span.line}: ${it.diagnostic.message}" } ?: "unknown error"
                _uiState.update { it.copy(loading = false, error = "Case $id does not compile ($detail).") }
                return@coroutineScope
            }
        }
        val appSettings = settings.current()
        settings.update { it.copy(lastCaseId = id) }
        val pair = lineagePair?.takeIf { p -> (compiled.claim as? Claim.Lineage)?.pairs?.indices?.contains(p) == true }

        val controller = RunController(
            engine = engine,
            case = compiled,
            sessions = sessions,
            witnesses = witnesses,
            concludeSession = concludeSession,
            sessionSeed = appSettings.sessionSeed,
            platform = platform,
            engineDispatcher = engineDispatcher,
            clock = clock,
            timeSource = timeSource,
            onHaptic = ::haptic,
            lineagePair = pair,
            telemetry = telemetry,
        )
        telemetry.log(TelemetryEvents.CASE_OPENED, caseId = id) {
            put("claim", compiled.manifest.claim.name)
            put("family", compiled.manifest.family)
            put("resilience", summary?.resilience?.rating ?: compiled.manifest.resilience)
            put("source", summary?.source?.name)
        }
        val editor = ProbeEditorState(controller.initialProbe())
        val closed = summary?.isClosed == true
        // Compiled from spec.laneSources, so the engine's line numbers are that text's; shown without `//@target`.
        val sources = compiled.lanes.associate { lane -> lane.index to VisibleSource.of(spec.laneSources[lane.index]) }
        val laneSpecs = compiled.lanes.map { lane ->
            TraceLaneSpec(
                lane.index,
                lane.label,
                sealed = lane.sealed && !closed,
                struck = laneInfos.firstOrNull { it.ordinal == lane.index }?.isStruck == true,
                source = sources.getValue(lane.index),
            )
        }
        val trace = TraceController(engine, engineDispatcher, this)
        val sealedLines = compiled.lanes.filter { it.sealed }.associate { lane -> lane.index to sources.getValue(lane.index).lines }
        val o = OpenCase(controller, editor, this, trace, laneSpecs, lastCommitAt = clock(), sealedLines = sealedLines, sources = sources)
        open = o
        _uiState.update {
            it.copy(
                loading = false,
                case = header(compiled, summary),
                lanes = lanes(compiled, sources, laneInfos, closed = closed, lineagePair = pair),
                selectedLane = pair ?: 0,
                lineagePair = pair,
                params = compiled.schema.params.mapIndexed { i, p ->
                    ParamUi(p.name, p.type, editor.probe.value.values[i], p.builderMax, controller.brushes(i).map { b -> BrushUi(b.id, b.label) })
                },
                // An Arbitrate case is ruled in the Rulings and a Stress case swept in the Wind Tunnel: the Expanded
                // Inspector opens on them.
                inspector = when (compiled.manifest.claim) {
                    ClaimKind.ARBITRATE -> InspectorTab.Rulings
                    ClaimKind.STRESS -> InspectorTab.Tunnel
                    else -> it.inspector
                },
            )
        }
        // Rulings strike lanes in Room while this case is open (the Rulings run the fuzzer): show them struck at once.
        launch {
            cases.observeLanes(id).collect { infos ->
                val struck = infos.filter { it.isStruck }.mapTo(HashSet()) { it.ordinal }
                _uiState.update { s -> s.copy(lanes = s.lanes.map { lane -> if (lane.struck == (lane.index in struck)) lane else lane.copy(struck = lane.index in struck) }) }
            }
        }
        // The Tunnel (or the Rulings) may close the case and re-rate it while it is open here: follow Room.
        launch {
            cases.observeCase(id).collect { summary ->
                if (summary == null) return@collect
                val closed = summary.isClosed
                _uiState.update { s ->
                    val c = s.case ?: return@update s
                    val resilience = summary.resilience.rating.roundToInt()
                    if (c.closed == closed && c.resilience == resilience) return@update s
                    s.copy(
                        case = c.copy(closed = closed, resilience = resilience),
                        lanes = if (closed) s.lanes.map { lane -> o.sealedLines[lane.index]?.takeIf { lane.lines.isEmpty() }?.let { lane.copy(lines = it) } ?: lane } else s.lanes,
                    )
                }
            }
        }
        launch { controller.readings(editor.probe).collect { r -> _uiState.update { it.withReading(r, o::displayLine) } } }
        launch { controller.coarse.collect { c -> _uiState.update { it.copy(gauge = it.gauge.copy(coarse = c)) } } }
        launch { trace.trace.collect { t -> _uiState.update { it.copy(trace = t) } } }
        launch { playIntroGhost(o, appSettings) }
        awaitCancellation()
    }

    // ── Ghost replay ────────────────────────────────────────────────────────────

    /** Plays the intro ghost on [o] once: only for [introGhostCaseId], before the intro was seen, with motion allowed. */
    private suspend fun playIntroGhost(o: OpenCase, s: AppSettings) {
        val case = o.controller.case
        if (case.id != introGhostCaseId || s.introSeen || s.reduceMotion) return
        val script = try {
            GhostJson.decode(readBytes(GhostScript.pathFor(case.id)).decodeToString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return // no bundled ghost: the Bench simply opens
        }
        if (script.caseId != case.id || open !== o || o.touched) return
        o.ghostReset = script.openingProbe
        ghost.start(o.scope, script, case, o.editor, ghostSink(o), onFinished = ::markIntroSeen)
    }

    /** Ghost results become Bench state only while their case is still open. */
    private fun ghostSink(o: OpenCase) = object : GhostReplayController.Sink {
        override fun onProbe(probe: Probe) {
            if (open === o) _uiState.update { it.copy(params = it.params.withProbe(probe)) }
        }

        override fun onRun(outcome: RunOutcome) {
            if (open === o) _uiState.update { it.withReading(outcome.reading, o::displayLine).copy(split = splitUi(o.controller.case, outcome)) }
        }

        override fun onReduction(reduction: ReductionUi) {
            if (open === o) _uiState.update { it.copy(reduction = reduction) }
        }
    }

    /**
     * Stops a playing (or just finished) ghost and gives the Bench back clean: the ghost's split and reduction go, and
     * the builder restarts on the script's opening probe with no undo history. Marks the intro as seen.
     */
    private fun takeOverFromGhost() {
        if (!ghost.skip()) return
        markIntroSeen()
        val o = open ?: return
        val reset = o.ghostReset ?: o.controller.initialProbe()
        o.editor.reset(reset)
        _uiState.update {
            it.copy(ghost = null, params = it.params.withProbe(reset), split = null, reduction = null, canUndo = false, canRedo = false)
        }
    }

    private fun markIntroSeen() {
        viewModelScope.launch { settings.update { it.copy(introSeen = true) } }
    }

    // ── Probe editing ───────────────────────────────────────────────────────────

    private fun onProbeChanged(param: Int, value: ProbeValue) = withOpen { o ->
        if (_uiState.value.busy == BenchBusy.Reducing) return@withOpen
        o.editor.edit(param, value)
        o.dragSamples++
        _uiState.update { it.copy(params = it.params.withProbe(o.editor.probe.value), reduction = null) }
    }

    /** The element count a brush on [param] of [current] uses: the value's own size (at least 8), within the builder. */
    private fun brushSize(current: Probe, param: Int, spec: ParamUi): Int {
        val target = max(RunController.elementsOf(current.values[param]), DEFAULT_BRUSH_SIZE)
        return spec.builderMax?.let { min(target, it) } ?: target
    }

    /** Chooses the Hint's one-tap brush for the current probe: a valid, non-splitting setup, or none. */
    private fun onHintRequested(param: Int) = withOpen { o ->
        val current = o.editor.probe.value
        val spec = _uiState.value.params.getOrNull(param) ?: return@withOpen
        val existing = _uiState.value.hintBrush
        if (existing != null && existing.param == param && existing.probe == current) return@withOpen
        val size = brushSize(current, param, spec)
        o.scope.launch {
            val choice = o.controller.selectHintBrush(current, param, size)
            val ui = HintBrushUi(param, current, choice?.brush?.id, choice?.brush?.label)
            if (o.editor.probe.value == current) _uiState.update { it.copy(hintBrush = ui) }
        }
    }

    private fun onBrush(param: Int, brushId: String) = withOpen { o ->
        if (!idle()) return@withOpen
        val current = o.editor.probe.value
        val spec = _uiState.value.params.getOrNull(param) ?: return@withOpen
        val size = brushSize(current, param, spec)
        val next = o.controller.applyBrush(current, param, brushId, size) ?: return@withOpen
        o.editor.set(next)
        _uiState.update { it.copy(params = it.params.withProbe(next), selectedParam = param, reduction = null) }
        if (o.editor.commit()) runCommit(o, viaBrush = brushId)
    }

    private fun onHistorySelected(ordinal: Int) = withOpen { o ->
        if (!idle()) return@withOpen
        val attempt = o.controller.attempts.getOrNull(ordinal - 1) ?: return@withOpen
        o.currentOrdinal = ordinal
        o.editor.set(attempt.probe)
        _uiState.update { it.copy(params = it.params.withProbe(attempt.probe), history = history(o), reduction = null) }
    }

    private fun probeReplaced(o: OpenCase, probe: Probe) {
        _uiState.update {
            it.copy(params = it.params.withProbe(probe), canUndo = o.editor.canUndo, canRedo = o.editor.canRedo, reduction = null)
        }
    }

    private fun onReveal() = withOpen { o ->
        val state = _uiState.value
        val lane = state.gauge.gateLane ?: return@withOpen
        if (state.revealsLeft <= 0 || state.gauge.gateText != null) return@withOpen
        _uiState.update { it.copy(revealsLeft = it.revealsLeft - 1) }
        val gateIndex = state.gauge.gateIndex
        o.scope.launch {
            o.controller.reveal(lane, gateIndex)
            val probe = o.editor.probe.value
            val reading = o.controller.gauge(probe)
            if (o.editor.probe.value == probe) _uiState.update { it.withReading(reading, o::displayLine) }
        }
    }

    // ── Commit and reduce ───────────────────────────────────────────────────────

    private fun runCommit(o: OpenCase, viaBrush: String?) {
        if (!idle()) return
        val probe = o.editor.committed
        val now = clock()
        val think = (now - o.lastCommitAt).coerceAtLeast(0)
        o.lastCommitAt = now
        val drags = o.dragSamples
        o.dragSamples = 0
        // The trace on screen belongs to the previous probe; stop its playback now rather than when the new one loads.
        o.trace.pause()
        _uiState.update { it.copy(busy = BenchBusy.Running, canUndo = o.editor.canUndo, canRedo = o.editor.canRedo) }
        o.scope.launch {
            val commit = o.controller.commit(probe, viaBrush, think, drags)
            val ordinal = commit.attempt.ordinal
            o.currentOrdinal = ordinal
            val split = commit.outcome.split != null
            if (split) o.reducibleOrdinal = ordinal
            // A drag that started during the run already has its own reading; the committed one would be stale.
            val onBuilder = o.editor.probe.value == probe
            _uiState.update {
                (if (onBuilder) it.withReading(commit.outcome.reading, o::displayLine) else it).copy(
                    busy = BenchBusy.Idle,
                    history = history(o),
                    split = splitUi(o.controller.case, commit.outcome),
                    canReduce = o.reducibleOrdinal != null,
                )
            }
            val pending = o.pendingCommit
            o.pendingCommit = false
            // The reduced witness replaces the builder's probe, so a release made during the run is dropped. The
            // trace is recorded on the minimal witness once the reduction ends, and the session concluded then.
            if (split && autoReduce && startReduction(o, ordinal)) return@launch
            // A split that is not reduced now (auto-reduce off, or nothing to shrink) concludes the session at once.
            if (split) concludeWitness(o)
            if (pending && o.editor.commit()) runCommit(o, viaBrush = null) else recordTrace(o, probe)
        }
    }

    /**
     * Records [probe] forensically on the engine dispatcher and shows it in Trace Replay, with the lanes' line heat and
     * the split's divergence step. A newer recording cancels this one, and a result is dropped unless [probe] is still
     * the builder's committed probe of the same open case (the commit-reading guard).
     */
    private fun recordTrace(o: OpenCase, probe: Probe) {
        o.recordJob?.cancel()
        o.recordJob = o.scope.launch {
            // A Lineage case focused on pair p marks the divergence (and the split) of (S_p, S_p+1), the lanes on show.
            val case = o.controller.case
            val focused = o.controller.lineagePair?.let { p -> (case.claim as? Claim.Lineage)?.pairs?.getOrNull(p) }
            val run = withContext(engineDispatcher) { engine.record(case, probe, preferredPair = focused) }
            if (open !== o || o.editor.committed != probe) return@launch
            val model = o.trace.load(run, o.laneSpecs, selectedLane = _uiState.value.selectedLane)
            if (open !== o || o.editor.committed != probe) return@launch
            o.tracedProbe = probe
            o.pendingSeek?.takeIf { it.first == probe }?.let { (_, step) -> o.trace.seek(step) }
            o.pendingSeek = null
            val hidden = o.laneSpecs.filter { it.sealed }.mapTo(HashSet()) { it.index }
            _uiState.update { s ->
                s.copy(
                    lanes = s.lanes.map { lane ->
                        val source = o.sources[lane.index] ?: VisibleSource.Identity
                        val heat = if (lane.index in hidden) emptyList() else source.remapHeat(run.lane(lane.index)?.lineHeat.orEmpty())
                        lane.copy(lineHeat = heat)
                    },
                    split = s.split?.let { split ->
                        val d = model?.split
                        split.copy(step = d?.step, line = d?.line, laneA = d?.laneA, laneB = d?.laneB)
                    },
                )
            }
        }
    }

    private fun onOpenReplay(windowClass: AppWindowClass) {
        val state = _uiState.value
        val witness = state.witness
        when {
            windowClass == AppWindowClass.Expanded -> _uiState.update { it.copy(inspector = InspectorTab.Trace) }
            witness != null -> _effects.trySend(BenchEffect.OpenReplay(witness.id))
            else -> _uiState.update { it.copy(panel = BenchPanel.Trace) }
        }
    }

    /** Starts reducing committed witness [ordinal]; false when it has nothing to reduce. */
    private fun startReduction(o: OpenCase, ordinal: Int): Boolean {
        val frames = o.controller.reduce(ordinal) ?: return false
        val attempt = o.controller.attempts[ordinal - 1]
        o.reducibleOrdinal = null
        o.trace.pause()
        _uiState.update {
            it.copy(
                busy = BenchBusy.Reducing,
                canReduce = false,
                reduction = ReductionUi(attempt.probe, null, "", attempt.elements, attempt.elements, evaluations = 0, frame = 0),
            )
        }
        o.scope.launch {
            var last: ShrinkFrame? = null
            var index = 0
            try {
                frames.collect { f ->
                    last = f
                    index++
                    _uiState.update { s ->
                        s.copy(
                            reduction = ReductionUi(
                                probe = f.probe,
                                previous = s.reduction?.probe,
                                pass = f.pass,
                                fromElements = attempt.elements,
                                toElements = f.sizeAfter.elements,
                                evaluations = f.evaluations,
                                frame = index,
                                done = f.done,
                                minimal = f.minimal,
                            ),
                        )
                    }
                    if (!f.done && !_uiState.value.reduceMotion && reductionFrameMillis > 0) delay(reductionFrameMillis)
                }
            } catch (e: CancellationException) {
                // The case was left mid-reduction (switched away, or the Bench emptied). The split still concludes the
                // session as a witness, so keep the witness as far as the reduction got; this runs before the case
                // switch concludes the session (collectLatest joins this scope first).
                withContext(NonCancellable) { o.controller.recordInterruptedWitness(ordinal, last) }
                throw e
            }
            val final = last ?: return@launch
            val witness = withContext(NonCancellable) { o.controller.recordWitness(ordinal, final) }
            o.witnessProbe = witness.minimalProbe
            o.editor.set(witness.minimalProbe)
            o.editor.commit()
            _uiState.update {
                it.copy(
                    busy = BenchBusy.Idle,
                    params = it.params.withProbe(witness.minimalProbe),
                    history = history(o),
                    canUndo = o.editor.canUndo,
                    canRedo = o.editor.canRedo,
                    witness = WitnessUi(
                        id = witness.id,
                        foundElements = attempt.elements,
                        minimalElements = final.sizeAfter.elements,
                        minimal = witness.isMinimal,
                        minimalText = RunController.probeText(witness.minimalProbe),
                    ),
                )
            }
            recordTrace(o, witness.minimalProbe)
            concludeWitness(o)
        }
        return true
    }

    // ── Conclusion, Debrief and Seal ────────────────────────────────────────────

    /**
     * Concludes the open session as a witness once (after its reduction, or at once without one) through
     * [ConcludeSessionUseCase]; then the Bench shows the new Rigor and the case as closed (sealed lanes' source
     * revealed), selects the Inspector's Debrief tab (Expanded), and emits [BenchEffect.OpenDebrief] (the sheet on
     * Compact and Medium). Runs on the ViewModel scope, so leaving the case right after a split still concludes it.
     */
    private fun concludeWitness(o: OpenCase) {
        if (o.concluded) return
        o.concluded = true
        viewModelScope.launch {
            val conclusion = o.controller.conclude(SessionOutcome.WITNESS)?.getOrElse { e ->
                o.concluded = false
                _effects.trySend(BenchEffect.Message("Could not conclude the session: ${e.message}"))
                return@launch
            } ?: return@launch
            if (open !== o) return@launch
            val closed = conclusion.outcome == SessionOutcome.WITNESS
            _uiState.update { s ->
                s.copy(
                    lastSessionId = conclusion.session.id,
                    debrief = DebriefSummaryUi(
                        sessionId = conclusion.session.id,
                        efficiency = conclusion.efficiency,
                        ratingBefore = conclusion.ratingBefore?.rating?.roundToInt(),
                        ratingAfter = conclusion.ratingAfter?.rating?.roundToInt(),
                        band = conclusion.band?.label,
                    ),
                    rigor = conclusion.ratingAfter?.let { RatingUi(it.rating.roundToInt(), it.deviation.roundToInt()) } ?: s.rigor,
                    case = s.case?.let { c ->
                        c.copy(
                            closed = c.closed || closed,
                            resilience = conclusion.resilienceAfter?.rating?.roundToInt() ?: c.resilience,
                        )
                    },
                    lanes = if (closed) s.lanes.map { lane -> o.sealedLines[lane.index]?.takeIf { lane.lines.isEmpty() }?.let { lane.copy(lines = it) } ?: lane } else s.lanes,
                    inspector = InspectorTab.Debrief,
                )
            }
            _effects.trySend(BenchEffect.OpenDebrief(conclusion.session.id))
        }
    }

    /** A case left behind (switched away from, or the Bench emptied) concludes its session as abandoned. */
    private fun concludeLeft(o: OpenCase) {
        if (o.concluded) return
        o.concluded = true
        viewModelScope.launch { o.controller.abandon() }
    }

    /** Seals the stored witness; Expanded shows the capsule in the Inspector, otherwise the Capsule route opens. */
    private fun onSeal(windowClass: AppWindowClass) = withOpen { o ->
        val witness = _uiState.value.witness ?: return@withOpen
        if (!idle()) return@withOpen
        o.trace.pause()
        _uiState.update { it.copy(busy = BenchBusy.Sealing) }
        o.scope.launch {
            val result = sealWitness(witness.id)
            _uiState.update { it.copy(busy = BenchBusy.Idle) }
            result.fold(
                onSuccess = { sealed ->
                    val id = sealed.capsule.id
                    if (windowClass == AppWindowClass.Expanded) {
                        _uiState.update { it.copy(lastCapsuleId = id, inspector = InspectorTab.Capsule) }
                    } else {
                        _uiState.update { it.copy(lastCapsuleId = id) }
                        _effects.trySend(BenchEffect.OpenCapsule(id))
                    }
                },
                onFailure = { e -> _effects.trySend(BenchEffect.Message("Could not save the proof card: ${e.message}")) },
            )
        }
    }

    /** An Inspector request from the [InspectorRouter][dev.counterproof.app.presentation.navigation.InspectorRouter]. */
    private fun showInInspector(request: InspectorRequest) {
        // The Trace tab replays only this Bench's own witness. Another one (a Debrief opened from the Ledger for a
        // different case or session) gets the pushed Replay screen instead of this case's trace.
        // It is also pushed once the Bench has moved on to another probe: the Trace tab then shows that probe's run.
        if (request is InspectorRequest.Replay && (_uiState.value.witness?.id != request.witnessId || !showsWitnessProbe())) {
            _effects.trySend(BenchEffect.OpenReplay(request.witnessId, request.initialStep))
            return
        }
        // Likewise the Rulings tab holds the Bench's own Arbitrate case; another case's Rulings are pushed.
        if (request is InspectorRequest.Rulings && !(_uiState.value.case?.id == request.caseId && _uiState.value.isArbitrate)) {
            _effects.trySend(BenchEffect.OpenRulings(request.caseId))
            return
        }
        // And the Tunnel tab holds the Bench's own Stress case.
        if (request is InspectorRequest.Tunnel && !(_uiState.value.case?.id == request.caseId && _uiState.value.isStress)) {
            _effects.trySend(BenchEffect.OpenTunnel(request.caseId))
            return
        }
        _uiState.update {
            when (request) {
                is InspectorRequest.Debrief -> it.copy(lastSessionId = request.sessionId, inspector = InspectorTab.Debrief)
                is InspectorRequest.Capsule -> it.copy(lastCapsuleId = request.capsuleId, inspector = InspectorTab.Capsule)
                is InspectorRequest.Replay -> it.copy(inspector = InspectorTab.Trace)
                is InspectorRequest.Rulings -> it.copy(inspector = InspectorTab.Rulings)
                is InspectorRequest.Tunnel -> it.copy(inspector = InspectorTab.Tunnel)
            }
        }
        // A Detective evidence link on this Bench's own witness moves the Trace tab's playhead to its step, at once when
        // the witness's recording is on screen, else as soon as its load (in flight) completes.
        if (request is InspectorRequest.Replay && request.initialStep != null) {
            withOpen { o ->
                val probe = o.witnessProbe
                if (probe == null || o.tracedProbe == probe) o.trace.seek(request.initialStep) else o.pendingSeek = probe to request.initialStep
            }
        }
    }

    /** Whether the builder still holds the witness's probe (always true before a witness or without an open case). */
    private fun showsWitnessProbe(): Boolean {
        val o = open ?: return true
        val probe = o.witnessProbe ?: return true
        return o.editor.committed == probe
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    private inline fun withOpen(block: (OpenCase) -> Unit) {
        open?.let(block)
    }

    private fun idle(): Boolean = _uiState.value.busy == BenchBusy.Idle

    private fun haptic(kind: HapticKind) {
        // The ghost's drags read the real Gauge, but only the user's own gestures tick.
        if (hapticsEnabled && !ghost.isActive) _effects.trySend(BenchEffect.Haptic(kind))
    }

    private fun history(o: OpenCase): List<AttemptChipUi> = o.controller.attempts.map { a ->
        AttemptChipUi(a.ordinal, AttemptGrade.fromName(a.grade), a.proximity, isCurrent = a.ordinal == o.currentOrdinal)
    }

    companion object {
        /** How long the Reduction theatre shows each accepted frame. */
        const val REDUCTION_FRAME_MS = 220L

        /** Elements a generating brush draws when the current value is smaller. */
        const val DEFAULT_BRUSH_SIZE = 8

        fun platformName(): String = when (getPlatform()) {
            Platform.Android -> "android"
            Platform.Desktop -> "desktop"
        }

        /** A clean state for a new case that keeps the settings-derived fields. */
        internal fun fresh(current: BenchUiState, loading: Boolean) = BenchUiState(
            loading = loading,
            ghost = current.ghost,
            rigor = current.rigor,
            reduceMotion = current.reduceMotion,
        )

        internal fun header(case: CompiledCase, summary: CaseSummary?): CaseHeaderUi {
            val m = case.manifest
            return CaseHeaderUi(
                id = m.id,
                title = m.title,
                statement = m.statement,
                claim = m.claim,
                family = m.family,
                resilience = (summary?.resilience?.rating ?: m.resilience).roundToInt(),
                closed = summary?.isClosed == true,
            )
        }

        /** The lanes as shown; with a Lineage [lineagePair] only revisions `(S_i, S_i+1)` are visible. */
        internal fun lanes(case: CompiledCase, sources: Map<Int, VisibleSource>, stored: List<LaneInfo>, closed: Boolean, lineagePair: Int? = null): List<LaneUi> = case.lanes.map { lane ->
            val info = stored.firstOrNull { it.ordinal == lane.index }
            LaneUi(
                index = lane.index,
                label = lane.label,
                role = lane.role,
                sealed = lane.sealed,
                struck = info?.isStruck == true,
                visible = lineagePair == null || lane.index == lineagePair || lane.index == lineagePair + 1,
                lines = if (lane.sealed && !closed) emptyList() else sources[lane.index]?.lines.orEmpty(),
            )
        }

        internal fun List<ParamUi>.withProbe(probe: Probe): List<ParamUi> = mapIndexed { i, p -> probe.values.getOrNull(i)?.let { p.copy(value = it) } ?: p }

        /** [r] on the Gauge; its gate line is renumbered like the visible source by [displayLine] (lane, line). */
        internal fun BenchUiState.withReading(r: GaugeReading, displayLine: (Int, Int) -> Int?): BenchUiState = copy(
            gauge = GaugeUi(
                proximity = r.proximity,
                gateIndex = r.gateIndex,
                gateCount = r.gateCount,
                gateText = r.gateText,
                gateLane = r.gateLane,
                gateLine = r.gateLine?.let { line -> r.gateLane?.let { lane -> displayLine(lane, line) } ?: line },
                targetKind = r.targetKind,
                split = r.split,
                valid = r.valid,
                coarse = gauge.coarse,
            ),
            contractMessage = if (r.valid) null else r.gateText,
            outputs = r.outputs.map { OutputChipUi(it.lane, it.text, it.trapped, it.block) },
        )

        internal fun splitUi(case: CompiledCase, outcome: RunOutcome): SplitUi? {
            val split = outcome.split ?: return null
            val text = outcome.lanes.joinToString(" · ") { "${case.lanes[it.lane].label} ${it.valueText}" }
            return SplitUi(RunController.splitKindOf(split), text)
        }
    }
}
