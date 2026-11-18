package dev.counterproof.app.presentation.components.replay

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import dev.counterproof.app.engine.slice.InputRef
import dev.counterproof.app.engine.slice.Slice
import dev.counterproof.app.presentation.components.common.BenchKeyAction
import dev.counterproof.app.presentation.screens.bench.SplitUi

/**
 * One lane's waveform: the source line of every recorded step (`lineAt[step - 1]`), built once per recording.
 * Equality is identity on purpose: canvases key their caches on it and a playhead move never rebuilds it.
 */
class LaneWave(val lineAt: IntArray, val minLine: Int, val maxLine: Int) {
    val size: Int get() = lineAt.size

    companion object {
        val Empty = LaneWave(IntArray(0), 0, 0)

        fun of(lineAt: IntArray): LaneWave {
            if (lineAt.isEmpty()) return Empty
            var lo = Int.MAX_VALUE
            var hi = Int.MIN_VALUE
            for (l in lineAt) {
                if (l <= 0) continue
                if (l < lo) lo = l
                if (l > hi) hi = l
            }
            return if (lo > hi) LaneWave(lineAt, 0, 0) else LaneWave(lineAt, lo, hi)
        }
    }
}

/** Ascending steps (for example where a hovered variable is written). Identity equality, like [LaneWave]. */
class StepList(val steps: LongArray) {
    val size: Int get() = steps.size

    companion object {
        val Empty = StepList(LongArray(0))
    }
}

/** One track of [dev.counterproof.app.presentation.components.bench.ExecutionLanes]. */
data class TraceLaneUi(
    val index: Int,
    val label: String,
    val steps: Long,
    val wave: LaneWave,
    val output: String,
    val isTrap: Boolean,
    val struck: Boolean = false,
    /** Locals and source stay hidden (a sealed lane of an open case); the waveform is still drawn. */
    val sealed: Boolean = false,
    val scrubbable: Boolean = true,
    /** A What-If fork's continuation, drawn as an extra track below the lanes. */
    val isFork: Boolean = false,
    /** Executions per statement line and the same scaled to `0..1` (`lineHeat[line - 1]`). */
    val lineCounts: Map<Int, Int> = emptyMap(),
    val lineHeat: List<Float> = emptyList(),
)

/** The causal slice of [lane] (blueprint Section 4.4); [masks] holds every lane's default slice for the canvas. */
data class SliceUi(
    val enabled: Boolean,
    val lane: Int,
    val stepCount: Int,
    val totalSteps: Long,
    val lines: Set<Int>,
    val totalLines: Int,
    val inputs: List<InputRef>,
    val inputLabels: List<String>,
    val criterion: Int,
    val masks: Map<Int, Slice> = emptyMap(),
)

/** What a What-If fork can write to a local. */
enum class ForkableType { None, Int, Long, Boolean, Char }

data class WatchVarUi(
    val name: String,
    val slot: Int,
    val value: String,
    val raw: Long,
    val type: ForkableType,
    /** Stored by the statement at the playhead. */
    val written: Boolean,
    /** Another lane holds a different value under the same name at this step. */
    val differs: Boolean = false,
)

/** One lane's state at the playhead. [locals] is empty when [sealed] or not [scrubbable]. */
data class WatchLaneUi(
    val lane: Int,
    val label: String,
    val step: Long,
    val functionName: String,
    val line: Int,
    val callStack: List<String> = emptyList(),
    val returnValue: String? = null,
    val trap: String? = null,
    val locals: List<WatchVarUi> = emptyList(),
    val writes: List<String> = emptyList(),
    val sealed: Boolean = false,
    val scrubbable: Boolean = true,
)

data class WatchUi(val lanes: List<WatchLaneUi>) {
    fun lane(index: Int): WatchLaneUi? = lanes.firstOrNull { it.lane == index }
}

/** A hovered (desktop) or tapped (touch) variable: its value at the playhead in every lane and where it is written. */
data class HoverUi(val name: String, val values: List<HoverValueUi>, val writeSteps: StepList = StepList.Empty)

/** [value] is null when the lane has no such value here, [sealed] when the lane may not show it. */
data class HoverValueUi(val lane: Int, val label: String, val value: String?, val sealed: Boolean = false)

