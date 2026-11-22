package dev.counterproof.app.presentation.screens.replay

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.presentation.components.common.VisibleSource
import dev.counterproof.app.presentation.components.replay.TraceAction
import dev.counterproof.app.presentation.screens.bench.LaneUi
import dev.counterproof.app.presentation.screens.bench.state.RunController
import dev.counterproof.app.presentation.screens.replay.state.TraceController
import dev.counterproof.app.presentation.screens.replay.state.TraceLaneSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import kotlin.time.TimeSource

/**
 * Trace Replay of witness [witnessId] (blueprint Section 7.1): loads the witness, compiles its case and records its
 * minimal probe forensically on [engineDispatcher]; the [TraceController] then owns seeking, the Slice, hovering,
 * forks and playback. A sealed lane of an open case keeps its source and locals hidden; its waveform still draws.
 * A non-null [initialStep] (a Detective evidence link) moves the playhead to that step once the trace is loaded.
 * [ReplayUiEvent.AskDetective] asks the shell to start the Detective on this witness ([ReplayEffect.AskDetective]).
 *
 * Closing Replay ([ReplayUiEvent.Back], or the ViewModel being cleared) logs `replay.viewed` once: scrubs (seeks and
 * steps), whether the split marker or the Slice was used, the distinct source lines the playhead showed, and the dwell.
 */
class ReplayViewModel(
    private val witnessId: String,
    private val witnesses: WitnessRepository,
    private val cases: CaseRepository,
    private val engine: BenchEngine,
    private val engineDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val initialStep: Long? = null,
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
    timeSource: TimeSource = TimeSource.Monotonic,
) : ViewModel() {
    private val openedMark = timeSource.markNow()
    private var stepsScrubbed = 0
    private var jumpedToSplit = false
    private var sliceUsed = false
    private val linesInspected = HashSet<Pair<Int, Int>>()
    private var viewLogged = false
    private var caseId: String? = null
    private var sessionId: String? = null
    private val _uiState = MutableStateFlow(ReplayUiState())
    val uiState: StateFlow<ReplayUiState> = _uiState.asStateFlow()

    private val _effects = Channel<ReplayEffect>(Channel.BUFFERED)
    val effects: Flow<ReplayEffect> = _effects.receiveAsFlow()

    private val trace = TraceController(engine, engineDispatcher, viewModelScope)

    init {
        viewModelScope.launch {
            trace.trace.collect { t ->
                t?.let { tr -> tr.playheadLine(tr.selectedLane)?.let { line -> linesInspected += tr.selectedLane to line } }
                _uiState.update { it.copy(trace = t) }
            }
        }
        viewModelScope.launch { load() }
    }

    fun onUiEvent(event: ReplayUiEvent) {
        val action: TraceAction = when (event) {
            is ReplayUiEvent.Seek -> TraceAction.Seek(event.step)
            is ReplayUiEvent.StepBy -> TraceAction.StepBy(event.delta)
            ReplayUiEvent.JumpToSplit -> TraceAction.JumpToSplit
            ReplayUiEvent.ToggleSlice -> TraceAction.ToggleSlice
            ReplayUiEvent.TogglePlay -> TraceAction.TogglePlay
            ReplayUiEvent.CycleSpeed -> TraceAction.CycleSpeed
            is ReplayUiEvent.SelectLane -> TraceAction.SelectLane(event.index)
            is ReplayUiEvent.HoverVar -> TraceAction.HoverVar(event.name)
            is ReplayUiEvent.Fork -> TraceAction.Fork(event.lane, event.slot, event.name, event.newValue)
            ReplayUiEvent.ClearFork -> TraceAction.ClearFork
            ReplayUiEvent.AskDetective -> return askDetective()
            ReplayUiEvent.Back -> return logViewed() // navigation is the screen's
        }
        when (action) {
            is TraceAction.Seek, is TraceAction.StepBy -> stepsScrubbed++
            TraceAction.JumpToSplit -> jumpedToSplit = true
            TraceAction.ToggleSlice -> sliceUsed = true
            else -> Unit
        }
        trace.handle(action)
    }

    override fun onCleared() {
        logViewed()
        super.onCleared()
    }

    /** `replay.viewed`, at most once per Replay. */
    private fun logViewed() {
        if (viewLogged) return
        viewLogged = true
        telemetry.log(TelemetryEvents.REPLAY_VIEWED, sessionId = sessionId, caseId = caseId) {
            put("stepsScrubbed", stepsScrubbed)
            put("jumpedToSplit", jumpedToSplit)
            put("sliceUsed", sliceUsed)
            put("linesInspected", linesInspected.size)
            put("dwellMs", openedMark.elapsedNow().inWholeMilliseconds)
        }
    }

    private fun askDetective() {
        val state = _uiState.value
        val caseId = state.caseId ?: return
        if (!state.canAskDetective) return
        _effects.trySend(ReplayEffect.AskDetective(caseId, witnessId))
    }

    private suspend fun load() {
        val witness = witnesses.get(witnessId).getOrNull()
        if (witness == null) {
            fail("Witness $witnessId was not found.")
            return
        }
        val spec = cases.loadSpec(witness.caseId).getOrNull()
        if (spec == null) {
            fail("Case ${witness.caseId} is not installed.")
            return
        }
        caseId = witness.caseId
        sessionId = witness.sessionId
        val summary = cases.getCase(witness.caseId).getOrNull()
        val stored = cases.getLanes(witness.caseId).getOrNull().orEmpty()
        val compiled = when (val r = withContext(engineDispatcher) { engine.compile(spec) }) {
            is CompileOutcome.Success -> r.case

            is CompileOutcome.Failure -> {
                fail("Case ${witness.caseId} does not compile.")
                return
            }
        }
        val closed = summary?.isClosed == true
        val run = withContext(engineDispatcher) { engine.record(compiled, witness.minimalProbe) }
        // `//@target` directives never reach the screen (blueprint Section 6.2); lines are renumbered without them.
        val sources = compiled.lanes.map { lane -> VisibleSource.of(spec.laneSources[lane.index]) }
        val laneSpecs = compiled.lanes.map { lane ->
            val info = stored.firstOrNull { it.ordinal == lane.index }
            TraceLaneSpec(lane.index, lane.label, sealed = lane.sealed && !closed, struck = info?.isStruck == true, source = sources[lane.index])
        }
        val lanes = compiled.lanes.map { lane ->
            val info = stored.firstOrNull { it.ordinal == lane.index }
            val hidden = lane.sealed && !closed
            val source = sources[lane.index]
            LaneUi(
                index = lane.index,
                label = lane.label,
                role = lane.role,
                sealed = lane.sealed,
                struck = info?.isStruck == true,
                lines = if (hidden) emptyList() else source.lines,
                lineHeat = if (hidden) emptyList() else source.remapHeat(run.lane(lane.index)?.lineHeat.orEmpty()),
            )
        }
        val model = trace.load(run, laneSpecs)
        _uiState.update {
            it.copy(
                loading = false,
                error = if (model == null) "The witness is Out of Contract; there is nothing to replay." else null,
                caseId = compiled.id,
                witnessId = witness.id,
                title = compiled.manifest.title,
                statement = compiled.manifest.statement,
                witnessText = RunController.probeText(witness.minimalProbe),
                minimal = witness.isMinimal,
                splitText = witness.splitText,
                lanes = lanes,
            )
        }
        if (model != null && initialStep != null) trace.seek(initialStep)
    }

    private fun fail(message: String) {
        _uiState.update { it.copy(loading = false, error = message) }
    }
}
