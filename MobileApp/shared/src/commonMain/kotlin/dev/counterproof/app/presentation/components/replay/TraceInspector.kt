package dev.counterproof.app.presentation.components.replay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.counterproof.app.presentation.audio.LocalStudioSound
import dev.counterproof.app.presentation.components.bench.ExecutionLanes
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.tourAnchor

/**
 * The Trace inspector shared by the Bench and the Replay screen: [ExecutionLanes], optionally the [TraceTimeline]
 * ([showTimeline] is false where the timeline docks elsewhere), the [SliceOverlay] and the [WatchPane]. [visibleLanes]
 * (null = all) hides lanes the Bench has toggled off; the fork's track always shows. [laneLabel] names each track
 * (the screens pass their `Buggy Code` / `Expected` display names).
 */
@Composable
fun TraceInspector(
    trace: TraceUi,
    onAction: (TraceAction) -> Unit,
    modifier: Modifier = Modifier,
    visibleLanes: Set<Int>? = null,
    showTimeline: Boolean = true,
    laneLabel: (TraceLaneUi) -> String = { it.label },
) {
    // Same list instance across playhead moves, so ExecutionLanes skips recomposition and keeps its decimation cache.
    val tracks = remember(trace.lanes, trace.fork, visibleLanes) {
        if (visibleLanes == null) trace.tracks else trace.tracks.filter { it.isFork || it.index in visibleLanes }
    }
    val playhead = rememberPlayhead(trace.playhead)
    TraceDivergenceCue(trace)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ExecutionLanes(
            lanes = tracks,
            playhead = playhead,
            maxSteps = trace.maxSteps,
            split = trace.split,
            slice = trace.slice,
            onSeek = { onAction(TraceAction.Seek(it)) },
            laneLabel = laneLabel,
            modifier = Modifier.tourAnchor(TourAnchorId.ReplayLanes),
        )
        if (showTimeline) TraceTimelineFor(trace, onAction, Modifier.tourAnchor(TourAnchorId.ReplayTimeline))
        SliceOverlay(trace.slice, trace.scrubbable, onToggle = { onAction(TraceAction.ToggleSlice) }, modifier = Modifier.tourAnchor(TourAnchorId.ReplaySlice))
        WatchPane(trace.watch, trace.hover, trace.fork, trace.forkError, onAction, modifier = Modifier.tourAnchor(TourAnchorId.ReplayWatch), lanes = visibleLanes)
    }
}

/** The [TraceTimeline] of [trace]: its split, Slice, hovered writes, fork step and transport. */
@Composable
fun TraceTimelineFor(trace: TraceUi, onAction: (TraceAction) -> Unit, modifier: Modifier = Modifier, showSliceToggle: Boolean = true) {
    TraceTimeline(
        maxSteps = trace.maxSteps,
        playhead = rememberPlayhead(trace.playhead),
        splitStep = trace.split?.step,
        slice = trace.slice,
        writeSteps = trace.hover?.writeSteps ?: StepList.Empty,
        forkStep = trace.fork?.step,
        playing = trace.playing,
        speed = trace.speed,
        onAction = onAction,
        modifier = modifier,
        showSliceToggle = showSliceToggle,
    )
}

/**
 * The divergence ping: plays once each time the playhead lands on the split's step (a jump, a seek or a step onto it),
 * never for ordinary playback steps, and not when a trace opens already parked there.
 */
@Composable
private fun TraceDivergenceCue(trace: TraceUi) {
    val sound = LocalStudioSound.current
    val splitStep = trace.split?.step
    val atSplit = splitStep != null && trace.playhead == splitStep
    val wasAtSplit = remember(splitStep) { booleanArrayOf(atSplit) }
    SideEffect {
        if (atSplit && !wasAtSplit[0]) sound.traceDivergence()
        wasAtSplit[0] = atSplit
    }
}
