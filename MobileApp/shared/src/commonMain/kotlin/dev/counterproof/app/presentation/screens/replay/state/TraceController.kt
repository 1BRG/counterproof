package dev.counterproof.app.presentation.screens.replay.state

import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RecordedLane
import dev.counterproof.app.engine.run.RecordedRun
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.engine.slice.FirstDivergence
import dev.counterproof.app.engine.slice.ForkRequest
import dev.counterproof.app.engine.slice.InputRef
import dev.counterproof.app.engine.slice.Slice
import dev.counterproof.app.engine.slice.WatchRef
import dev.counterproof.app.engine.vm.trace.StepLog
import dev.counterproof.app.engine.vm.trace.StepSnapshot
import dev.counterproof.app.presentation.components.common.VisibleSource
import dev.counterproof.app.presentation.components.replay.ForkUi
import dev.counterproof.app.presentation.components.replay.ForkableType
import dev.counterproof.app.presentation.components.replay.HoverUi
import dev.counterproof.app.presentation.components.replay.HoverValueUi
import dev.counterproof.app.presentation.components.replay.LaneWave
import dev.counterproof.app.presentation.components.replay.SliceUi
import dev.counterproof.app.presentation.components.replay.StepList
import dev.counterproof.app.presentation.components.replay.TraceAction
import dev.counterproof.app.presentation.components.replay.TraceLaneUi
import dev.counterproof.app.presentation.components.replay.TraceUi
import dev.counterproof.app.presentation.components.replay.WatchLaneUi
import dev.counterproof.app.presentation.components.replay.WatchUi
import dev.counterproof.app.presentation.components.replay.WatchVarUi
import dev.counterproof.app.presentation.screens.bench.SplitUi
import dev.counterproof.app.presentation.screens.bench.state.RunController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * How a recorded lane is shown: its label, whether its locals stay hidden (sealed and the case still open), and its
 * [source] as displayed, so every line the trace reports is numbered like the visible (directive-free) source.
 */
data class TraceLaneSpec(
    val index: Int,
    val label: String,
    val sealed: Boolean,
    val struck: Boolean = false,
    val source: VisibleSource = VisibleSource.Identity,
)

/**
 * The Trace Replay state of one recorded run (blueprint Sections 4.4 and 7.2), shared by the Bench and the Replay
 * screen. Engine work (seeks, slices, forks, write markers) runs on [engineDispatcher]; [trace] is the UI model.
 *
 * - The playhead moves at once; the Watch at the playhead follows through a conflated request, so while scrubbing or
 *   playing only the newest step is seeked (`collectLatest`).
 * - Playback advances `speed` steps every [frameMillis] (30 steps a second at 1x) and pauses at the last step. A
 *   user seek, step or jump stops it (the scrubbed position wins), as do [pause], [load], [clear] and a fork.
 * - A seek result applies only while its recording is still on screen and the playhead still sits at its step, so a
 *   slow, older seek can never overwrite the Watch of a newer playhead or of the next recording.
 * - A [load] replaces everything, including a fork; results of work started for an older recording are dropped.
 */
