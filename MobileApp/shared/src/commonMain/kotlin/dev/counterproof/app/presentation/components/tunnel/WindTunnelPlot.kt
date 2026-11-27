package dev.counterproof.app.presentation.components.tunnel

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.engine.tunnel.FitResult
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Test tag of the plot canvas. */
const val WIND_TUNNEL_PLOT_TAG = "wind-tunnel-plot"

/** How long a fitted curve takes to move to its new coefficients as a sweep streams in. */
const val FIT_ANIMATION_MS = 250

/**
 * The Stress Test plot (blueprint Section 7.2): steps against n on log-log axes, x in powers of two (ticks on the
 * axis) and y in step decades (subtle `chartGrid` horizontal gridlines), labels in JetBrains Mono.
 *
 * - **Budget.** The dashed coral budget line `budget.at(n)` across the x-range over a faint 5% tint; the first point
 *   of each series over budget (the breach) gets a 2 dp `textPrimary` ring.
 * - **Series.** Each visible `(lane, family)` series draws in [seriesColor] (hue) with its family's [TunnelMarker],
 *   plus its fitted curve `constant · g(n)` sampled at [TunnelPlotMath.CURVE_SAMPLES] positions. Points that trapped
 *   with a cost trap sit at the top edge as hollow markers labelled "step limit" / "stack limit" / "heap limit".
 * - **Guides.** Faint dashed `n`, `n log n` and `n²` lines through the first untrapped point of the selected series,
 *   labelled outside the right plot edge so they never cover a data point.
 * - **Streaming.** Points appear as they arrive; a changed fit animates from its previous coefficients (a new fit draws
 *   in from the left) over [FIT_ANIMATION_MS] with an [Animatable], and snaps with [reduceMotion].
 * - **Crosshair.** Hover (mouse move) or press / drag snaps to the nearest visible point within 24 dp, draws a
 *   crosshair and reports it through [onHoverPoint]; the mouse leaving clears it.
 * - **Legend.** Borderless pills under the plot toggle each series ([onToggleSeries]) and pick the guide series
 *   ([onSelectSeries]); each row is at least 48 dp tall.
 *
 * Every path, coordinate array, stroke and text layout is built in the `drawWithCache` block; the draw lambda reads only
 * the animation progress and the hovered point, and allocates nothing. Semantics: "Wind tunnel plot" with
 * [TunnelPlotMath.stateDescription].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WindTunnelPlot(
    series: List<TunnelSeriesUi>,
    budget: TunnelBudgetUi?,
    sizes: List<Int>,
    selectedSeriesKey: String?,
    onHoverPoint: (TunnelHoverUi?) -> Unit,
    modifier: Modifier = Modifier,
    onToggleSeries: (String) -> Unit = {},
    onSelectSeries: (String) -> Unit = {},
    reduceMotion: Boolean = false,
    plotHeight: Dp = 260.dp,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textMuted, fontSize = 10.5.sp)
    val trapStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textPrimary, fontSize = 10.5.sp)
    val shown = remember(series) { series.filter { it.visible && it.points.isNotEmpty() } }
    val guideSeries = shown.firstOrNull { it.key == selectedSeriesKey } ?: shown.firstOrNull()
    val description = remember(series, budget) { TunnelPlotMath.stateDescription(series, budget) }

    // The curve animation: `target` is what the curves move to, `from` what they move from.
    val fits = remember(series) { series.associate { it.key to it.fit } }
    val target = remember { mutableStateOf(fits) }
    val from = remember { mutableStateOf(fits) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(fits, reduceMotion) {
        if (fits == target.value) {
            if (reduceMotion) progress.snapTo(1f)
            return@LaunchedEffect
        }
        from.value = target.value
        target.value = fits
        if (reduceMotion) {
            progress.snapTo(1f)
        } else {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(FIT_ANIMATION_MS, easing = FastOutSlowInEasing))
        }
    }

    // The crosshair: which point is hovered (read in the draw phase only) and where the points are (written by the cache).
    val hover = remember { mutableStateOf<HoverKey?>(null) }
    val geometry = remember { PlotGeometry() }
    val latestShown by rememberUpdatedState(shown)
    val latestBudget by rememberUpdatedState(budget)
    val latestOnHover by rememberUpdatedState(onHoverPoint)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(plotHeight),
        ) {
            Spacer(
                Modifier
                    .matchParentSize()
                    .testTag(WIND_TUNNEL_PLOT_TAG)
                    .semantics {
                        contentDescription = "Wind tunnel plot"
                        stateDescription = description
                    }
                    .pointerInput(geometry) {
                        val radius = TOUCH_RADIUS.toPx()
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull() ?: continue
                                val mouse = change.type == PointerType.Mouse
                                when (event.type) {
                                    PointerEventType.Move, PointerEventType.Press -> {
                                        // Touch moves count only while pressed (a drag); the mouse hovers.
                                        if (event.type == PointerEventType.Move && !mouse && !change.pressed) continue
                                        val i = TunnelPlotMath.nearest(geometry.xs, geometry.ys, geometry.count, change.position.x, change.position.y, radius)
                                        val next = if (i >= 0) HoverKey(geometry.keys[i], geometry.ns[i]) else null
                                        // A drag that leaves every point keeps the last one; a press or a hover away clears.
                                        if (next == null && !mouse && event.type == PointerEventType.Move) continue
                                        if (next != hover.value) {
                                            hover.value = next
                                            latestOnHover(next?.let { resolve(it, latestShown, latestBudget) })
                                        }
                                    }

                                    PointerEventType.Exit -> if (mouse && hover.value != null) {
                                        hover.value = null
                                        latestOnHover(null)
                                    }
                                }
                            }
                        }
                    }
                    .drawWithCache {
                        buildPlot(
                            shown = shown,
                            budget = budget,
                            sizes = sizes,
                            guideSeries = guideSeries,
                            target = target.value,
                            from = from.value,
                            measurer = { text, trap -> measurer.measure(text, if (trap) trapStyle else labelStyle) },
                            geometry = geometry,
                            progress = { progress.value },
                            hover = { hover.value },
                        )
                    },
            )
            if (shown.isEmpty()) {
                Text(
                    if (series.isEmpty()) "Run a sweep to plot steps against n" else "Every series is hidden",
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
                    style = CounterproofTypography.uiBody,
                    color = CounterproofColors.textSecondary,
                )
            }
        }
        if (series.isNotEmpty()) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                series.forEach { s ->
                    LegendEntry(
                        series = s,
                        guide = guideSeries?.key == s.key,
                        onToggle = { onToggleSeries(s.key) },
                        onSelect = { onSelectSeries(s.key) },
                    )
                }
            }
        }
    }
}

/** The readout strip under the plot: the hovered point, or a hint. */
@Composable
fun TunnelHoverReadout(hovered: TunnelHoverUi?, modifier: Modifier = Modifier) {
    val text = hovered?.text ?: "Hover or tap a point for n, steps and the fit"
    Text(
        text,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CounterproofColors.bgElevated)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics {
                contentDescription = "Tunnel readout"
                stateDescription = text
            },
        style = if (hovered != null) CounterproofTypography.codeInline else CounterproofTypography.uiCaption,
        color = if (hovered != null) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
        maxLines = 2,
    )
}

