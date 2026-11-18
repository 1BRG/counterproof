package dev.counterproof.app.presentation.components.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Rigor over time (blueprint Section 7.2, F5): the rating as a crisp polyline with point markers over its shaded
 * `± RD` band, a subtle grid every 100 points and dashed thresholds for the bands in [thresholds] with compact labels.
 *
 * With no points it shows the starting `current` band (1500 ± 350 for a new player) and [emptyNote]; with one point a
 * flat band across the chart and that point in the middle.
 *
 * Every path, coordinate array, stroke and text layout is built in the `drawWithCache` block, keyed on size and
 * inputs; the draw lambda allocates nothing. When the history has more points than the chart has room for markers,
 * only the last marker is drawn. Semantics: "Rigor rating chart" with the current Rigor, RD, band and point count.
 */
@Composable
fun RatingChart(
    points: List<RatingPointUi>,
    current: RigorUi,
    modifier: Modifier = Modifier,
    thresholds: List<BandThresholdUi> = DefaultBandThresholds,
    emptyNote: String = "Complete a case to plot Rigor history",
    height: Dp = 180.dp,
) {
    val series = points.filter { it.rating.isFinite() && it.deviation.isFinite() }
    val measurer = rememberTextMeasurer()
    val labelStyle = MonoType.caption.copy(color = BenchTokens.TextMuted)
    val state = ratingChartStateDescription(current, series.size)
    // With no history, the band is the current rating's (a new player's 1500 ± 350).
    val bandSeries = series.ifEmpty { listOf(RatingPointUi(current.rating.toFloat(), current.deviation.toFloat())) }

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(10.dp)),
    ) {
        Spacer(
            Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = "Rigor rating chart"
                    stateDescription = state
                }
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val padX = 10.dp.toPx()
                    val padY = 12.dp.toPx()
                    val left = padX
                    val right = w - padX
                    val top = padY
                    val bottom = h - padY
                    val plotW = max(1f, right - left)
                    val plotH = max(1f, bottom - top)

                    val range = RatingChartMath.yRange(bandSeries)
                    val lo = range[0]
                    val hi = range[1]
                    fun yOf(rating: Float): Float = bottom - (rating.coerceIn(lo, hi) - lo) / (hi - lo) * plotH

                    // Grid every 100 rating points.
                    val firstGrid = ceil(lo / GRID_STEP) * GRID_STEP
                    val gridCount = max(0, floor((hi - firstGrid) / GRID_STEP).toInt() + 1)
                    val gridYs = FloatArray(gridCount) { i -> yOf(firstGrid + i * GRID_STEP) }

                    // Band thresholds within the range, with their labels measured once.
                    val visible = thresholds.filter { it.rating > lo && it.rating < hi }
                    val thresholdYs = FloatArray(visible.size) { i -> yOf(visible[i].rating.toFloat()) }
                    val labels: Array<TextLayoutResult> = Array(visible.size) { i -> measurer.measure("${visible[i].label} ${visible[i].rating}", labelStyle) }
                    val labelXs = FloatArray(visible.size) { i -> right - labels[i].size.width - 2.dp.toPx() }
                    val labelYs = FloatArray(visible.size) { i -> thresholdYs[i] - labels[i].size.height - 1.dp.toPx() }

                    // Point coordinates.
                    val n = series.size
                    val xs = FloatArray(n) { i -> if (n == 1) left + plotW / 2f else left + plotW * i / (n - 1) }
                    val ys = FloatArray(n) { i -> yOf(series[i].rating) }

                    // The ± RD band: across the whole width for 0 or 1 point, else along the series.
                    val band = Path()
                    if (bandSeries.size == 1) {
                        val p = bandSeries[0]
                        val upper = yOf(p.rating + p.deviation)
                        val lower = yOf(p.rating - p.deviation)
                        band.moveTo(left, upper)
                        band.lineTo(right, upper)
                        band.lineTo(right, lower)
                        band.lineTo(left, lower)
                        band.close()
                    } else {
                        for (i in 0 until n) {
                            val y = yOf(series[i].rating + series[i].deviation)
                            if (i == 0) band.moveTo(xs[i], y) else band.lineTo(xs[i], y)
                        }
                        for (i in n - 1 downTo 0) band.lineTo(xs[i], yOf(series[i].rating - series[i].deviation))
                        band.close()
                    }

                    val line = Path()
                    for (i in 0 until n) if (i == 0) line.moveTo(xs[i], ys[i]) else line.lineTo(xs[i], ys[i])

                    val markerR = 3.dp.toPx()
                    val lastR = 4.5f.dp.toPx()
                    val showMarkers = n <= plotW / (markerR * 4f)
                    val gridColor = BenchTokens.Grid
                    val bandColor = BenchTokens.GaugeFill.copy(alpha = 0.10f)
                    val bandEdge = BenchTokens.GaugeFill.copy(alpha = 0.22f)
                    val thresholdColor = BenchTokens.TextMuted.copy(alpha = 0.55f)
                    val lineColor = BenchTokens.TextPrimary
                    val markerFill = BenchTokens.SurfaceRaised
                    val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                    val hairline = 1.dp.toPx()
                    val edgeStroke = Stroke(width = hairline)
                    val lineStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val markerStroke = Stroke(width = 1.5f.dp.toPx())

                    onDrawBehind {
                        for (i in gridYs.indices) drawLine(gridColor, Offset(left, gridYs[i]), Offset(right, gridYs[i]), strokeWidth = hairline)
                        drawPath(band, bandColor)
                        drawPath(band, bandEdge, style = edgeStroke)
                        for (i in thresholdYs.indices) {
                            drawLine(thresholdColor, Offset(left, thresholdYs[i]), Offset(right, thresholdYs[i]), strokeWidth = hairline, pathEffect = dash)
                            drawText(labels[i], topLeft = Offset(labelXs[i], labelYs[i]))
                        }
                        if (n >= 2) drawPath(line, lineColor, style = lineStroke)
                        if (showMarkers) {
                            for (i in 0 until n - 1) {
                                drawCircle(markerFill, markerR, Offset(xs[i], ys[i]))
                                drawCircle(lineColor, markerR, Offset(xs[i], ys[i]), style = markerStroke)
                            }
                        }
                        if (n >= 1) drawCircle(lineColor, lastR, Offset(xs[n - 1], ys[n - 1]))
                    }
                },
        )
        if (series.isEmpty()) {
            MonoText(
                emptyNote,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
                style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
            )
        }
    }
}