class TraceController(
    private val engine: BenchEngine,
    private val engineDispatcher: CoroutineDispatcher,
    private val scope: CoroutineScope,
    private val frameMillis: Long = FRAME_MS,
) {
    private val _trace = MutableStateFlow<TraceUi?>(null)
    val trace: StateFlow<TraceUi?> = _trace.asStateFlow()

    /** The run on screen. Main thread only. */
    var recorded: RecordedRun? = null
        private set

    private var specs: List<TraceLaneSpec> = emptyList()
    private var baseMaxSteps = 0L
    private var playJob: Job? = null
    private var forkJob: Job? = null
    private var hoverJob: Job? = null
    private var generation = 0L

    private class SeekRequest(val generation: Long, val run: RecordedRun, val step: Long, val hover: String?)

    private val seeks = MutableStateFlow<SeekRequest?>(null)

    init {
        scope.launch {
            seeks.filterNotNull().collectLatest { r ->
                val (watch, hover) = withContext(engineDispatcher) { watchAt(r.run, r.step, r.hover) }
                if (recorded !== r.run) return@collectLatest
                _trace.update { t ->
                    if (t == null || t.playhead != r.step) {
                        t
                    } else {
                        t.copy(watch = watch, hover = t.hover?.takeIf { it.name == r.hover }?.copy(values = hover) ?: t.hover)
                    }
                }
            }
        }
    }

    /**
     * Shows [run]: tracks, split marker, the selected lane's Slice (off) and the Watch at the first divergence (else
     * at the last step). Returns the new model, or null for an Out of Contract run (nothing to replay).
     */
    suspend fun load(run: RecordedRun, lanes: List<TraceLaneSpec>, selectedLane: Int? = null): TraceUi? {
        stopPlayback()
        forkJob?.cancel()
        hoverJob?.cancel()
        if (!run.valid || run.lanes.isEmpty()) {
            clear()
            return null
        }
        val model = withContext(engineDispatcher) { build(run, lanes, selectedLane) }
        // A play pressed on the previous trace while this one was being built must not keep ticking.
        stopPlayback()
        recorded = run
        specs = lanes
        baseMaxSteps = model.maxSteps
        _trace.value = model
        requestSeek(model.playhead)
        return model
    }

    fun clear() {
        stopPlayback()
        forkJob?.cancel()
        hoverJob?.cancel()
        recorded = null
        specs = emptyList()
        _trace.value = null
    }

    fun handle(action: TraceAction) {
        when (action) {
            is TraceAction.Seek -> seek(action.step)
            is TraceAction.StepBy -> stepBy(action.delta)
            TraceAction.JumpToSplit -> jumpToSplit()
            TraceAction.ToggleSlice -> toggleSlice()
            TraceAction.TogglePlay -> togglePlay()
            TraceAction.CycleSpeed -> cycleSpeed()
            is TraceAction.SelectLane -> selectLane(action.index)
            is TraceAction.HoverVar -> hover(action.name)
            is TraceAction.Fork -> fork(action.lane, action.slot, action.name, action.newValue)
            TraceAction.ClearFork -> clearFork()
        }
    }

    /** A user seek (tap, drag, slider): stops playback, then moves the playhead. */
    fun seek(step: Long) {
        stopPlayback()
        moveTo(step)
    }

    fun stepBy(delta: Int) {
        val t = _trace.value ?: return
        stopPlayback()
        moveTo(t.playhead + delta)
    }

    fun jumpToSplit() {
        val step = _trace.value?.split?.step ?: return
        stopPlayback()
        moveTo(step)
    }

    /** Stops playback (a new probe is being committed or reduced; the trace on screen is about to be replaced). */
    fun pause() = stopPlayback()

    private fun moveTo(step: Long) {
        val t = _trace.value ?: return
        val s = step.coerceIn(0, t.maxSteps)
        if (s == t.playhead && t.watch != null) return
        _trace.value = t.copy(playhead = s)
        requestSeek(s)
    }

    fun toggleSlice() {
        _trace.update { t -> t?.slice?.let { t.copy(slice = it.copy(enabled = !it.enabled)) } ?: t }
    }

    fun cycleSpeed() {
        _trace.update { t -> t?.copy(speed = TraceUi.SPEEDS[(TraceUi.SPEEDS.indexOf(t.speed) + 1) % TraceUi.SPEEDS.size]) }
    }

    fun togglePlay() {
        val t = _trace.value ?: return
        if (t.playing) {
            stopPlayback()
            return
        }
        if (t.maxSteps <= 0) return
        if (t.playhead >= t.maxSteps) moveTo(0)
        _trace.update { it?.copy(playing = true) }
        playJob?.cancel()
        playJob = scope.launch {
            while (true) {
                delay(frameMillis)
                val cur = _trace.value ?: break
                if (!cur.playing) break
                val next = (cur.playhead + cur.speed).coerceAtMost(cur.maxSteps)
                moveTo(next)
                if (next >= cur.maxSteps) {
                    _trace.update { it?.copy(playing = false) }
                    break
                }
            }
        }
    }

    fun selectLane(index: Int) {
        val run = recorded ?: return
        val t = _trace.value ?: return
        if (run.lane(index) == null || t.selectedLane == index) return
        val slice = sliceOf(run, index, t.slice?.enabled == true, t.slice?.masks.orEmpty())
        _trace.value = t.copy(selectedLane = index, slice = slice ?: t.slice)
        t.hover?.let { hover(it.name, force = true) }
    }

    fun hover(name: String?, force: Boolean = false) {
        val run = recorded ?: return
        val t = _trace.value ?: return
        if (!force && t.hover?.name == name) return
        hoverJob?.cancel()
        if (name == null) {
            _trace.value = t.copy(hover = null)
            return
        }
        val lane = t.selectedLane
        _trace.value = t.copy(hover = HoverUi(name, emptyList()))
        hoverJob = scope.launch {
            val writes = withContext(engineDispatcher) {
                val l = run.lane(lane)
                if (l == null || specOf(lane)?.sealed == true) StepList.Empty else StepList(l.localWriteSteps(name))
            }
            if (recorded !== run) return@launch
            _trace.update { cur ->
                val h = cur?.hover
                if (h != null && h.name == name) cur.copy(hover = h.copy(writeSteps = writes)) else cur
            }
        }
        requestSeek(t.playhead)
    }

    fun fork(lane: Int, slot: Int, name: String, newValue: Long) {
        val run = recorded ?: return
        val t = _trace.value ?: return
        val recordedLane = run.lane(lane) ?: return
        if (!recordedLane.scrubbable || specOf(lane)?.sealed == true) return
        val step = t.playhead
        val type = t.watch?.lane(lane)?.locals?.firstOrNull { it.slot == slot && it.name == name }?.type ?: ForkableType.Long
        if (type == ForkableType.None) return
        stopPlayback()
        forkJob?.cancel()
        forkJob = scope.launch {
            val result = runCatching {
                withContext(engineDispatcher) {
                    val r = engine.fork(run, ForkRequest(lane, step, WatchRef.Local(slot, name), newValue))
                    r to waveOf(recordedLane, r.log)
                }
            }
            if (recorded !== run) return@launch
            result.onSuccess { (r, wave) ->
                val label = specOf(lane)?.label ?: "Lane ${lane + 1}"
                val track = TraceLaneUi(
                    index = lane,
                    label = "$label · $name = ${formatValue(type, newValue)}",
                    steps = r.run.steps,
                    wave = wave,
                    output = r.run.valueText,
                    isTrap = r.run.trapped,
                    isFork = true,
                )
                val fork = ForkUi(lane, step, name, formatValue(type, newValue), r.outcomeChanged, r.run.valueText, r.run.trapped, track)
                _trace.update { it?.copy(fork = fork, forkError = null, maxSteps = max(baseMaxSteps, r.run.steps)) }
            }.onFailure { e ->
                _trace.update { it?.copy(forkError = e.message ?: "The fork could not run") }
            }
        }
    }

    fun clearFork() {
        forkJob?.cancel()
        _trace.update { t -> t?.copy(fork = null, forkError = null, maxSteps = baseMaxSteps, playhead = t.playhead.coerceAtMost(baseMaxSteps)) }
        _trace.value?.let { requestSeek(it.playhead) }
    }

    private fun stopPlayback() {
        playJob?.cancel()
        playJob = null
        _trace.update { if (it?.playing == true) it.copy(playing = false) else it }
    }

    private fun requestSeek(step: Long) {
        val run = recorded ?: return
        seeks.value = SeekRequest(++generation, run, step, _trace.value?.hover?.name)
    }

    private fun specOf(lane: Int): TraceLaneSpec? = specs.firstOrNull { it.index == lane }

    // ── Engine reads (engine dispatcher) ────────────────────────────────────────

    private fun build(run: RecordedRun, lanes: List<TraceLaneSpec>, selectedLane: Int?): TraceUi {
        fun sourceOf(lane: Int) = lanes.firstOrNull { it.index == lane }?.source ?: VisibleSource.Identity
        fun isSealed(lane: Int) = lanes.firstOrNull { it.index == lane }?.sealed == true
        val tracks = run.lanes.map { l ->
            val spec = lanes.firstOrNull { it.index == l.lane }
            val source = sourceOf(l.lane)
            TraceLaneUi(
                index = l.lane,
                label = spec?.label ?: "Lane ${l.lane + 1}",
                steps = l.steps,
                wave = waveOf(l, l.log),
                output = l.run.valueText,
                isTrap = l.run.trapped,
                struck = spec?.struck == true,
                sealed = spec?.sealed == true,
                scrubbable = l.scrubbable,
                lineCounts = source.remapCounts(l.lineCounts),
                lineHeat = source.remapHeat(l.lineHeat),
            )
        }
        val maxSteps = run.lanes.maxOf { it.steps }
        val divergence = run.firstDivergence
        val split = divergence?.let { d ->
            SplitUi(
                kind = if (run.split is Split.State || run.split == null) SplitKind.STATE else RunController.splitKindOf(run.split),
                // A sealed lane of an open case never shows its source: its quoted statement is hidden, as for the Detective.
                text = displayDivergenceText(
                    FirstDivergence.hideStatements(d.what, hideA = isSealed(d.laneA), hideB = isSealed(d.laneB)),
                    d.laneA,
                    d.laneB,
                ) { lane, line -> sourceOf(lane).displayLine(line) },
                step = d.stepA,
                line = sourceOf(d.laneA).displayLine(d.line),
                laneA = d.laneA,
                laneB = d.laneB,
            )
        }
        val selected = selectedLane?.takeIf { run.lane(it) != null }
            ?: divergence?.laneA
            ?: lanes.firstOrNull { !it.sealed && run.lane(it.index) != null }?.index
            ?: run.lanes.first().lane
        val masks = run.lanes.mapNotNull { l -> l.defaultSlice?.let { l.lane to it } }.toMap()
        return TraceUi(
            lanes = tracks,
            maxSteps = maxSteps,
            playhead = divergence?.stepA ?: maxSteps,
            scrubbable = run.lanes.all { it.scrubbable },
            selectedLane = selected,
            split = split,
            slice = sliceOf(run, selected, enabled = false, masks = masks, source = sourceOf(selected)),
        )
    }

    private fun sliceOf(
        run: RecordedRun,
        lane: Int,
        enabled: Boolean,
        masks: Map<Int, Slice>,
        source: VisibleSource = specOf(lane)?.source ?: VisibleSource.Identity,
    ): SliceUi? {
        val l = run.lane(lane) ?: return null
        val s = l.defaultSlice ?: return null
        val params = run.case.schema.params
        val inputs = s.inputs.sortedWith(compareBy<InputRef> { it.param }.thenBy { it.index })
        return SliceUi(
            enabled = enabled,
            lane = lane,
            stepCount = s.stepCount,
            totalSteps = l.steps,
            lines = source.remapLines(s.lines),
            totalLines = source.remapCounts(l.lineCounts).count { it.value > 0 },
            inputs = inputs,
            inputLabels = inputs.map { inputLabel(it, params.getOrNull(it.param)?.name ?: "p${it.param}", params.getOrNull(it.param)?.type) },
            criterion = s.criterion,
            masks = masks,
        )
    }

    private fun watchAt(run: RecordedRun, step: Long, hover: String?): Pair<WatchUi, List<HoverValueUi>> {
        val snaps = run.lanes.map { it to it.seek(step) }
        val lanes = snaps.map { (l, snap) -> watchLane(l, snap, step) }
        // A value differs when two lanes that may show it hold different texts under one name.
        val byName = HashMap<String, MutableSet<String>>()
        for (w in lanes) for (v in w.locals) byName.getOrPut(v.name) { LinkedHashSet() } += v.value
        val marked = lanes.map { w -> w.copy(locals = w.locals.map { v -> if ((byName[v.name]?.size ?: 0) > 1) v.copy(differs = true) else v }) }
        val values = if (hover == null) {
            emptyList()
        } else {
            snaps.map { (l, snap) ->
                val spec = specOf(l.lane)
                val sealed = spec?.sealed == true
                HoverValueUi(l.lane, spec?.label ?: "Lane ${l.lane + 1}", if (sealed) null else snap?.inspect(hover), sealed)
            }
        }
        return WatchUi(marked) to values
    }

    private fun watchLane(l: RecordedLane, snap: StepSnapshot?, step: Long): WatchLaneUi {
        val spec = specOf(l.lane)
        val label = spec?.label ?: "Lane ${l.lane + 1}"
        val sealed = spec?.sealed == true
        if (snap == null) return WatchLaneUi(l.lane, label, step.coerceAtMost(l.steps), "", 0, sealed = sealed, scrubbable = false)
        val trap = snap.trap?.let { t -> t.message?.let { "${t.kind}: $it" } ?: t.kind.name }
        return WatchLaneUi(
            lane = l.lane,
            label = label,
            step = snap.step,
            functionName = snap.functionName,
            line = (spec?.source ?: VisibleSource.Identity).displayLine(snap.line) ?: 0,
            callStack = snap.callStack,
            returnValue = if (sealed) null else snap.returnValue,
            trap = trap,
            locals = if (sealed) {
                emptyList()
            } else {
                snap.locals.map { v -> WatchVarUi(v.name, v.slot, v.formatted, v.rawValue, forkableOf(v.type), v.written) }
            },
            writes = if (sealed) emptyList() else snap.writes.map { "${it.label} = ${it.formatted}" },
            sealed = sealed,
        )
    }

    companion object {
        /** One playback frame: 30 frames a second, `speed` steps each. */
        const val FRAME_MS = 33L

        fun forkableOf(type: KiteType): ForkableType = when (type) {
            KiteType.Int -> ForkableType.Int
            KiteType.Long -> ForkableType.Long
            KiteType.Boolean -> ForkableType.Boolean
            KiteType.Char -> ForkableType.Char
            else -> ForkableType.None
        }

        fun formatValue(type: ForkableType, value: Long): String = when (type) {
            ForkableType.Boolean -> (value != 0L).toString()
            ForkableType.Char -> "'${value.toInt().toChar()}'"
            ForkableType.Int -> value.toInt().toString()
            else -> value.toString()
        }

        /** `a[1]` for an element; the parameter's name for a scalar's value; `a.size` / `s.length` for a length. */
        fun inputLabel(ref: InputRef, name: String, type: ParamType?): String = when {
            !ref.isWhole -> "$name[${ref.index}]"
            type is ParamType.IntP || type is ParamType.LongP || type is ParamType.BoolP || type == null -> name
            type is ParamType.StrP -> "$name.length"
            else -> "$name.size"
        }

        private val DIVERGENCE_LINE = Regex("""lane (\d+) continued at line (\d+)|\(line (\d+)\)|line (\d+)""")

        /**
         * A first-divergence sentence ([dev.counterproof.app.engine.slice.FirstDivergence]) with every source line
         * renumbered through [displayLine]: `(line N)` names lane [laneA] then [laneB], `lane X continued at line N`
         * lane X, and any other `line N` lane [laneA]. A line with no display number keeps its original one.
         */
        fun displayDivergenceText(text: String, laneA: Int, laneB: Int, displayLine: (lane: Int, line: Int) -> Int?): String {
            var parenthesised = 0
            fun map(lane: Int, digits: String): String {
                val line = digits.toIntOrNull() ?: return digits
                return (displayLine(lane, line) ?: line).toString()
            }
            return DIVERGENCE_LINE.replace(text) { m ->
                val g = m.groupValues
                when {
                    g[1].isNotEmpty() -> {
                        val lane = g[1].toIntOrNull()
                        "lane ${g[1]} continued at line ${if (lane == null) g[2] else map(lane, g[2])}"
                    }

                    g[3].isNotEmpty() -> "(line ${map(if (parenthesised++ == 0) laneA else laneB, g[3])})"

                    else -> "line ${map(laneA, g[4])}"
                }
            }
        }

        /** The source line of every step of [log], read through [lane]'s chunk. */
        internal fun waveOf(lane: RecordedLane, log: StepLog): LaneWave {
            val sites = lane.chunk.sites
            val lines = IntArray(log.size) { i -> sites.getOrNull(log.siteAt[i])?.line ?: 0 }
            return LaneWave.of(lines)
        }
    }
}