/** One borderless legend pill (visibility) and its guide toggle, in a row at least 48 dp tall. */
@Composable
private fun LegendEntry(series: TunnelSeriesUi, guide: Boolean, onToggle: () -> Unit, onSelect: () -> Unit) {
    val color = seriesColor(series.hue)
    Row(Modifier.heightIn(min = CounterproofTokens.MinTouch), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .height(30.dp)
                .clip(CircleShape)
                .background(if (series.visible) CounterproofColors.bgElevated else CounterproofColors.bgSurface)
                .clickable(role = Role.Checkbox, onClick = onToggle)
                .semantics(mergeDescendants = true) {
                    contentDescription = "Series ${series.familyLabel}"
                    stateDescription = if (series.visible) "shown" else "hidden"
                }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MarkerGlyph(series.marker, if (series.visible) color else color.copy(alpha = 0.35f))
            Text(
                series.legendText + if (series.running) " …" else "",
                style = CounterproofTypography.uiCaption,
                color = if (series.visible) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
                maxLines = 1,
            )
        }
        Box(
            Modifier
                .size(CounterproofTokens.MinTouch)
                .clickable(role = Role.RadioButton, onClickLabel = "Draw guide lines through ${series.familyLabel}", onClick = onSelect)
                .semantics {
                    contentDescription = "Guide lines through ${series.familyLabel}"
                    stateDescription = if (guide) "selected" else "not selected"
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(if (guide) "◉" else "○", style = CounterproofTypography.uiCaption, color = if (guide) CounterproofColors.textPrimary else CounterproofColors.textMuted)
        }
    }
}

