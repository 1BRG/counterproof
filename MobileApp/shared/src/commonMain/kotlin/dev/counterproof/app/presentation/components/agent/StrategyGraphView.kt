package dev.counterproof.app.presentation.components.agent

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.strategy_graph_ask_model
import dev.counterproof.app.generated.resources.strategy_graph_finish
import dev.counterproof.app.generated.resources.strategy_graph_nudge
import dev.counterproof.app.generated.resources.strategy_graph_return_results
import dev.counterproof.app.generated.resources.strategy_graph_run_tools
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** The five nodes of the Koog tool-loop strategy (blueprint Section 6.2), as the run screen names them. */
object StrategyGraphNodes {
    const val ASK_MODEL = AgentEvent.NODE_ASK_MODEL
    const val RUN_TOOLS = AgentEvent.NODE_RUN_TOOLS
    const val RETURN_RESULTS = AgentEvent.NODE_RETURN_RESULTS
    const val NUDGE = AgentEvent.NODE_NUDGE

    /** Koog's own finish node: the run screen marks it when the run completes. */
    const val FINISH = "finish"

    /** Drawing order. */
    val all: List<String> = listOf(ASK_MODEL, RUN_TOOLS, RETURN_RESULTS, NUDGE, FINISH)

    /** "Run tools" for [RUN_TOOLS]; unknown ids unchanged. */
    fun label(node: String): String = when (node) {
        ASK_MODEL -> "Ask model"
        RUN_TOOLS -> "Run tools"
        RETURN_RESULTS -> "Return results"
        NUDGE -> "Nudge"
        FINISH -> "Finish"
        else -> node
    }

    /**
     * The directed edges of `toolLoopStrategy`, as `(from, to)` index pairs into [all]: ask -> run tools, run tools ->
     * return results, return results -> run tools, ask / return -> nudge, nudge -> ask, ask / return -> finish.
     */
    internal val edges: Array<IntArray> = arrayOf(
        intArrayOf(0, 1),
        intArrayOf(1, 2),
        intArrayOf(2, 1),
        intArrayOf(0, 3),
        intArrayOf(2, 3),
        intArrayOf(3, 0),
        intArrayOf(0, 4),
        intArrayOf(2, 4),
    )

    /** Node centres as fractions of the free area: ask (left), run tools (centre), return (right), nudge (bottom), finish (top). */
    internal val fx = floatArrayOf(0f, 0.5f, 1f, 0.5f, 0.5f)
    internal val fy = floatArrayOf(0.5f, 0.5f, 0.5f, 1f, 0f)
}

/**
 * The live Koog strategy graph (blueprint Sections 6.2 and 7.2): the five nodes `askModel`, `runTools`,
 * `returnResults`, `nudge` and `finish` as rounded boxes in a diamond, with the directed edges of `toolLoopStrategy`
 * (parallel edges are offset so both arrows stay readable).
 *
 * Nodes are borderless `bgElevated` pills sized to their labels; [activeNode] carries a crisp 2 dp `buggyAccent` ring
 * whose opacity eases with a subtle [Animatable] pulse while [running] (steady with [reduceMotion]); Finish shows a
 * mint dot once reached. Visited labels are primary, unvisited secondary; `textMuted` arrows stop 5 dp outside each
 * pill and are brighter between two visited nodes. The view is transparent so it sits inside its card.
 *
 * Canvas rules: every path, coordinate, stroke and text layout is built in the `drawWithCache` block (keyed on size
 * and inputs), text is measured once with [rememberTextMeasurer], the draw lambda allocates nothing and only reads the
 * pulse, and a tiny or `0 x 0` canvas simply draws nothing. Semantics: "Koog strategy graph" with
 * [strategyGraphStateDescription].
 */
