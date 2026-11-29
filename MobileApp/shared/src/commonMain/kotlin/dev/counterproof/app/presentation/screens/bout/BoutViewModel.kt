package dev.counterproof.app.presentation.screens.bout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.BoutStep
import dev.counterproof.app.domain.model.BoutWinner
import dev.counterproof.app.domain.model.PreparedBout
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.usecase.ConcludeSessionUseCase
import dev.counterproof.app.domain.usecase.RunBoutUseCase
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.shrink.ShrinkFrame
import dev.counterproof.app.presentation.components.common.VisibleSource
import dev.counterproof.app.presentation.screens.bench.AttemptChipUi
import dev.counterproof.app.presentation.screens.bench.BenchBusy
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.BenchViewModel
import dev.counterproof.app.presentation.screens.bench.BenchViewModel.Companion.withProbe
import dev.counterproof.app.presentation.screens.bench.BenchViewModel.Companion.withReading
import dev.counterproof.app.presentation.screens.bench.BrushUi
import dev.counterproof.app.presentation.screens.bench.ParamUi
import dev.counterproof.app.presentation.screens.bench.RatingUi
import dev.counterproof.app.presentation.screens.bench.WitnessUi
import dev.counterproof.app.presentation.screens.bench.state.ProbeEditorState
import dev.counterproof.app.presentation.screens.bench.state.RunController
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/**
 * A turn-based match against a local bot (blueprint Sections 6.1 and 7.1, North Star Phase 5): the person probes
 * [caseId] on a Bench of their own, and the prober [proberId]'s session, computed up front by [RunBoutUseCase.prepare],
 * is revealed one step per turn.
 *
 * **Turns.** The match opens on the person's turn. Editing the input (`ProbeChanged`, `ProbeCommitted`, `BrushApplied`)
 * only moves the builder: dragging one bar or placing one node commits an edit, so none of those spend a turn. Only an
 * explicit `RunPressed` does: the person's input runs and, when it does not split the code, the bot answers with
 * exactly one step. Nothing is revealed on a timer.
 *
 * **No live closeness.** Unlike the solo Bench, the gauge is never read for an edited input: it shows the starting
 * input's reading, then the last Run's, and `gaugeStale` flags an input edited since. Otherwise a person could drag to
 * 100 % (the bug found) and beat the bot on their first Run.
 *
 * **Who wins.** A splitting run wins at once for the person; a bot step that splits wins for the bot. A bot past its
 * last step is out of ideas: the person may keep taking turns (a split still wins) or forfeit for a draw. A forfeit
 * reveals the prober's remaining steps: a loss when it splits, else a draw. A person's split is reduced (without the
 * theatre) and stored as the session's witness before the match is settled through [RunBoutUseCase.conclude], which
 * rates the session against the case and records the extra result against the prober.
 *
 * **Leaving.** Back during a live Bout with committed probes forfeits it; without a probe it simply leaves (nothing is
 * rated). The conclusion runs on [leaveScope] (the application scope) when given, so it completes after the screen is
 * gone; a ViewModel cleared mid-Bout forfeits the same way. A probe still running when the person forfeits, goes Back or
 * the ViewModel is cleared counts as committed: it always resolves (it is not cancelled), wins if it splits, and the
 * forfeit is settled right after it otherwise.
 */
