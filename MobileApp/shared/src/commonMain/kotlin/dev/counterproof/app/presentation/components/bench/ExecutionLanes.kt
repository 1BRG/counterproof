package dev.counterproof.app.presentation.components.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.slice.Slice
import dev.counterproof.app.presentation.components.replay.SliceUi
import dev.counterproof.app.presentation.components.replay.TraceLaneUi
import dev.counterproof.app.presentation.screens.bench.SplitUi
import dev.counterproof.app.presentation.screens.replay.ReplayPreviewData
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * The Execution lanes (blueprint Section 7.2): one [BenchTokens.LaneHeight] track per lane on a shared step axis
 * `0..maxSteps`, where a step's height encodes its source line, so a run draws as a waveform and loops as a sawtooth.
 * A What-If fork (a [TraceLaneUi.isFork] track) draws dashed below the lanes.
 *
 * - Each track is decimated once per width into per-column segments (the line range of the column's steps plus a
 *   step to its last line) in the cache block, then drawn with one `drawRawPoints` call per alpha; with the Slice on,
 *   columns outside the lane's slice draw at 25%.
 * - The playhead ([playhead], read in the draw phase only) crosses every track; a state divergence ([SplitUi.step])
 *   draws a [BenchTokens.Signal] line with its flag. Each track ends in an output chip.
 * - Tap or drag seeks ([onSeek]); repeated requests for the same step are dropped.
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
) {
    val measurer = rememberTextMeasurer()
    val chipStyle = MonoType.caption.copy(color = BenchTokens.TextPrimary)
    val flagStyle = MonoType.caption.copy(color = BenchTokens.Signal)
    val labelStyle = MonoType.caption
    val seek by rememberUpdatedState(onSeek)
    val count = max(1, lanes.size)
    val height = FlagHeight + BenchTokens.LaneHeight * count + BenchTokens.LaneGap * (count - 1)
    val sliceOn = slice?.enabled == true

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .background(BenchTokens.Surface)
            .semantics {
                contentDescription = "Execution lanes"
                stateDescription = buildString {
                    append(lanes.count { !it.isFork }).append(if (lanes.count { !it.isFork } == 1) " lane" else " lanes")
                    if (lanes.any { it.isFork }) append(" + fork")
                    append(" · step ").append(playhead()).append(" of ").append(maxSteps)
                    split?.step?.let { append(" · split at step ").append(it) }
                    if (sliceOn) append(" · Slice on")
                }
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
                    val color = when {
                        lane.struck -> LaneColors.struck(lane.index)
                        else -> LaneColors.of(lane.index)
                    }
                    val dash = if (lane.isFork) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null
                    Track(
                        top = top,
                        full = full,
                        faint = faint,
                        fullPaint = linePaint(color, stroke, dash),
                        faintPaint = linePaint(color.copy(alpha = color.alpha * FAINT_ALPHA), stroke, dash),
                        chipColor = color.copy(alpha = 0.22f),
                        chip = measurer.measure(
                            lane.output.let { if (lane.isTrap && !it.startsWith("trap")) "trap $it" else it },
                            chipStyle,
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 1,
                            constraints = Constraints(maxWidth = (chipW - 8.dp.toPx()).toInt().coerceAtLeast(1)),
                        ),
                        label = measurer.measure(
                            lane.label,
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
                val radius = CornerRadius(4.dp.toPx())
                val signalW = 2.dp.toPx()
                val labelX = 4.dp.toPx()
                val strikeW = 1.dp.toPx()

                onDrawBehind {
                    for (i in tracks.indices) {
                        val t = tracks[i]
                        drawRect(BenchTokens.SurfaceRaised, topLeft = Offset(0f, t.top), size = Size(plotW, laneH))
                        drawText(t.label, topLeft = Offset(labelX, t.top + 1f), alpha = 0.7f)
                        drawIntoCanvas { canvas ->
                            if (t.faint.isNotEmpty()) canvas.drawRawPoints(PointMode.Lines, t.faint, t.faintPaint)
                            if (t.full.isNotEmpty()) canvas.drawRawPoints(PointMode.Lines, t.full, t.fullPaint)
                        }
                        if (t.struck) drawLine(t.strikeColor, Offset(0f, t.top + laneH / 2), Offset(plotW, t.top + laneH / 2), strokeWidth = strikeW)
                        drawRoundRect(t.chipColor, topLeft = Offset(chipX, t.top), size = Size(chipW, laneH), cornerRadius = radius)
                        drawText(t.chip, topLeft = Offset(chipX + labelX, t.top + (laneH - t.chip.size.height) / 2))
                    }
                    if (splitX != null) {
                        drawLine(BenchTokens.Signal, Offset(splitX, 0f), Offset(splitX, bottom), strokeWidth = signalW)
                        if (flag != null) drawText(flag, topLeft = Offset(flagX, 0f))
                    }
                    val p = playhead().coerceIn(0, steps)
                    val x = p.toFloat() / steps * plotW
                    drawLine(BenchTokens.TextPrimary, Offset(x, flagH * 0.5f), Offset(x, bottom), strokeWidth = stroke)
                }
            },
    )
}

private val FlagHeight: Dp = 16.dp
private val ChipWidth: Dp = 88.dp
private val ChipGap: Dp = 6.dp
private const val FAINT_ALPHA = 0.25f

private class Track(
    val top: Float,
    val full: FloatArray,
    val faint: FloatArray,
    val fullPaint: Paint,
    val faintPaint: Paint,
    val chipColor: Color,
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
    AppTheme(isDarkMode = true) {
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