@Composable
fun StrategyGraphView(
    activeNode: String?,
    visitedNodes: Set<String>,
    running: Boolean,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false,
    height: Dp = 216.dp,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = CounterproofTypography.uiBody
    val labelTexts = StrategyGraphNodes.all.map { stringResource(labelRes(it)) }
    val state = strategyGraphStateDescription(activeNode, visitedNodes, running)
    val pulse = remember { Animatable(0f) }
    val pulsing = running && activeNode != null && !reduceMotion
    LaunchedEffect(pulsing) {
        if (pulsing) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, infiniteRepeatable(tween(PULSE_MS, easing = LinearEasing), RepeatMode.Reverse))
        } else {
            pulse.snapTo(0f)
        }
    }

    Spacer(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics {
                contentDescription = "Koog strategy graph"
                stateDescription = state
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                val pad = 10.dp.toPx()
                val boxH = min(34.dp.toPx(), (h - 2f * pad) / 3.2f)
                val maxBoxW = min(132.dp.toPx(), (w - 2f * pad) / 3.4f)
                if (maxBoxW < MIN_BOX_PX || boxH < MIN_BOX_PX) return@drawWithCache onDrawBehind { }

                val nodes = StrategyGraphNodes.all
                val n = nodes.size
                val activeIndex = nodes.indexOf(activeNode)
                val finishIndex = nodes.indexOf(StrategyGraphNodes.FINISH)
                val visited = BooleanArray(n) { nodes[it] in visitedNodes || it == activeIndex }

                // Labels measured once; each pill hugs its label (capped so the diamond always fits).
                val labelPad = 14.dp.toPx()
                val dotSpace = 12.dp.toPx()
                val labels: Array<TextLayoutResult> = Array(n) { i ->
                    measurer.measure(
                        text = labelTexts[i],
                        style = labelStyle,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                        constraints = Constraints(maxWidth = max(1, (maxBoxW - 2f * labelPad).toInt())),
                    )
                }
                val boxW = FloatArray(n) { i ->
                    val extra = if (i == finishIndex) dotSpace else 0f
                    (labels[i].size.width + 2f * labelPad + extra).coerceIn(min(56.dp.toPx(), maxBoxW), maxBoxW)
                }

                // Node centres inside the padded area, so pills never leave the canvas.
                val spanX = max(0f, w - 2f * pad - maxBoxW)
                val spanY = max(0f, h - 2f * pad - boxH)
                val cx = FloatArray(n) { pad + maxBoxW / 2f + StrategyGraphNodes.fx[it] * spanX }
                val cy = FloatArray(n) { pad + boxH / 2f + StrategyGraphNodes.fy[it] * spanY }

                // Edges stop 5 dp outside each pill, offset sideways when the reverse edge also exists.
                val edges = StrategyGraphNodes.edges
                val e = edges.size
                val x1 = FloatArray(e)
                val y1 = FloatArray(e)
                val x2 = FloatArray(e)
                val y2 = FloatArray(e)
                val edgeBright = BooleanArray(e)
                val arrows = Array(e) { Path() }
                val offset = 5.dp.toPx()
                val gap = 5.dp.toPx()
                val arrowLen = 7.dp.toPx()
                val arrowHalf = 3.5f.dp.toPx()
                for (k in 0 until e) {
                    val a = edges[k][0]
                    val b = edges[k][1]
                    var dx = cx[b] - cx[a]
                    var dy = cy[b] - cy[a]
                    val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-3f)
                    dx /= len
                    dy /= len
                    val paired = edges.any { it[0] == b && it[1] == a }
                    // Perpendicular offset to the right of travel, so a pair splits into two lanes.
                    val ox = if (paired) -dy * offset else 0f
                    val oy = if (paired) dx * offset else 0f
                    val ta = boxExit(dx, dy, boxW[a] / 2f, boxH / 2f) + gap
                    val tb = boxExit(dx, dy, boxW[b] / 2f, boxH / 2f) + gap
                    x1[k] = cx[a] + dx * ta + ox
                    y1[k] = cy[a] + dy * ta + oy
                    x2[k] = cx[b] - dx * tb + ox
                    y2[k] = cy[b] - dy * tb + oy
                    edgeBright[k] = visited[a] && visited[b]
                    val baseX = x2[k] - dx * arrowLen
                    val baseY = y2[k] - dy * arrowLen
                    arrows[k].apply {
                        moveTo(x2[k], y2[k])
                        lineTo(baseX - dy * arrowHalf, baseY + dx * arrowHalf)
                        lineTo(baseX + dy * arrowHalf, baseY - dx * arrowHalf)
                        close()
                    }
                }

                val dotR = 3.dp.toPx()
                val labelX = FloatArray(n) { i ->
                    val shift = if (i == finishIndex) dotSpace / 2f else 0f
                    cx[i] - labels[i].size.width / 2f + shift
                }
                val labelY = FloatArray(n) { cy[it] - labels[it].size.height / 2f }
                val left = FloatArray(n) { cx[it] - boxW[it] / 2f }
                val top = FloatArray(n) { cy[it] - boxH / 2f }
                val sizes = Array(n) { Size(boxW[it], boxH) }
                val corner = CornerRadius(boxH / 2f)
                val ringStroke = Stroke(width = 2.dp.toPx())
                val ringInset = 1.dp.toPx()
                val ringTopLeft = if (activeIndex >= 0) Offset(left[activeIndex] - ringInset, top[activeIndex] - ringInset) else Offset.Zero
                val ringSize = if (activeIndex >= 0) Size(boxW[activeIndex] + 2f * ringInset, boxH + 2f * ringInset) else Size.Zero
                val ringCorner = CornerRadius(boxH / 2f + ringInset)
                val finishDot = Offset(left[finishIndex] + labelPad, cy[finishIndex])
                val edgeWidth = 1.25f.dp.toPx()

                val pillFill = CounterproofColors.bgElevated
                val ringColor = CounterproofColors.buggyAccent
                val mint = CounterproofColors.solved
                val litText = CounterproofColors.textPrimary
                val idleText = CounterproofColors.textSecondary
                val edgeLit = CounterproofColors.textMuted
                val edgeDim = CounterproofColors.textMuted.copy(alpha = 0.45f)
                val pulseRing = activeIndex >= 0 && running && !reduceMotion
                val finishLit = visited[finishIndex]

                onDrawBehind {
                    for (k in 0 until e) {
                        val color = if (edgeBright[k]) edgeLit else edgeDim
                        drawLine(color, Offset(x1[k], y1[k]), Offset(x2[k], y2[k]), strokeWidth = edgeWidth, cap = StrokeCap.Round)
                        drawPath(arrows[k], color)
                    }
                    for (i in 0 until n) {
                        drawRoundRect(pillFill, Offset(left[i], top[i]), sizes[i], corner)
                        drawText(labels[i], color = if (visited[i]) litText else idleText, topLeft = Offset(labelX[i], labelY[i]))
                    }
                    drawCircle(if (finishLit) mint else idleText, dotR, finishDot)
                    if (activeIndex >= 0) {
                        // A crisp ring: the pulse only eases its opacity, never blurs or grows it.
                        val alpha = if (pulseRing) 0.55f + 0.45f * (1f - pulse.value) else 1f
                        drawRoundRect(ringColor, ringTopLeft, ringSize, ringCorner, style = ringStroke, alpha = alpha)
                    }
                }
            },
    )
}

