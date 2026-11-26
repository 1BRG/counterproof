package dev.counterproof.app.presentation.components.replay

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.slice_toggle
import dev.counterproof.app.generated.resources.timeline_description
import dev.counterproof.app.generated.resources.timeline_state
import dev.counterproof.app.generated.resources.trace_cd_jump_split
import dev.counterproof.app.generated.resources.trace_cd_pause
import dev.counterproof.app.generated.resources.trace_cd_play
import dev.counterproof.app.generated.resources.trace_cd_slice
import dev.counterproof.app.generated.resources.trace_cd_speed
import dev.counterproof.app.generated.resources.trace_cd_step_back
import dev.counterproof.app.generated.resources.trace_cd_step_forward
import dev.counterproof.app.generated.resources.trace_jump_mismatch
import dev.counterproof.app.generated.resources.trace_pause
import dev.counterproof.app.generated.resources.trace_play
import dev.counterproof.app.generated.resources.trace_speed
import dev.counterproof.app.generated.resources.trace_step_back
import dev.counterproof.app.generated.resources.trace_step_forward
import dev.counterproof.app.presentation.screens.replay.ReplayPreviewData
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * The [BenchTokens.TimelineHeight] scrubber under the lanes (blueprint Section 7.2), with compact transport controls.
 *
 * Draws a 1-2-5 ruler over the visible window, the split flag, a density strip of the Slice's steps, write markers for
 * a hovered variable ([writeSteps]) and the fork step. Dragging seeks (only a changed step is sent, so the newest
 * request wins); a pinch or Ctrl + wheel zooms about the focal point; a double tap zooms to the split, or back out.
 * Transport: step -1 / +1, Play / Pause, speed (1x, 4x, 16x), Jump to split (`D`), Slice (`X`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TraceTimeline(
    maxSteps: Long,
    playhead: () -> Long,
    splitStep: Long?,
    slice: SliceUi?,
    writeSteps: StepList,
    forkStep: Long?,
    playing: Boolean,
    speed: Int,
    onAction: (TraceAction) -> Unit,
    modifier: Modifier = Modifier,
    showSliceToggle: Boolean = true,
) {
    val act by rememberUpdatedState(onAction)
    val transport: @Composable () -> Unit = {
        val stepBack = stringResource(Res.string.trace_cd_step_back)
        val stepForward = stringResource(Res.string.trace_cd_step_forward)
        val playCd = stringResource(if (playing) Res.string.trace_cd_pause else Res.string.trace_cd_play)
        val speedCd = stringResource(Res.string.trace_cd_speed, speed)
        val splitCd = stringResource(Res.string.trace_cd_jump_split)
        val sliceCd = stringResource(Res.string.trace_cd_slice)
        TransportPill(stringResource(Res.string.trace_step_back), stepBack, round = true) { act(TraceAction.StepBy(-1)) }
        TransportPill(stringResource(if (playing) Res.string.trace_pause else Res.string.trace_play), playCd, selected = playing, round = true) { act(TraceAction.TogglePlay) }
        TransportPill(stringResource(Res.string.trace_speed, speed), speedCd, selected = speed > 1, round = true) { act(TraceAction.CycleSpeed) }
        TransportPill(stringResource(Res.string.trace_step_forward), stepForward, round = true) { act(TraceAction.StepBy(1)) }
        TransportPill(stringResource(Res.string.trace_jump_mismatch), splitCd, enabled = splitStep != null) { act(TraceAction.JumpToSplit) }
        if (showSliceToggle) {
            TransportPill(stringResource(Res.string.slice_toggle), sliceCd, selected = slice?.enabled == true, enabled = slice != null, dot = CounterproofColors.rootCause) {
                act(TraceAction.ToggleSlice)
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= WIDE) {
            // Wide: the transport on the left, the scrubber filling the rest of the row.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                transport()
                Box(Modifier.weight(1f)) {
                    TimelineCanvas(maxSteps, playhead, splitStep, slice, writeSteps, forkStep, onSeek = { act(TraceAction.Seek(it)) })
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TimelineCanvas(maxSteps, playhead, splitStep, slice, writeSteps, forkStep, onSeek = { act(TraceAction.Seek(it)) })
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    transport()
                }
            }
        }
    }
}

/** At this width and up the transport and the scrubber share one row. */
private val WIDE = 640.dp

/** A borderless tonal transport control: a 32 dp circle for glyphs ([round]), a pill for words. */
@Composable
private fun TransportPill(
    label: String,
    description: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    round: Boolean = false,
    dot: Color? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .height(CounterproofTokens.PillHeightCompact)
            .then(if (round) Modifier.widthIn(min = CounterproofTokens.PillHeightCompact) else Modifier)
            .clip(CircleShape)
            .background(if (selected) CounterproofColors.bgHover else CounterproofColors.bgElevated)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                this.selected = selected
            }
            .padding(horizontal = if (round) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (selected) dot else dot.copy(alpha = 0.5f)))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            style = CounterproofTypography.uiCaption,
            color = if (enabled) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun TimelineCanvas(
    maxSteps: Long,
    playhead: () -> Long,
    splitStep: Long?,
    slice: SliceUi?,
    writeSteps: StepList,
    forkStep: Long?,
    onSeek: (Long) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val tickStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textMuted)
    val total = max(1L, maxSteps)
    // The zoom window lives here: it is view state, read in the cache block, so zooming redraws without recomposing.
    var start by remember(maxSteps) { mutableLongStateOf(0L) }
    var end by remember(maxSteps) { mutableLongStateOf(total) }
    val seek by rememberUpdatedState(onSeek)
    val split by rememberUpdatedState(splitStep)
    val description = stringResource(Res.string.timeline_description)
    // The step changes without recomposing (the playhead is read lazily), so it is filled in the semantics block.
    val stateTemplate = stringResource(Res.string.timeline_state, STEP_SLOT, TOTAL_SLOT)
    val head by rememberUpdatedState(playhead)

    fun zoom(factor: Float, focus: Float, width: Float) {
        val span = (end - start).coerceAtLeast(1)
        val newSpan = (span * factor).roundToLong().coerceIn(min(MIN_SPAN, total), total)
        val frac = (focus / width.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val focusStep = start + (frac * span).roundToLong()
        val s = (focusStep - (frac * newSpan).roundToLong()).coerceIn(0, total - newSpan)
        start = s
        end = s + newSpan
    }

    fun toggleSplitZoom() {
        if (start != 0L || end != total) {
            start = 0
            end = total
            return
        }
        val center = split ?: head()
        val half = max(MIN_SPAN / 2, total / 10)
        val s = (center - half).coerceIn(0, max(0, total - 2 * half))
        start = s
        end = min(total, s + 2 * half)
    }

    Box(
        Modifier
            .fillMaxWidth()
            .height(BenchTokens.TimelineHeight)
            .semantics {
                val current = playhead().coerceIn(0, maxSteps)
                contentDescription = description
                stateDescription = stateTemplate.replace(STEP_SLOT, current.toString()).replace(TOTAL_SLOT, maxSteps.toString())
                progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 0f..total.toFloat())
                setProgress { v ->
                    seek(v.roundToLong().coerceIn(0, maxSteps))
                    true
                }
            }
            .pointerInput(maxSteps) {
                var lastUp = 0L
                var lastUpX = 0f
                fun stepAt(x: Float): Long {
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    return (start + (x.coerceIn(0f, w) / w * (end - start))).roundToLong().coerceIn(0, maxSteps)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val doubleTap = down.uptimeMillis - lastUp < viewConfiguration.doubleTapTimeoutMillis &&
                        abs(down.position.x - lastUpX) < viewConfiguration.touchSlop * 3
                    if (doubleTap) {
                        lastUp = 0L
                        toggleSplitZoom()
                    } else {
                        seek(stepAt(down.position.x))
                    }
                    down.consume()
                    var last = -1L
                    var prevDistance = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            if (!doubleTap) {
                                lastUp = event.changes.firstOrNull()?.uptimeMillis ?: 0L
                                lastUpX = event.changes.firstOrNull()?.position?.x ?: 0f
                            }
                            break
                        }
                        if (pressed.size >= 2) {
                            val a = pressed[0].position
                            val b = pressed[1].position
                            val distance = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
                            if (prevDistance > 0f && distance > 0f) zoom(prevDistance / distance, (a.x + b.x) / 2, size.width.toFloat())
                            prevDistance = distance
                        } else if (!doubleTap) {
                            prevDistance = 0f
                            val s = stepAt(pressed[0].position.x)
                            if (s != last) {
                                last = s
                                seek(s)
                            }
                        }
                        pressed.forEach { it.consume() }
                    }
                }
            }
            .pointerInput(maxSteps) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != PointerEventType.Scroll) continue
                        val ctrl = event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed
                        val change = event.changes.firstOrNull() ?: continue
                        if (!ctrl || change.scrollDelta.y == 0f) continue
                        zoom(if (change.scrollDelta.y > 0f) 1.25f else 0.8f, change.position.x, size.width.toFloat())
                        change.consume()
                    }
                }
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                val s0 = start
                val span = (end - start).coerceAtLeast(1).toFloat()
                fun xOf(step: Long): Float = (step - s0) / span * w

                // Ruler: 1-2-5 spacing, about one labelled tick per 72 dp.
                val tick = niceTick(span.toDouble() / max(2f, w / 72.dp.toPx()))
                val firstTick = ((s0 + tick - 1) / tick) * tick
                // Primitive and array storage: the draw lambda reads them by index without boxing or iterators.
                val tickCount = if (firstTick > end) 0 else min(MAX_TICKS.toLong(), (end - firstTick) / tick + 1).toInt()
                val tickXs = FloatArray(tickCount) { xOf(firstTick + it * tick) }
                val tickLabels = Array<TextLayoutResult>(tickCount) { measurer.measure(groupDigits(firstTick + it * tick), tickStyle) }

                // Slice density: the share of in-slice steps per 2 px bucket of the window.
                val mask = slice?.masks?.get(slice.lane)
                val buckets = (w / 2.dp.toPx()).toInt().coerceAtLeast(1)
                val density = FloatArray(buckets)
                if (mask != null) {
                    for (b in 0 until buckets) {
                        val from = s0 + (b * span / buckets).toLong() + 1
                        val to = min(maxSteps, s0 + ((b + 1) * span / buckets).toLong())
                        var inSlice = 0
                        var all = 0
                        var s = from
                        while (s <= to) {
                            all++
                            if (mask.containsStep(s.toInt())) inSlice++
                            s++
                        }
                        density[b] = if (all == 0) 0f else inSlice.toFloat() / all
                    }
                }
                val bucketW = w / buckets
                val sliceAlpha = if (slice?.enabled == true) 1f else 0.4f

                val writes = writeSteps.steps
                val writeXs = FloatArray(writes.size)
                var nWrites = 0
                for (step in writes) if (step in s0..end) writeXs[nWrites++] = xOf(step)

                val labelTop = 0f
                val tickTop = 14.dp.toPx()
                val tickBottom = 20.dp.toPx()
                val stripTop = 22.dp.toPx()
                val stripH = 6.dp.toPx()
                val markTop = 32.dp.toPx()
                val one = 1.dp.toPx()
                val two = 2.dp.toPx()
                val splitX = splitStep?.takeIf { it in s0..end }?.let { xOf(it) }
                val forkX = forkStep?.takeIf { it in s0..end }?.let { xOf(it) }
                val forkColor = CounterproofColors.rootCause
                val sliceColor = CounterproofColors.rootCause
                val forkR = 3.dp.toPx()
                val knobR = 7.dp.toPx()
                val splitFlag = Size(8.dp.toPx(), 6.dp.toPx())
                // The scrubber: a 4 dp rounded track, filled in buggyAccent up to the playhead, with a warm-white knob.
                val trackY = h - knobR - one
                val trackH = 4.dp.toPx()
                val trackRadius = CornerRadius(trackH / 2f)

                onDrawBehind {
                    for (i in tickXs.indices) {
                        val x = tickXs[i]
                        drawLine(CounterproofColors.chartGrid, Offset(x, tickTop), Offset(x, tickBottom), strokeWidth = one)
                        val label = tickLabels[i]
                        drawText(label, topLeft = Offset((x + two).coerceAtMost(w - label.size.width), labelTop))
                    }
                    for (b in 0 until buckets) {
                        val d = density[b]
                        if (d > 0f) drawRect(sliceColor, Offset(b * bucketW, stripTop), Size(bucketW, stripH), alpha = sliceAlpha * (0.25f + 0.75f * d))
                    }
                    for (i in 0 until nWrites) {
                        drawLine(CounterproofColors.closenessCold, Offset(writeXs[i], markTop), Offset(writeXs[i], h - two), strokeWidth = two)
                    }
                    drawRoundRect(CounterproofColors.closenessTrack, Offset(0f, trackY - trackH / 2f), Size(w, trackH), trackRadius)
                    val p = head().coerceIn(0, maxSteps)
                    if (p in s0..end) {
                        drawRoundRect(CounterproofColors.buggyAccent, Offset(0f, trackY - trackH / 2f), Size(xOf(p).coerceAtLeast(trackH), trackH), trackRadius)
                    }
                    if (forkX != null) {
                        drawLine(forkColor, Offset(forkX, markTop), Offset(forkX, h), strokeWidth = two)
                        drawCircle(forkColor, radius = forkR, center = Offset(forkX, markTop))
                    }
                    if (splitX != null) {
                        drawLine(CounterproofColors.closenessHot, Offset(splitX, tickTop), Offset(splitX, h), strokeWidth = two)
                        drawRect(CounterproofColors.closenessHot, Offset(splitX, tickTop), splitFlag)
                    }
                    if (p in s0..end) {
                        drawCircle(CounterproofColors.textPrimary, radius = knobR, center = Offset(xOf(p), trackY))
                    }
                }
            },
    )
}