/** A What-If fork's result: [track] is drawn below the lanes. */
data class ForkUi(
    val lane: Int,
    val step: Long,
    val name: String,
    val newValue: String,
    val outcomeChanged: Boolean,
    val output: String,
    val isTrap: Boolean,
    val track: TraceLaneUi,
)

/**
 * A recorded run on screen (blueprint Section 7.1, Replay row): tracks, the playhead in `0..maxSteps`, the split marker,
 * the Slice, the Watch at the playhead, a hovered variable, a fork and the transport.
 */
data class TraceUi(
    val lanes: List<TraceLaneUi>,
    val maxSteps: Long,
    val playhead: Long,
    val scrubbable: Boolean,
    val selectedLane: Int,
    /** The first state divergence; [SplitUi.step] places the marker. */
    val split: SplitUi? = null,
    val slice: SliceUi? = null,
    val watch: WatchUi? = null,
    val hover: HoverUi? = null,
    val fork: ForkUi? = null,
    val forkError: String? = null,
    val playing: Boolean = false,
    val speed: Int = 1,
) {
    /** The lanes plus the fork's track, in drawing order. */
    val tracks: List<TraceLaneUi> get() = fork?.let { lanes + it.track } ?: lanes

    val sliceEnabled: Boolean get() = slice?.enabled == true

    fun lane(index: Int): TraceLaneUi? = lanes.firstOrNull { it.index == index }

    /** The source line of [lane] at the playhead. */
    fun playheadLine(lane: Int): Int? = watch?.lane(lane)?.line?.takeIf { it > 0 }

    companion object {
        val SPEEDS = listOf(1, 4, 16)
    }
}

/** Every user action on the trace components; each screen maps it to its own event type. */
sealed interface TraceAction {
    data class Seek(val step: Long) : TraceAction
    data class StepBy(val delta: Int) : TraceAction
    data object JumpToSplit : TraceAction
    data object ToggleSlice : TraceAction
    data object TogglePlay : TraceAction
    data object CycleSpeed : TraceAction
    data class SelectLane(val index: Int) : TraceAction
    data class HoverVar(val name: String?) : TraceAction
    data class Fork(val lane: Int, val slot: Int, val name: String, val newValue: Long) : TraceAction
    data object ClearFork : TraceAction
}

/**
 * The trace keys of the keyboard map (blueprint Section 1.3): Left / Right step (Shift for 10), J scrubs back 10,
 * K pauses, L plays (and speeds up while playing), Home / End, D jumps to the split, X toggles the Slice. Null when
 * [key] is not a trace key or does nothing in this state.
 */
fun traceActionFor(key: BenchKeyAction, trace: TraceUi): TraceAction? = when (key) {
    is BenchKeyAction.Step -> TraceAction.StepBy(key.by)
    BenchKeyAction.ScrubBack -> TraceAction.StepBy(-10)
    BenchKeyAction.Pause -> if (trace.playing) TraceAction.TogglePlay else null
    BenchKeyAction.ScrubForward -> if (trace.playing) TraceAction.CycleSpeed else TraceAction.TogglePlay
    BenchKeyAction.FirstStep -> TraceAction.Seek(0)
    BenchKeyAction.LastStep -> TraceAction.Seek(trace.maxSteps)
    BenchKeyAction.JumpToSplit -> if (trace.split?.step != null) TraceAction.JumpToSplit else null
    BenchKeyAction.ToggleSlice -> if (trace.slice != null) TraceAction.ToggleSlice else null
    else -> null
}

/**
 * A stable `() -> Long` over [value]: canvases read it in the draw phase only, so a playhead change redraws them
 * without recomposing (blueprint Section 7.2, rule 2).
 */
@Composable
fun rememberPlayhead(value: Long): () -> Long {
    val state = rememberUpdatedState(value)
    return remember(state) { { state.value } }
}

/** `1,204` style grouping, locale-free. */
internal fun groupDigits(n: Long): String {
    val s = kotlin.math.abs(n).toString()
    val sb = StringBuilder()
    for ((i, c) in s.withIndex()) {
        if (i > 0 && (s.length - i) % 3 == 0) sb.append(',')
        sb.append(c)
    }
    return if (n < 0) "-$sb" else sb.toString()
}
