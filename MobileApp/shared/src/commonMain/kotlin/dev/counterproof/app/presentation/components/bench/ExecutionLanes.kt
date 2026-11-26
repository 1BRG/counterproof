package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.slice.Slice
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.trace_description
import dev.counterproof.app.generated.resources.trace_state_fork
import dev.counterproof.app.generated.resources.trace_state_mismatch
import dev.counterproof.app.generated.resources.trace_state_root_cause
import dev.counterproof.app.generated.resources.trace_state_run
import dev.counterproof.app.generated.resources.trace_state_runs
import dev.counterproof.app.generated.resources.trace_state_step
import dev.counterproof.app.presentation.components.replay.SliceUi
import dev.counterproof.app.presentation.components.replay.TraceLaneUi
import dev.counterproof.app.presentation.screens.bench.SplitUi
import dev.counterproof.app.presentation.screens.replay.ReplayPreviewData
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import dev.counterproof.app.presentation.theme.LaneColors
import org.jetbrains.compose.resources.stringResource
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * The execution waveforms of the Trace (blueprint Section 7.2): one [BenchTokens.LaneHeight] track per implementation
 * on a shared step axis `0..maxSteps`, where a step's height encodes its source line, so a run draws as a stepped
 * waveform and loops as a sawtooth. Buggy draws in `buggyAccent`, Expected in `expectedAccent`; a What-If fork (a
 * [TraceLaneUi.isFork] track) draws dashed in `rootCause` below them.
 *
 * - Each track is decimated once per width into per-column segments (the line range of the column's steps plus a
 *   step to its last line) in the cache block, then drawn with one `drawRawPoints` call per alpha; with Root Cause on,
 *   columns outside the implementation's slice draw at 25%.
 * - The playhead ([playhead], read in the draw phase only) crosses every track; the first mismatch ([SplitUi.step])
 *   draws a crisp line with its flag. Each track ends in an output pill (mono value on the side's tint).
 * - Tap or drag seeks ([onSeek]); repeated requests for the same step are dropped. [laneLabel] names each track.
 */
@Composable
fun ExecutionLanes(
    lanes: List<TraceLaneUi>,
    playhead: () -> Long,
    maxSteps: Long,
    split: SplitUi?,
    slice: SliceUi?,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    laneLabel: (TraceLaneUi) -> String = { it.label },
) {
    val measurer = rememberTextMeasurer()
    val chipStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textPrimary)
    val flagStyle = CounterproofTypography.uiCaption.copy(color = CounterproofColors.closenessHot)
    val labelStyle = CounterproofTypography.uiCaption.copy(color = CounterproofColors.textSecondary)
    val seek by rememberUpdatedState(onSeek)
    val count = max(1, lanes.size)
    val height = FlagHeight + BenchTokens.LaneHeight * count + BenchTokens.LaneGap * (count - 1)
    val sliceOn = slice?.enabled == true

    val description = stringResource(Res.string.trace_description)
    val runs = lanes.count { !it.isFork }
    val head = listOfNotNull(
        if (runs == 1) stringResource(Res.string.trace_state_run) else stringResource(Res.string.trace_state_runs, runs),
        if (lanes.any { it.isFork }) stringResource(Res.string.trace_state_fork) else null,
    ).joinToString(" ")
    // The step changes without recomposing (the playhead is read lazily), so its phrase is filled in the semantics block.
    val stepTemplate = stringResource(Res.string.trace_state_step, STEP_SLOT, TOTAL_SLOT)
    val tail = listOfNotNull(
        split?.step?.let { stringResource(Res.string.trace_state_mismatch, it) },
        if (sliceOn) stringResource(Res.string.trace_state_root_cause) else null,
    )
    val labels = remember(lanes, laneLabel) { lanes.map(laneLabel) }

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics {
                contentDescription = description
                val step = stepTemplate.replace(STEP_SLOT, playhead().toString()).replace(TOTAL_SLOT, maxSteps.toString())
                stateDescription = (listOf(head, step) + tail).joinToString(" · ")
            }
            .pointerInput(maxSteps) {
                val chip = ChipWidth.toPx() + ChipGap.toPx()
                fun stepAt(x: Float): Long {
                    val plot = (size.width - chip).coerceAtLeast(1f)
                    return (x.coerceIn(0f, plot) / plot * maxSteps).roundToLong().coerceIn(0, maxSteps)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var last = stepAt(down.position.x)
                    seek(last)
                    down.consume()
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val s = stepAt(change.position.x)
                        if (s != last) {
                            last = s
                            seek(s)
                        }
                        change.consume()
                    }
                }
            }
            .drawWithCache {
                val chipW = ChipWidth.toPx()
                val plotW = (size.width - chipW - ChipGap.toPx()).coerceAtLeast(1f)
                val flagH = FlagHeight.toPx()
                val laneH = BenchTokens.LaneHeight.toPx()
                val gap = BenchTokens.LaneGap.toPx()
                val pad = 3.dp.toPx()
                val stroke = 1.5.dp.toPx()
                val steps = max(1L, maxSteps)
                val cols = min(plotW.toLong(), steps).toInt().coerceAtLeast(1)

                // An array, walked by index in the draw lambda: iterating a List there allocates an Iterator per frame.
                val tracks = Array(lanes.size) { i ->
                    val lane = lanes[i]
                    val top = flagH + i * (laneH + gap)
                    val mask = if (sliceOn && !lane.isFork) slice?.masks?.get(lane.index) else null
                    val (full, faint) = decimate(lane, mask, sliceOn && !lane.isFork, cols, steps, plotW, top + pad, laneH - 2 * pad)
                    val base = traceColor(lane)
                    val color = if (lane.struck) base.copy(alpha = LaneColors.STRUCK_ALPHA) else base
                    val dash = if (lane.isFork) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null
                    Track(
                        top = top,
                        full = full,
                        faint = faint,
                        fullPaint = linePaint(color, stroke, dash),
                        faintPaint = linePaint(color.copy(alpha = color.alpha * FAINT_ALPHA), stroke, dash),
                        chipColor = traceTint(lane),
                        dotColor = color,
                        chip = measurer.measure(
                            lane.output.let { if (lane.isTrap && !it.startsWith("trap")) "trap $it" else it },
                            chipStyle,
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 1,
                            constraints = Constraints(maxWidth = (chipW - 16.dp.toPx()).toInt().coerceAtLeast(1)),
                        ),
                        label = measurer.measure(
                            labels.getOrElse(i) { lane.label },
                            labelStyle,
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 1,
                            constraints = Constraints(maxWidth = (plotW / 2).toInt().coerceAtLeast(1)),
                        ),
                        struck = lane.struck,
                        strikeColor = color,
                    )
                }
                val splitX = split?.step?.let { (it.toFloat() / steps * plotW).coerceIn(0f, plotW) }
                val flag: TextLayoutResult? = split?.step?.let {
                    measurer.measure(split.flag, flagStyle, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = plotW.toInt().coerceAtLeast(1)))
                }
                val flagX = if (splitX != null && flag != null) (splitX + 4.dp.toPx()).coerceAtMost(max(0f, plotW - flag.size.width)) else 0f
                val bottom = size.height
                val chipX = plotW + ChipGap.toPx()
                val radius = CornerRadius(laneH / 2f)
                val signalW = 1.5.dp.toPx()
                val labelX = 4.dp.toPx()
                val dotR = 3.dp.toPx()
                val labelTextX = labelX + dotR * 2 + 4.dp.toPx()
                val chipPad = 8.dp.toPx()
                val strikeW = 1.dp.toPx()

                onDrawBehind {
                    for (i in tracks.indices) {
                        val t = tracks[i]
                        drawLine(CounterproofColors.chartGrid, Offset(0f, t.top + laneH), Offset(plotW, t.top + laneH), strokeWidth = strikeW)
                        drawCircle(t.dotColor, radius = dotR, center = Offset(labelX + dotR, t.top + 1f + t.label.size.height / 2f))
                        drawText(t.label, topLeft = Offset(labelTextX, t.top + 1f))
                        drawIntoCanvas { canvas ->
                            if (t.faint.isNotEmpty()) canvas.drawRawPoints(PointMode.Lines, t.faint, t.faintPaint)
                            if (t.full.isNotEmpty()) canvas.drawRawPoints(PointMode.Lines, t.full, t.fullPaint)
                        }
                        if (t.struck) drawLine(t.strikeColor, Offset(0f, t.top + laneH / 2), Offset(plotW, t.top + laneH / 2), strokeWidth = strikeW)
                        drawRoundRect(t.chipColor, topLeft = Offset(chipX, t.top), size = Size(chipW, laneH), cornerRadius = radius)
                        drawText(t.chip, topLeft = Offset(chipX + chipPad, t.top + (laneH - t.chip.size.height) / 2))
                    }
                    if (splitX != null) {
                        drawLine(CounterproofColors.closenessHot, Offset(splitX, 0f), Offset(splitX, bottom), strokeWidth = signalW)
                        if (flag != null) drawText(flag, topLeft = Offset(flagX, 0f))
                    }
                    val p = playhead().coerceIn(0, steps)
                    val x = p.toFloat() / steps * plotW
                    drawLine(CounterproofColors.textPrimary, Offset(x, flagH * 0.5f), Offset(x, bottom), strokeWidth = stroke)
                }
            },
    )
}