private const val STEP_SLOT = "\u0000step\u0000"
private const val TOTAL_SLOT = "\u0000total\u0000"

/** At most this many labelled ruler ticks. */
private const val MAX_TICKS = 64

/** Steps a timeline window never zooms below. */
private const val MIN_SPAN = 16L

/** The smallest 1, 2 or 5 times a power of ten that is at least [raw] (and at least 1). */
internal fun niceTick(raw: Double): Long {
    if (raw <= 1.0) return 1
    val magnitude = 10.0.pow(floor(log10(raw)))
    for (m in doubleArrayOf(1.0, 2.0, 5.0, 10.0)) {
        if (m * magnitude >= raw) return max(1L, (m * magnitude).roundToLong())
    }
    return max(1L, (10 * magnitude).roundToLong())
}

@Preview
@Composable
private fun TraceTimelinePreview() {
    val trace = ReplayPreviewData.trace
    CounterproofPreviewTheme {
        TraceTimeline(
            maxSteps = trace.maxSteps,
            playhead = { trace.playhead },
            splitStep = trace.split?.step,
            slice = trace.slice,
            writeSteps = StepList(longArrayOf(2, 4, 6)),
            forkStep = null,
            playing = false,
            speed = 1,
            onAction = {},
            modifier = Modifier.padding(8.dp),
        )
    }
}