/**
 * "Active: Run tools · 3 of 5 nodes visited" while running, "Completed · Finish" once finished, "Stopped at Run tools ·
 * 3 of 5 nodes visited" when a run ended elsewhere, and "Idle · 0 of 5 nodes visited" before any run.
 */
fun strategyGraphStateDescription(activeNode: String?, visitedNodes: Set<String>, running: Boolean): String {
    val all = StrategyGraphNodes.all
    val count = all.count { it in visitedNodes || it == activeNode }
    val visited = "$count of ${all.size} nodes visited"
    return when {
        activeNode == StrategyGraphNodes.FINISH -> "Completed · ${StrategyGraphNodes.label(StrategyGraphNodes.FINISH)}"
        activeNode == null -> "Idle · $visited"
        running -> "Active: ${StrategyGraphNodes.label(activeNode)} · $visited"
        else -> "Stopped at ${StrategyGraphNodes.label(activeNode)} · $visited"
    }
}

private fun labelRes(node: String): StringResource = when (node) {
    StrategyGraphNodes.ASK_MODEL -> Res.string.strategy_graph_ask_model
    StrategyGraphNodes.RUN_TOOLS -> Res.string.strategy_graph_run_tools
    StrategyGraphNodes.RETURN_RESULTS -> Res.string.strategy_graph_return_results
    StrategyGraphNodes.NUDGE -> Res.string.strategy_graph_nudge
    else -> Res.string.strategy_graph_finish
}

/** Distance from a box centre to its edge along the unit direction `(dx, dy)`. */
private fun boxExit(dx: Float, dy: Float, halfW: Float, halfH: Float): Float {
    val tx = if (abs(dx) < 1e-4f) Float.POSITIVE_INFINITY else halfW / abs(dx)
    val ty = if (abs(dy) < 1e-4f) Float.POSITIVE_INFINITY else halfH / abs(dy)
    return min(tx, ty)
}

private const val PULSE_MS = 900
private const val MIN_BOX_PX = 4f

@Preview
@Composable
private fun StrategyGraphViewPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgSurface).padding(16.dp)) {
            StrategyGraphView(
                activeNode = StrategyGraphNodes.RUN_TOOLS,
                visitedNodes = setOf(StrategyGraphNodes.ASK_MODEL, StrategyGraphNodes.RUN_TOOLS, StrategyGraphNodes.RETURN_RESULTS),
                running = true,
                reduceMotion = true,
            )
            Spacer(Modifier.height(8.dp))
            StrategyGraphView(
                activeNode = StrategyGraphNodes.FINISH,
                visitedNodes = StrategyGraphNodes.all.toSet() - StrategyGraphNodes.NUDGE,
                running = false,
            )
        }
    }
}