/** "Rigor 1562?, RD 290, Auditor band, 3 points": the chart's state description. */
fun ratingChartStateDescription(current: RigorUi, points: Int): String = "Rigor ${current.text}, RD ${current.deviation}, ${current.band} band, " + if (points == 1) "1 point" else "$points points"

/** The chart's pure arithmetic, kept out of the draw code so it can be unit tested. */
internal object RatingChartMath {
    /** Minimum visible span of the y-axis, in rating points. */
    const val MIN_SPAN = 400f
    private const val PAD = 40f
    private const val ROUND = 100f

    /**
     * `[lo, hi]` covering every `rating ± deviation` of [points] with a little headroom, at least [MIN_SPAN] wide and
     * rounded out to hundreds. [points] must not be empty.
     */
    fun yRange(points: List<RatingPointUi>): FloatArray {
        var lo = Float.POSITIVE_INFINITY
        var hi = Float.NEGATIVE_INFINITY
        for (p in points) {
            val d = max(0f, p.deviation)
            lo = min(lo, p.rating - d)
            hi = max(hi, p.rating + d)
        }
        if (!lo.isFinite() || !hi.isFinite()) {
            lo = RigorUi.DEFAULT_RATING - RigorUi.DEFAULT_DEVIATION.toFloat()
            hi = RigorUi.DEFAULT_RATING + RigorUi.DEFAULT_DEVIATION.toFloat()
        }
        lo -= PAD
        hi += PAD
        if (hi - lo < MIN_SPAN) {
            val mid = (lo + hi) / 2f
            lo = mid - MIN_SPAN / 2f
            hi = mid + MIN_SPAN / 2f
        }
        return floatArrayOf(floor(lo / ROUND) * ROUND, ceil(hi / ROUND) * ROUND)
    }
}

private const val GRID_STEP = 100f

@Preview
@Composable
private fun RatingChartPreview() {
    AppTheme(isDarkMode = true) {
        Column(Modifier.background(BenchTokens.Surface).padding(8.dp)) {
            RatingChart(
                points = listOf(
                    RatingPointUi(1562f, 290f),
                    RatingPointUi(1611f, 251f),
                    RatingPointUi(1588f, 228f),
                    RatingPointUi(1650f, 205f),
                    RatingPointUi(1702f, 187f),
                ),
                current = RigorUi(1702, 187, provisional = true, band = "Auditor"),
            )
        }
    }
}

@Preview
@Composable
private fun RatingChartEmptyPreview() {
    AppTheme(isDarkMode = true) {
        Column(Modifier.background(BenchTokens.Surface).padding(8.dp)) {
            RatingChart(points = emptyList(), current = RigorUi.Default)
        }
    }
}