private val FlagHeight: Dp = 16.dp
private val ChipWidth: Dp = 88.dp
private val ChipGap: Dp = 8.dp
private const val FAINT_ALPHA = 0.25f
private const val STEP_SLOT = "\u0000step\u0000"
private const val TOTAL_SLOT = "\u0000total\u0000"

/** Buggy (the first implementation) in blue, Expected in amber, a What-If fork in Root Cause violet, others by palette. */
internal fun traceColor(lane: TraceLaneUi): Color = when {
    lane.isFork -> CounterproofColors.rootCause
    lane.index == 0 -> CounterproofColors.buggyAccent
    lane.index == 1 -> CounterproofColors.expectedAccent
    else -> LaneColors.of(lane.index)
}

/** The translucent output-pill fill matching [traceColor]. */
internal fun traceTint(lane: TraceLaneUi): Color = when {
    lane.isFork -> CounterproofColors.rootCauseTint
    lane.index == 0 -> CounterproofColors.buggyTint
    lane.index == 1 -> CounterproofColors.expectedTint
    else -> LaneColors.of(lane.index).copy(alpha = 0.16f)
}

private class Track(
    val top: Float,
    val full: FloatArray,
    val faint: FloatArray,
    val fullPaint: Paint,
    val faintPaint: Paint,
    val chipColor: Color,
    val dotColor: Color,
    val chip: TextLayoutResult,
    val label: TextLayoutResult,
    val struck: Boolean,
    val strikeColor: Color,
)