class BoutViewModel(
    private val caseId: String,
    private val proberId: String,
    private val runBout: RunBoutUseCase,
    private val cases: CaseRepository,
    private val engine: BenchEngine,
    private val sessions: SessionRepository,
    private val witnesses: WitnessRepository,
    private val concludeSession: ConcludeSessionUseCase,
    private val settings: SettingsRepository,
    private val engineDispatcher: CoroutineDispatcher,
    private val leaveScope: CoroutineScope? = null,
    private val clock: () -> Long = ::nowEpochMillis,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val platform: String = BenchViewModel.platformName(),
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) : ViewModel() {
    private val _uiState = MutableStateFlow(BoutUiState())
    val uiState: StateFlow<BoutUiState> = _uiState.asStateFlow()

    private val _effects = Channel<BoutEffect>(Channel.BUFFERED)
    val effects: Flow<BoutEffect> = _effects.receiveAsFlow()

    // Main thread only.
    private var bout: PreparedBout? = null
    private var controller: RunController? = null
    private var editor: ProbeEditorState? = null
    private var sources: Map<Int, VisibleSource> = emptyMap()
    private var revealed = 0
    private var commitInFlight = false
    private var forfeitRequested = false
    private var currentOrdinal: Int? = null
    private var lastCommitAt = 0L
    private var settled = false

    /** Builder edits since the last commit (`probe.committed`'s `dragSamples`). */
    private var dragSamples = 0

    /** The preset last applied and the input it produced: a Run of that same input is credited to the preset. */
    private var lastBrush: Pair<String, Probe>? = null

    /** The input the gauge on screen was read for: the starting input, then each Run's. */
    private var gaugedProbe: Probe? = null

    init {
        viewModelScope.launch {
            settings.settings.filterNotNull().collect { s ->
                updateBench { it.copy(reduceMotion = s.reduceMotion, rigor = RatingUi(s.rigor.rating.roundToInt(), s.rigor.deviation.roundToInt())) }
            }
        }
        viewModelScope.launch { load() }
    }

    fun onUiEvent(event: BoutUiEvent) {
        when (event) {
            is BoutUiEvent.Bench -> onBench(event.event)

            BoutUiEvent.Forfeit -> forfeit()

            BoutUiEvent.OpenDebrief -> _uiState.value.sessionId?.takeIf { _uiState.value.canOpenDebrief }?.let { _effects.trySend(BoutEffect.OpenDebrief(it)) }

            BoutUiEvent.Back -> {
                if (_uiState.value.live && hasCommitted()) forfeit()
                _effects.trySend(BoutEffect.Close)
            }
        }
    }

    override fun onCleared() {
        // viewModelScope is already cancelled: only the application scope can still settle a Bout left mid-race.
        if (leaveScope != null && _uiState.value.live && hasCommitted()) forfeit()
        super.onCleared()
    }

    /** A probe was committed (a session is open) or is running now (its session opens when it is stored). */
    private fun hasCommitted(): Boolean = controller?.currentSessionId != null || commitInFlight

    // ── Loading ─────────────────────────────────────────────────────────────────

    private suspend fun load() {
        val seed = settings.current().sessionSeed
        val prepared = runBout.prepare(caseId, proberId, seed).getOrElse { e ->
            _uiState.update { it.copy(loading = false, error = "The match could not start: ${e.message ?: e::class.simpleName}") }
            return
        }
        val compiled = prepared.case
        val spec = cases.loadSpec(caseId).getOrNull()
        val summary = cases.getCase(caseId).getOrNull()
        val laneInfos = cases.getLanes(caseId).getOrNull().orEmpty()
        val run = RunController(
            engine = engine,
            case = compiled,
            sessions = sessions,
            witnesses = witnesses,
            concludeSession = concludeSession,
            sessionSeed = seed,
            platform = platform,
            engineDispatcher = engineDispatcher,
            clock = clock,
            timeSource = timeSource,
            telemetry = telemetry,
        )
        val edit = ProbeEditorState(run.initialProbe())
        sources = compiled.lanes.associate { lane -> lane.index to VisibleSource.of(spec?.laneSources?.getOrNull(lane.index).orEmpty()) }
        bout = prepared
        controller = run
        editor = edit
        lastCommitAt = clock()
        val closed = summary?.isClosed == true
        _uiState.update { s ->
            s.copy(
                loading = false,
                bench = s.bench.copy(
                    loading = false,
                    case = BenchViewModel.header(compiled, summary),
                    lanes = BenchViewModel.lanes(compiled, sources, laneInfos, closed = closed),
                    params = compiled.schema.params.mapIndexed { i, p ->
                        ParamUi(p.name, p.type, edit.probe.value.values[i], p.builderMax, run.brushes(i).map { b -> BrushUi(b.id, b.label) })
                    },
                ),
                opponent = BoutOpponentUi(
                    proberId = prepared.prober.id,
                    displayName = prepared.prober.displayName,
                    rigor = prepared.prober.rigor.rating.roundToInt(),
                    totalProbes = prepared.steps.size,
                    done = prepared.steps.isEmpty(),
                ),
            )
        }
        // One reading of the starting input (given, not chosen); after that only a Run reads the gauge.
        viewModelScope.launch {
            val start = edit.probe.value
            val reading = run.gauge(start)
            if (gaugedProbe == null) {
                gaugedProbe = start
                updateBench { it.withReading(reading, ::displayLine).copy(gaugeStale = edit.probe.value != start) }
            }
        }
    }

    /** Whether the builder has moved away from the input the gauge was read for. */
    private fun stale(e: ProbeEditorState): Boolean = gaugedProbe.let { it != null && it != e.probe.value }

    private fun displayLine(lane: Int, line: Int): Int? = (sources[lane] ?: VisibleSource.Identity).displayLine(line)

    // ── The prober's side ───────────────────────────────────────────────────────

    /**
     * The bot's turn, right after a person's run that did not split: reveals its next precomputed step. A split there
     * wins for the bot; past its last step it is out of ideas and only the person can still end the match by splitting.
     */
    private fun botTurn(prepared: PreparedBout) {
        val step = prepared.steps.getOrNull(revealed) ?: return
        showStep(step, prepared.steps.size)
        if (step.split) settle(BoutWinner.Prober)
    }

    private fun showStep(step: BoutStep, total: Int) {
        revealed = step.ordinal
        _uiState.update { s ->
            val o = s.opponent ?: return@update s
            s.copy(
                opponent = o.copy(
                    revealedProbes = step.ordinal,
                    bestProximity = max(o.bestProximity, if (step.split) 1f else step.proximity),
                    split = o.split || step.split,
                    done = step.ordinal >= total,
                    lastNote = step.note,
                ),
            )
        }
    }

    // ── The person's side ───────────────────────────────────────────────────────

    private fun onBench(event: BenchUiEvent) {
        val live = _uiState.value.live
        when (event) {
            is BenchUiEvent.ProbeChanged -> withEditor { e ->
                if (!live || bench.busy == BenchBusy.Reducing) return@withEditor
                e.edit(event.param, event.value)
                dragSamples++
                updateBench { it.copy(params = it.params.withProbe(e.probe.value), reduction = null, gaugeStale = stale(e)) }
            }

            // A builder gesture ended (one bar dragged, one node placed). Closeness is not read until Run, which is
            // also the only thing that spends a turn.
            BenchUiEvent.ProbeCommitted -> Unit

            // The only event that spends a turn: the person's run, then (unless it splits) one bot step.
            BenchUiEvent.RunPressed -> withEditor { e ->
                if (live && idle()) {
                    e.commit()
                    runCommit(viaBrush = lastBrush?.takeIf { it.second == e.committed }?.first)
                }
            }

            is BenchUiEvent.BrushApplied -> if (live) onBrush(event.param, event.brushId)

            // A bout offers no one-tap hint brush.
            is BenchUiEvent.HintRequested -> Unit

            is BenchUiEvent.ParamSelected -> updateBench { it.copy(selectedParam = event.index.coerceIn(0, max(0, it.params.size - 1))) }

            is BenchUiEvent.LaneSelected -> updateBench { it.copy(selectedLane = event.index.coerceIn(0, max(0, it.lanes.size - 1))) }

            is BenchUiEvent.LaneVisibilityToggled -> updateBench { s ->
                val lanes = s.lanes.map { if (it.index == event.index) it.copy(visible = !it.visible) else it }
                if (lanes.none { it.visible }) s else s.copy(lanes = lanes)
            }

            is BenchUiEvent.PanelSelected -> updateBench { it.copy(panel = event.panel) }

            is BenchUiEvent.InspectorSelected -> updateBench { it.copy(inspector = event.tab) }

            is BenchUiEvent.HistorySelected -> withEditor { e ->
                if (!live || !idle()) return@withEditor
                val attempt = controller?.attempts?.getOrNull(event.ordinal - 1) ?: return@withEditor
                currentOrdinal = event.ordinal
                e.set(attempt.probe)
                updateBench { it.copy(params = it.params.withProbe(attempt.probe), history = history(), reduction = null, gaugeStale = stale(e)) }
            }

            BenchUiEvent.Undo -> withEditor { e -> if (live && idle()) e.undo()?.let { p -> updateBench { it.copy(params = it.params.withProbe(p), canUndo = e.canUndo, canRedo = e.canRedo, gaugeStale = stale(e)) } } }

            BenchUiEvent.Redo -> withEditor { e -> if (live && idle()) e.redo()?.let { p -> updateBench { it.copy(params = it.params.withProbe(p), canUndo = e.canUndo, canRedo = e.canRedo, gaugeStale = stale(e)) } } }

            BenchUiEvent.RevealGate -> if (live) onReveal()

            is BenchUiEvent.OpenDebrief -> onUiEvent(BoutUiEvent.OpenDebrief)

            // Reduce, Seal, trace, fuzz, Tunnel, Lineage, capsule import and Abandon belong to the Bench, not a Bout.
            else -> Unit
        }
    }

    /** Fills the input from a preset without spending a turn; the next Run of that input is credited to the preset. */
    private fun onBrush(param: Int, brushId: String) = withEditor { e ->
        val run = controller ?: return@withEditor
        if (!idle()) return@withEditor
        val current = e.probe.value
        val spec = bench.params.getOrNull(param) ?: return@withEditor
        val target = max(RunController.elementsOf(current.values[param]), BenchViewModel.DEFAULT_BRUSH_SIZE)
        val size = spec.builderMax?.let { min(target, it) } ?: target
        val next = run.applyBrush(current, param, brushId, size) ?: return@withEditor
        e.set(next)
        lastBrush = brushId to next
        dragSamples++
        updateBench { it.copy(params = it.params.withProbe(next), selectedParam = param, reduction = null, gaugeStale = stale(e)) }
    }

    private fun onReveal() = withEditor { e ->
        val run = controller ?: return@withEditor
        val gauge = bench.gauge
        val lane = gauge.gateLane ?: return@withEditor
        if (bench.revealsLeft <= 0 || gauge.gateText != null) return@withEditor
        updateBench { it.copy(revealsLeft = it.revealsLeft - 1) }
        viewModelScope.launch {
            run.reveal(lane, gauge.gateIndex)
            // Re-read the input the gauge shows (the last Run's), never the edited one on the builder.
            val probe = gaugedProbe ?: return@launch
            val reading = run.gauge(probe)
            if (gaugedProbe == probe) updateBench { it.withReading(reading, ::displayLine).copy(gaugeStale = stale(e)) }
            _uiState.update { it.copy(sessionId = run.currentSessionId) }
        }
    }

    /** Runs the committed probe (the person's turn); the bot answers once it resolves without a split. */
    private fun runCommit(viaBrush: String?) {
        val run = controller ?: return
        val e = editor ?: return
        if (!idle() || !_uiState.value.live) return
        val probe = e.committed
        val now = clock()
        val think = (now - lastCommitAt).coerceAtLeast(0)
        lastCommitAt = now
        val drags = dragSamples
        dragSamples = 0
        lastBrush = null
        commitInFlight = true
        updateBench { it.copy(busy = BenchBusy.Running, canUndo = e.canUndo, canRedo = e.canRedo) }
        // A released probe always resolves, even once the screen is gone (Back, a cleared ViewModel): undispatched, so
        // it is past this point before a cancellation can land, and non-cancellable, so a forfeit asked meanwhile is
        // settled after it rather than leaving its session open.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { withContext(NonCancellable) { finishCommit(run, e, probe, viaBrush, think, drags) } }
    }

    /** Runs and stores the released [probe], then settles what it decides or hands the turn to the bot. */
    private suspend fun finishCommit(run: RunController, e: ProbeEditorState, probe: Probe, viaBrush: String?, think: Long, drags: Int) {
        val commit = try {
            run.commit(probe, viaBrush, think, drags)
        } finally {
            commitInFlight = false
        }
        val ordinal = commit.attempt.ordinal
        currentOrdinal = ordinal
        // The gauge now shows this Run, even when the builder has already moved on (then it is flagged stale).
        gaugedProbe = probe
        updateBench {
            it.withReading(commit.outcome.reading, ::displayLine).copy(
                gaugeStale = stale(e),
                busy = BenchBusy.Idle,
                history = history(),
                split = BenchViewModel.splitUi(run.case, commit.outcome),
            )
        }
        _uiState.update { it.copy(sessionId = run.currentSessionId) }
        when {
            settled -> Unit
            commit.outcome.split != null -> settle(BoutWinner.Human, humanSplit = ordinal)
            forfeitRequested -> forfeit()
            else -> bout?.let(::botTurn)
        }
    }

    // ── Ending ──────────────────────────────────────────────────────────────────

    /** Gives up: the prober's remaining steps are revealed and decide between a loss and a draw. */
    private fun forfeit() {
        val prepared = bout ?: return
        if (!_uiState.value.live) return
        // The probe in flight decides first (it wins if it splits); the forfeit is settled once it resolves.
        if (commitInFlight) {
            forfeitRequested = true
            return
        }
        prepared.steps.drop(revealed).forEach { showStep(it, prepared.steps.size) }
        _uiState.update { it.copy(forfeited = true) }
        settle(if (prepared.foundSplit) BoutWinner.Prober else BoutWinner.Draw)
    }

    /**
     * Ends the Bout for [winner] once: the person's split (ordinal [humanSplit]) is reduced and stored as the witness,
     * then [RunBoutUseCase.conclude] rates both results.
     */
    private fun settle(winner: BoutWinner, humanSplit: Int? = null) {
        if (settled) return
        val prepared = bout ?: return
        val run = controller ?: return
        settled = true
        val proberProbes = if (winner == BoutWinner.Human) revealed else prepared.steps.size.coerceAtLeast(revealed)
        _uiState.update { s -> s.copy(concluding = true, opponent = s.opponent?.copy(done = true)) }
        (leaveScope ?: viewModelScope).launch {
            if (humanSplit != null) storeWitness(run, humanSplit)
            val conclusion = runBout.conclude(prepared, run.currentSessionId, winner, proberProbes)
            val c = conclusion.getOrNull()
            _uiState.update { s ->
                s.copy(
                    concluding = false,
                    sessionId = run.currentSessionId,
                    result = BoutResultUi(
                        winner = winner,
                        humanProbes = c?.humanProbes ?: run.attempts.size,
                        proberProbes = proberProbes,
                        ratingBefore = c?.ratingBefore?.rating?.roundToInt(),
                        ratingAfter = c?.ratingAfter?.rating?.roundToInt(),
                    ),
                    bench = s.bench.copy(
                        case = s.bench.case?.let { h ->
                            val closedNow = c?.caseConclusion?.outcome == SessionOutcome.WITNESS
                            h.copy(closed = h.closed || closedNow, resilience = c?.caseConclusion?.resilienceAfter?.rating?.roundToInt() ?: h.resilience)
                        },
                        rigor = c?.ratingAfter?.let { RatingUi(it.rating.roundToInt(), it.deviation.roundToInt()) } ?: s.bench.rigor,
                    ),
                )
            }
            conclusion.exceptionOrNull()?.let { e -> _effects.trySend(BoutEffect.Message("Could not record the match: ${e.message}")) }
        }
    }

    /** Reduces the winning split without the theatre and stores it as the session's witness. */
    private suspend fun storeWitness(run: RunController, ordinal: Int) {
        val attempt = run.attempts.getOrNull(ordinal - 1) ?: return
        var last: ShrinkFrame? = null
        run.reduce(ordinal)?.collect { last = it }
        val final = last
        val witness = if (final != null) run.recordWitness(ordinal, final) else run.recordInterruptedWitness(ordinal, null) ?: return
        updateBench {
            it.copy(
                history = history(),
                witness = WitnessUi(
                    id = witness.id,
                    foundElements = attempt.elements,
                    minimalElements = ProbeSize.of(witness.minimalProbe).elements,
                    minimal = witness.isMinimal,
                    minimalText = RunController.probeText(witness.minimalProbe),
                ),
            )
        }
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    private val bench: BenchUiState get() = _uiState.value.bench

    private inline fun updateBench(block: (BenchUiState) -> BenchUiState) {
        _uiState.update { it.copy(bench = block(it.bench)) }
    }

    private inline fun withEditor(block: (ProbeEditorState) -> Unit) {
        editor?.let(block)
    }

    private fun idle(): Boolean = bench.busy == BenchBusy.Idle

    private fun history(): List<AttemptChipUi> = controller?.attempts.orEmpty().map { a ->
        AttemptChipUi(a.ordinal, AttemptGrade.fromName(a.grade), a.proximity, isCurrent = a.ordinal == currentOrdinal)
    }
}