/** The colour of a plotted series by hue index: coral, blue, mint, amber, violet, periwinkle. */
fun seriesColor(hue: Int): Color = SERIES_COLORS[((hue % SERIES_COLORS.size) + SERIES_COLORS.size) % SERIES_COLORS.size]

private val SERIES_COLORS = listOf(
    CounterproofColors.closenessHot,
    CounterproofColors.buggyAccent,
    CounterproofColors.solved,
    CounterproofColors.warning,
    CounterproofColors.rootCause,
    CounterproofColors.closenessCold,
)

/** A 12 dp marker glyph for a legend chip. */
@Composable
private fun MarkerGlyph(marker: TunnelMarker, color: Color) {
    Spacer(
        Modifier.size(12.dp).drawWithCache {
            val r = size.minDimension / 2f * 0.85f
            val path = markerPath(marker, r)
            val stroke = Stroke(width = 1.5f.dp.toPx(), cap = StrokeCap.Round)
            val c = Offset(size.width / 2f, size.height / 2f)
            onDrawBehind {
                translate(c.x, c.y) {
                    if (marker.isLine) drawPath(path, color, style = stroke) else drawPath(path, color)
                }
            }
        },
    )
}

// ── Drawing ─────────────────────────────────────────────────────────────────

private val TOUCH_RADIUS = 24.dp

/** A hovered point, by series key and size (stable across re-layouts). */
private data class HoverKey(val seriesKey: String, val n: Int)

/** Where the plotted points are, written by the draw cache and read by the pointer handler. */
private class PlotGeometry {
    var count = 0
    var xs = FloatArray(0)
    var ys = FloatArray(0)
    var keys: Array<String> = emptyArray()
    var ns = IntArray(0)
}

private val TunnelMarker.isLine: Boolean get() = this == TunnelMarker.Cross || this == TunnelMarker.Plus

/** A marker of radius [r] centred on the origin. */
private fun markerPath(marker: TunnelMarker, r: Float): Path = Path().apply {
    when (marker) {
        TunnelMarker.Circle -> addOval(androidx.compose.ui.geometry.Rect(-r, -r, r, r))

        TunnelMarker.Square -> {
            val s = r * 0.85f
            addRect(androidx.compose.ui.geometry.Rect(-s, -s, s, s))
        }

        TunnelMarker.Diamond -> {
            moveTo(0f, -r * 1.15f)
            lineTo(r * 1.15f, 0f)
            lineTo(0f, r * 1.15f)
            lineTo(-r * 1.15f, 0f)
            close()
        }

        TunnelMarker.Triangle -> {
            moveTo(0f, -r * 1.15f)
            lineTo(r * 1.1f, r * 0.85f)
            lineTo(-r * 1.1f, r * 0.85f)
            close()
        }

        TunnelMarker.Cross -> {
            moveTo(-r, -r)
            lineTo(r, r)
            moveTo(r, -r)
            lineTo(-r, r)
        }

        TunnelMarker.Plus -> {
            moveTo(0f, -r * 1.15f)
            lineTo(0f, r * 1.15f)
            moveTo(-r * 1.15f, 0f)
            lineTo(r * 1.15f, 0f)
        }
    }
}

private fun resolve(key: HoverKey, shown: List<TunnelSeriesUi>, budget: TunnelBudgetUi?): TunnelHoverUi? {
    val s = shown.firstOrNull { it.key == key.seriesKey } ?: return null
    val p = s.points.firstOrNull { it.n == key.n } ?: return null
    return TunnelHoverUi.of(s, p, budget)
}

/**
 * Builds every path, array and text layout of the plot, publishes the point positions to [geometry] and returns the
 * allocation-free draw lambda.
 */