private fun linePaint(color: Color, width: Float, dash: PathEffect?): Paint = Paint().apply {
    this.color = color
    strokeWidth = width
    strokeCap = StrokeCap.Round
    isAntiAlias = true
    pathEffect = dash
}

/**
 * Decimates [lane] into `PointMode.Lines` segments, two per column: a vertical one over the column's line range
 * (joined to the previous column's last line) and a horizontal one at its last line. Columns with a step in [mask]
 * (or every column when [sliced] is false) go to the first array, the rest to the second.
 */
internal fun decimate(
    lane: TraceLaneUi,
    mask: Slice?,
    sliced: Boolean,
    cols: Int,
    maxSteps: Long,
    plotW: Float,
    top: Float,
    height: Float,
): Pair<FloatArray, FloatArray> {
    val wave = lane.wave
    val n = wave.size.toLong()
    if (n == 0L) return FloatArray(0) to FloatArray(0)
    val full = FloatArray(cols * 8)
    val faint = if (sliced) FloatArray(cols * 8) else FloatArray(0)
    var nf = 0
    var nt = 0
    val span = (wave.maxLine - wave.minLine).toFloat()
    var prev = Float.NaN
    for (c in 0 until cols) {
        val first = c.toLong() * maxSteps / cols + 1
        val last = min((c + 1).toLong() * maxSteps / cols, n)
        if (first > last) {
            if (first > n) break
            continue
        }
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        var end = Float.NaN
        var inSlice = !sliced
        var s = first
        while (s <= last) {
            val line = wave.lineAt[(s - 1).toInt()]
            if (line > 0) {
                val y = if (span <= 0f) top + height / 2 else top + (line - wave.minLine) / span * height
                if (y < lo) lo = y
                if (y > hi) hi = y
                end = y
            }
            if (!inSlice && mask != null && mask.containsStep(s.toInt())) inSlice = true
            s++
        }
        if (end.isNaN()) continue
        if (!prev.isNaN()) {
            lo = min(lo, prev)
            hi = max(hi, prev)
        }
        val x0 = c * plotW / cols
        val x1 = (c + 1) * plotW / cols
        val target = if (inSlice) full else faint
        var k = if (inSlice) nf else nt
        target[k++] = x0
        target[k++] = lo
        target[k++] = x0
        target[k++] = hi
        target[k++] = x0
        target[k++] = end
        target[k++] = x1
        target[k++] = end
        if (inSlice) nf = k else nt = k
        prev = end
    }
    return full.copyOf(nf) to faint.copyOf(nt)
}

@Preview
@Composable
private fun ExecutionLanesPreview() {
    val trace = ReplayPreviewData.trace
    CounterproofPreviewTheme {
        ExecutionLanes(
            lanes = trace.tracks,
            playhead = { trace.playhead },
            maxSteps = trace.maxSteps,
            split = trace.split,
            slice = trace.slice,
            onSeek = {},
            modifier = Modifier.padding(8.dp),
        )
    }
}
