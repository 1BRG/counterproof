package dev.counterproof.app.presentation.components.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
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
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Rating over time (blueprint Section 7.2, F5), drawn borderless so it sits inside the Progress hero card: faint
 * `chartGrid` horizontal guides at the rating values of [thresholds] (1200 / 1500 / 1800) labelled outside the right
 * edge, the translucent `chartBand` ± RD confidence band, a crisp warm-white 2 dp polyline with point dots and a 2 dp
 * `buggyAccent` ring on the latest point.
 *
 * With no points it shows the starting band of [current] (1500 ± 350 for a new player) and [emptyNote]; with one point
 * a flat band across the chart and that point in the middle.
 *
 * Every path, coordinate array, stroke and text layout is built in the `drawWithCache` block, keyed on size and
 * inputs; the draw lambda allocates nothing. When the history has more points than the chart has room for dots, only
 * the latest point is drawn. Semantics: "Rating chart" with [ratingChartStateDescription].
 */
@Composable
fun RatingChart(
    points: List<RatingPointUi>,
    current: RigorUi,
    modifier: Modifier = Modifier,
    thresholds: List<BandThresholdUi> = DefaultBandThresholds,
    emptyNote: String = "Solve a puzzle to plot your rating history",
    height: Dp = 180.dp,
) {
    val series = points.filter { it.rating.isFinite() && it.deviation.isFinite() }
    val measurer = rememberTextMeasurer()
    val labelStyle = CounterproofTypography.uiCaption.copy(color = CounterproofColors.textMuted)
    val state = ratingChartStateDescription(current, series.size)
    // With no history, the band is the current rating's (a new player's 1500 ± 350).
    val bandSeries = series.ifEmpty { listOf(RatingPointUi(current.rating.toFloat(), current.deviation.toFloat())) }

    Box(
        modifier
            .fillMaxWidth()
            .height(height),
    ) {
        Spacer(
            Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = "Rating chart"
                    stateDescription = state
                }
                .drawWithCache {
                    val range = RatingChartMath.yRange(bandSeries)
                    val lo = range[0]
                    val hi = range[1]
                    // Guide labels: the threshold ratings inside the range, measured once, right of the plot.
                    val visible = thresholds.filter { it.rating > lo && it.rating < hi }
                    val labels: Array<TextLayoutResult> = Array(visible.size) { i -> measurer.measure(visible[i].rating.toString(), labelStyle) }
                    val labelGap = 12.dp.toPx()
                    val gutter = (labels.maxOfOrNull { it.size.width } ?: 0) + labelGap

                    val w = size.width
                    val h = size.height
                    val padY = 10.dp.toPx()
                    val left = 4.dp.toPx()
                    val right = max(left + 1f, w - gutter)
                    val top = padY
                    val bottom = h - padY
                    val plotW = max(1f, right - left)
                    val plotH = max(1f, bottom - top)
                    fun yOf(rating: Float): Float = bottom - (rating.coerceIn(lo, hi) - lo) / (hi - lo) * plotH

                    val guideYs = FloatArray(visible.size) { i -> yOf(visible[i].rating.toFloat()) }
                    val labelXs = FloatArray(visible.size) { right + labelGap }
                    val labelYs = FloatArray(visible.size) { i -> guideYs[i] - labels[i].size.height / 2f }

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

                    val dotR = 3.dp.toPx()
                    val ringR = 6.dp.toPx()
                    val showDots = n <= plotW / (dotR * 5f)
                    val gridColor = CounterproofColors.chartGrid
                    val bandColor = CounterproofColors.chartBand
                    val lineColor = CounterproofColors.textPrimary
                    val ringColor = CounterproofColors.buggyAccent
                    val hairline = 1.dp.toPx()
                    val lineStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val ringStroke = Stroke(width = 2.dp.toPx())

                    onDrawBehind {
                        for (i in guideYs.indices) {
                            drawLine(gridColor, Offset(left, guideYs[i]), Offset(right, guideYs[i]), strokeWidth = hairline)
                            drawText(labels[i], topLeft = Offset(labelXs[i], labelYs[i]))
                        }
                        drawPath(band, bandColor)
                        if (n >= 2) drawPath(line, lineColor, style = lineStroke)
                        if (showDots) {
                            for (i in 0 until n - 1) drawCircle(lineColor, dotR, Offset(xs[i], ys[i]))
                        }
                        if (n >= 1) {
                            drawCircle(lineColor, dotR, Offset(xs[n - 1], ys[n - 1]))
                            drawCircle(ringColor, ringR, Offset(xs[n - 1], ys[n - 1]), style = ringStroke)
                        }
                    }
                },
        )
        if (series.isEmpty()) {
            Text(
                emptyNote,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
                style = CounterproofTypography.uiBody,
                color = CounterproofColors.textSecondary,
            )
        }
    }
}

/** "Rating 1562, provisional, ±290, 3 points": the chart's state description (no trailing `?`). */
fun ratingChartStateDescription(current: RigorUi, points: Int): String = "Rating ${current.text}" + (if (current.provisional) ", provisional" else "") + ", ±${current.deviation}, " +
    if (points == 1) "1 point" else "$points points"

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

@Preview
@Composable
private fun RatingChartPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgSurface).padding(16.dp)) {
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
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgSurface).padding(16.dp)) {
            RatingChart(points = emptyList(), current = RigorUi.Default)
        }
    }
}