private fun CacheDrawScope.buildPlot(
    shown: List<TunnelSeriesUi>,
    budget: TunnelBudgetUi?,
    sizes: List<Int>,
    guideSeries: TunnelSeriesUi?,
    target: Map<String, FitResult?>,
    from: Map<String, FitResult?>,
    measurer: (String, Boolean) -> TextLayoutResult,
    geometry: PlotGeometry,
    progress: () -> Float,
    hover: () -> HoverKey?,
) = run {
    val w = size.width
    val h = size.height
    val left = 46.dp.toPx()
    // Guide labels sit outside the right plot edge, so the plot leaves room for the widest one.
    val guideRoom = if (TunnelPlotMath.guideAnchor(guideSeries) != null) {
        TunnelPlotMath.GUIDES.maxOf { measurer(guideText(it), false).size.width } + 10.dp.toPx()
    } else {
        0f
    }
    val right = w - max(14.dp.toPx(), guideRoom)
    val top = 24.dp.toPx()
    val bottom = h - 22.dp.toPx()
    val plotW = max(1f, right - left)
    val plotH = max(1f, bottom - top)

    val xr = TunnelPlotMath.xRange(sizes, shown)
    val yr = TunnelPlotMath.yRange(shown, budget, xr)
    fun px(x: Float): Float = left + (x - xr[0]) / (xr[1] - xr[0]) * plotW
    fun py(y: Float): Float = bottom - (y - yr[0]) / (yr[1] - yr[0]) * plotH
    fun pyClamped(y: Float): Float = TunnelPlotMath.clampLabel(py(y), top, bottom)

    // Grid and axis labels.
    val xTicks = TunnelPlotMath.xTicks(xr)
    val xGrid = FloatArray(xTicks.size) { px(TunnelPlotMath.xOf(xTicks[it])) }
    val xLabels = Array(xTicks.size) { measurer(xTicks[it].toString(), false) }
    val yTicks = TunnelPlotMath.yTicks(yr)
    val yGrid = FloatArray(yTicks.size) { py(yTicks[it].toFloat()) }
    val yLabels = Array(yTicks.size) { measurer(TunnelPlotMath.decadeLabel(yTicks[it]), false) }
    // Thin out x labels that would overlap (every label is kept when they fit).
    val labelGap = 4.dp.toPx()
    val xLabelShown = BooleanArray(xTicks.size)
    var lastRight = Float.NEGATIVE_INFINITY
    for (i in xTicks.indices) {
        val lx = xGrid[i] - xLabels[i].size.width / 2f
        if (lx >= lastRight + labelGap) {
            xLabelShown[i] = true
            lastRight = lx + xLabels[i].size.width
        }
    }
    val fuelTitle = measurer("steps", false)
    val nTitle = measurer("n", false)

    // Curve sample positions across the x-range.
    val samples = TunnelPlotMath.CURVE_SAMPLES
    val sampleX = FloatArray(samples) { xr[0] + (xr[1] - xr[0]) * it / (samples - 1) }
    val sampleN = DoubleArray(samples) { TunnelPlotMath.nAtExact(sampleX[it]) }
    val samplePx = FloatArray(samples) { px(sampleX[it]) }

    // Budget line and the tinted region above it.
    val budgetLine = Path()
    val budgetFill = Path()
    var budgetLabel: TextLayoutResult? = null
    var budgetLabelX = 0f
    var budgetLabelY = 0f
    if (budget != null) {
        for (i in 0 until samples) {
            val y = py(TunnelPlotMath.yOf(budget.at(TunnelPlotMath.nAt(sampleX[i]))))
            if (i == 0) {
                budgetLine.moveTo(samplePx[i], y)
                budgetFill.moveTo(samplePx[i], y)
            } else {
                budgetLine.lineTo(samplePx[i], y)
                budgetFill.lineTo(samplePx[i], y)
            }
        }
        budgetFill.lineTo(right, top - 1f)
        budgetFill.lineTo(left, top - 1f)
        budgetFill.close()
        val label = measurer("budget ${budget.label}", false)
        budgetLabel = label
        val endY = pyClamped(TunnelPlotMath.yOf(budget.at(TunnelPlotMath.nAt(xr[1]))))
        budgetLabelX = right - label.size.width - 4.dp.toPx()
        budgetLabelY = TunnelPlotMath.clampLabel(endY + 3.dp.toPx(), top, bottom - label.size.height)
    }

    // Guides through the selected series' first untrapped point.
    val anchor = TunnelPlotMath.guideAnchor(guideSeries)
    val guides = if (anchor != null) TunnelPlotMath.GUIDES else emptyList()
    val guideYs = Array(guides.size) { g -> FloatArray(samples) { py(TunnelPlotMath.guideLog10(guides[g], anchor!!.n, anchor.fuel, sampleN[it])) } }
    val guideLabels = Array(guides.size) { g -> measurer(guideText(guides[g]), false) }
    val guideLabelX = FloatArray(guides.size)
    val guideLabelY = FloatArray(guides.size)
    for (g in guides.indices) {
        // Outside the right edge, level with where the guide leaves the plot (clamped into the plot's height).
        val h = guideLabels[g].size.height
        guideLabelX[g] = right + 6.dp.toPx()
        guideLabelY[g] = TunnelPlotMath.clampLabel(guideYs[g][samples - 1] - h / 2f, top - h / 2f, bottom - h)
    }
    // Keep the (at most three) stacked guide labels from overlapping one another.
    for (g in 1 until guides.size) {
        for (k in 0 until g) {
            val gap = guideLabels[k].size.height.toFloat()
            if (abs(guideLabelY[g] - guideLabelY[k]) < gap) {
                guideLabelY[g] = if (guideLabelY[g] >= guideLabelY[k]) guideLabelY[k] + gap else guideLabelY[k] - gap
            }
        }
    }

    // Series: colours, curves (from / to), and points.
    val count = shown.size
    val colors = Array(count) { seriesColor(shown[it].hue) }
    val markers = Array(count) { shown[it].marker }
    val toYs = Array(count) { s -> target[shown[s].key]?.let { fit -> FloatArray(samples) { py(TunnelPlotMath.fitLog10(fit, sampleN[it])) } } }
    val fromYs = Array(count) { s -> from[shown[s].key]?.let { fit -> FloatArray(samples) { py(TunnelPlotMath.fitLog10(fit, sampleN[it])) } } }
    var total = 0
    for (s in shown) total += s.points.size
    val xs = FloatArray(total)
    val ys = FloatArray(total)
    val keys = Array(total) { "" }
    val ns = IntArray(total)
    val owner = IntArray(total)
    val trapped = BooleanArray(total)
    val over = BooleanArray(total)
    val trapLabels = arrayOfNulls<TextLayoutResult>(total)
    val trapLabelX = FloatArray(total)
    val trapLabelY = FloatArray(total)
    var k = 0
    for ((si, s) in shown.withIndex()) {
        for (p in s.points) {
            xs[k] = px(TunnelPlotMath.xOf(p.n))
            ys[k] = if (p.trapped) top else pyClamped(TunnelPlotMath.yOf(p.fuel))
            keys[k] = s.key
            ns[k] = p.n
            owner[k] = si
            trapped[k] = p.trapped
            over[k] = p.overBudget
            p.trapLabel?.let { trapLabels[k] = measurer(it, true) }
            k++
        }
    }
    geometry.count = total
    geometry.xs = xs
    geometry.ys = ys
    geometry.keys = keys
    geometry.ns = ns

    val markerR = 3.5f.dp.toPx()
    val markerPaths = Array(TunnelMarker.entries.size) { markerPath(TunnelMarker.entries[it], markerR) }
    val ringR = markerR + 3.5f.dp.toPx()
    for (i in 0 until total) {
        val label = trapLabels[i] ?: continue
        trapLabelX[i] = TunnelPlotMath.clampLabel(xs[i] - label.size.width / 2f, left, right - label.size.width)
        trapLabelY[i] = top - label.size.height - ringR + 2.dp.toPx()
    }
    val hairline = 1.dp.toPx()
    val gridColor = CounterproofColors.chartGrid
    val axisColor = CounterproofColors.borderDivider
    val budgetColor = CounterproofColors.closenessHot
    val budgetTint = CounterproofColors.closenessHot.copy(alpha = 0.05f)
    val ringColor = CounterproofColors.textPrimary
    val guideColor = CounterproofColors.textMuted.copy(alpha = 0.45f)
    val crossColor = CounterproofColors.textPrimary.copy(alpha = 0.35f)
    val tick = 4.dp.toPx()
    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
    val guideDash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()))
    val curveWidth = 2.dp.toPx()
    val budgetStroke = Stroke(width = 1.5f.dp.toPx(), pathEffect = dash)
    val markerStroke = Stroke(width = 1.5f.dp.toPx(), cap = StrokeCap.Round)
    val ringStroke = Stroke(width = 2.dp.toPx())
    val lastSegment = samples - 1

    onDrawBehind {
        // Grid with axis labels.
        // Horizontal gridlines only; the x-axis carries short ticks.
        drawLine(axisColor, Offset(left, bottom), Offset(right, bottom), strokeWidth = hairline)
        for (i in xGrid.indices) {
            drawLine(axisColor, Offset(xGrid[i], bottom), Offset(xGrid[i], bottom + tick), strokeWidth = hairline)
            if (xLabelShown[i]) drawText(xLabels[i], topLeft = Offset(xGrid[i] - xLabels[i].size.width / 2f, bottom + tick + 2.dp.toPx()))
        }
        for (i in yGrid.indices) {
            drawLine(gridColor, Offset(left, yGrid[i]), Offset(right, yGrid[i]), strokeWidth = hairline)
            drawText(yLabels[i], topLeft = Offset(left - yLabels[i].size.width - 5.dp.toPx(), yGrid[i] - yLabels[i].size.height / 2f))
        }
        drawText(fuelTitle, topLeft = Offset(left - fuelTitle.size.width - 5.dp.toPx(), 4.dp.toPx()))
        drawText(nTitle, topLeft = Offset(right - nTitle.size.width, bottom + 3.dp.toPx() + nTitle.size.height))

        clipRect(left, top, right, bottom) {
            // Budget: tinted region above, dashed line.
            if (budget != null) {
                drawPath(budgetFill, budgetTint)
                drawPath(budgetLine, budgetColor, style = budgetStroke)
            }
            // Guides.
            for (g in guideYs.indices) drawSegments(samplePx, guideYs[g], guideYs[g], 1f, lastSegment, guideColor, hairline, guideDash)
            // Fitted curves.
            val t = progress()
            for (s in 0 until count) {
                val to = toYs[s] ?: continue
                val start = fromYs[s]
                if (start != null) {
                    drawSegments(samplePx, start, to, t, lastSegment, colors[s], curveWidth, null)
                } else {
                    drawSegments(samplePx, to, to, 1f, (lastSegment * t).toInt(), colors[s], curveWidth, null)
                }
            }
        }
        budgetLabel?.let { drawText(it, topLeft = Offset(budgetLabelX, budgetLabelY)) }
        for (g in guideLabels.indices) drawText(guideLabels[g], topLeft = Offset(guideLabelX[g], guideLabelY[g]))

        // Points.
        for (i in 0 until total) {
            val c = colors[owner[i]]
            val m = markers[owner[i]]
            val path = markerPaths[m.ordinal]
            translate(xs[i], ys[i]) {
                if (trapped[i] || m.isLine) drawPath(path, c, style = markerStroke) else drawPath(path, c)
            }
            if (over[i] && (i == 0 || !over[i - 1] || owner[i - 1] != owner[i])) drawCircle(ringColor, ringR, Offset(xs[i], ys[i]), style = ringStroke)
            val label = trapLabels[i]
            if (label != null) drawText(label, topLeft = Offset(trapLabelX[i], trapLabelY[i]))
        }

        // Crosshair on the hovered point.
        val hk = hover()
        if (hk != null) {
            for (i in 0 until total) {
                if (ns[i] == hk.n && keys[i] == hk.seriesKey) {
                    drawLine(crossColor, Offset(xs[i], top), Offset(xs[i], bottom), strokeWidth = hairline)
                    drawLine(crossColor, Offset(left, ys[i]), Offset(right, ys[i]), strokeWidth = hairline)
                    drawCircle(ringColor, ringR + 1.dp.toPx(), Offset(xs[i], ys[i]), style = ringStroke)
                    break
                }
            }
        }
    }
}

/** Draws `segments` line segments through `(xs, from + (to - from) * t)`. */
private fun DrawScope.drawSegments(xs: FloatArray, from: FloatArray, to: FloatArray, t: Float, segments: Int, color: Color, width: Float, effect: PathEffect?) {
    val n = min(segments, xs.size - 1)
    if (n <= 0) return
    var x0 = xs[0]
    var y0 = from[0] + (to[0] - from[0]) * t
    for (i in 1..n) {
        val x1 = xs[i]
        val y1 = from[i] + (to[i] - from[i]) * t
        drawLine(color, Offset(x0, y0), Offset(x1, y1), strokeWidth = width, cap = StrokeCap.Round, pathEffect = effect)
        x0 = x1
        y0 = y1
    }
}

private fun guideText(cls: ComplexityClass): String = when (cls) {
    ComplexityClass.N_SQUARED -> "n²"
    else -> cls.label
}

@Preview
@Composable
private fun WindTunnelPlotPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgSurface).padding(16.dp)) {
            WindTunnelPlot(
                series = TunnelPlotPreviewData.quicksort,
                budget = TunnelPlotPreviewData.budget,
                sizes = TunnelPlotPreviewData.sizes,
                selectedSeriesKey = TunnelPlotPreviewData.quicksort.first().key,
                onHoverPoint = {},
                reduceMotion = true,
            )
        }
    }
}

@Preview
@Composable
private fun WindTunnelPlotEmptyPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgSurface).padding(16.dp)) {
            WindTunnelPlot(series = emptyList(), budget = TunnelPlotPreviewData.budget, sizes = TunnelPlotPreviewData.sizes, selectedSeriesKey = null, onHoverPoint = {})
        }
    }
}
