package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_add_node
import dev.counterproof.app.generated.resources.builder_chip_node
import dev.counterproof.app.generated.resources.builder_clear_edges
import dev.counterproof.app.generated.resources.builder_delete_edge
import dev.counterproof.app.generated.resources.builder_delete_node
import dev.counterproof.app.generated.resources.builder_description
import dev.counterproof.app.generated.resources.builder_directed
import dev.counterproof.app.generated.resources.builder_edit_weight
import dev.counterproof.app.generated.resources.builder_graph_gestures
import dev.counterproof.app.generated.resources.builder_graph_gestures_link
import dev.counterproof.app.generated.resources.builder_graph_state
import dev.counterproof.app.generated.resources.builder_graph_summary
import dev.counterproof.app.generated.resources.builder_mode_link
import dev.counterproof.app.generated.resources.builder_mode_move
import dev.counterproof.app.generated.resources.builder_remove_edge
import dev.counterproof.app.generated.resources.builder_remove_node
import dev.counterproof.app.generated.resources.builder_undirected
import dev.counterproof.app.generated.resources.builder_unpin
import dev.counterproof.app.generated.resources.builder_view_only
import dev.counterproof.app.generated.resources.builder_weights
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The arithmetic of [GraphCanvasEditor], free of Compose so it is unit-tested: the edits and hit-testing. Every edit
 * keeps the schema's graph invariants (blueprint Section 4.2: nodes `0 until n`, edges in list order, `simple` forbids
 * self-loops and duplicates, at most `maxEdges`, weights in `weightMin..weightMax`) and returns null when refused.
 */
internal object GraphEditorMath {
    /** One more node, up to the smaller of the schema's and the builder's limit. */
    fun addNode(g: ProbeValue.GraphV, type: ParamType.GraphP, maxNodes: Int): ProbeValue.GraphV? = if (g.n >= min(type.maxNodes, maxNodes)) null else g.copy(n = g.n + 1)

    /** Deletes [node] and its incident edges; the nodes after it move down one index. Refused at `minNodes`. */
    fun deleteNode(g: ProbeValue.GraphV, node: Int, type: ParamType.GraphP): ProbeValue.GraphV? {
        if (node !in 0 until g.n || g.n <= type.minNodes) return null
        val edges = g.edges.filter { it.u != node && it.v != node }.map { e ->
            EdgeV(if (e.u > node) e.u - 1 else e.u, if (e.v > node) e.v - 1 else e.v, e.w)
        }
        return g.copy(n = g.n - 1, edges = edges)
    }

    /** Whether the graph has an edge `u -> v` (either way round when undirected). */
    fun hasEdge(g: ProbeValue.GraphV, u: Int, v: Int): Boolean = g.edges.any { (it.u == u && it.v == v) || (!g.directed && it.u == v && it.v == u) }

    /** Whether [addEdge] would accept `(u, v)`. */
    fun canAddEdge(g: ProbeValue.GraphV, u: Int, v: Int, type: ParamType.GraphP): Boolean = u in 0 until g.n &&
        v in 0 until g.n &&
        g.edges.size < type.maxEdges &&
        !(type.simple && (u == v || hasEdge(g, u, v)))

    /** Appends edge `(u, v)` with weight `1` clamped into the schema's range. */
    fun addEdge(g: ProbeValue.GraphV, u: Int, v: Int, type: ParamType.GraphP): ProbeValue.GraphV? {
        if (!canAddEdge(g, u, v, type)) return null
        return g.copy(edges = g.edges + EdgeV(u, v, defaultWeight(type)))
    }

    fun defaultWeight(type: ParamType.GraphP): Int = 1.coerceIn(min(type.weightMin, type.weightMax), max(type.weightMin, type.weightMax))

    fun deleteEdge(g: ProbeValue.GraphV, edgeIndex: Int): ProbeValue.GraphV? = if (edgeIndex !in g.edges.indices) null else g.copy(edges = g.edges.filterIndexed { i, _ -> i != edgeIndex })

    /** Sets the weight of an edge, clamped to `weightMin..weightMax`. */
    fun reweightEdge(g: ProbeValue.GraphV, edgeIndex: Int, newWeight: Int, type: ParamType.GraphP): ProbeValue.GraphV? {
        if (edgeIndex !in g.edges.indices) return null
        val w = newWeight.coerceIn(min(type.weightMin, type.weightMax), max(type.weightMin, type.weightMax))
        return g.copy(edges = g.edges.mapIndexed { i, e -> if (i == edgeIndex) e.copy(w = w) else e })
    }

    fun clearEdges(g: ProbeValue.GraphV): ProbeValue.GraphV? = if (g.edges.isEmpty()) null else g.copy(edges = emptyList())

    /**
     * Whether [next] is at most one edit away from [prev]: the node count differs by at most one and at most one edge
     * (weights ignored) was added or removed. A graph that arrives from outside the editor (undo, a preset, another
     * puzzle) and is more than that is a replacement, and the layout starts over from a clean ring.
     */
    fun isSmallEdit(prev: ProbeValue.GraphV, next: ProbeValue.GraphV): Boolean {
        if (kotlin.math.abs(prev.n - next.n) > 1 || prev.directed != next.directed) return false
        if (kotlin.math.abs(prev.edges.size - next.edges.size) > 1) return false
        val before = prev.edges.groupingBy { it.u to it.v }.eachCount()
        val after = next.edges.groupingBy { it.u to it.v }.eachCount()
        var diff = 0
        for (key in before.keys + after.keys) diff += kotlin.math.abs((before[key] ?: 0) - (after[key] ?: 0))
        return diff <= 1
    }

    /** Weight badges are drawn when the schema allows more than one weight or an edge is not 1. */
    fun showsWeights(g: ProbeValue.GraphV, type: ParamType.GraphP): Boolean = type.weightMin != type.weightMax || g.edges.any { it.w != 1 }

    /** The node nearest `(x, y)` within [radius] (ties: the lower index), skipping [exclude]; -1 when none. */
    fun nodeAt(xs: FloatArray, ys: FloatArray, n: Int, x: Float, y: Float, radius: Float, exclude: Int = -1): Int {
        var best = -1
        var bestD2 = radius * radius
        for (i in 0 until min(n, min(xs.size, ys.size))) {
            if (i == exclude) continue
            val dx = xs[i] - x
            val dy = ys[i] - y
            val d2 = dx * dx + dy * dy
            if (d2 <= bestD2 && (best < 0 || d2 < bestD2)) {
                best = i
                bestD2 = d2
            }
        }
        return best
    }

    /** The distance from `(px, py)` to the segment `(ax, ay)`-`(bx, by)` (to the point when the segment is one). */
    fun distanceToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 <= 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
        val cx = ax + t * dx - px
        val cy = ay + t * dy - py
        return sqrt(cx * cx + cy * cy)
    }

    /**
     * The edge nearest `(x, y)` within [tolerance] (ties: the lower index), or -1. A self-loop is a circle of
     * [loopRadius] centred [loopLift] above its node.
     */
    fun edgeAt(xs: FloatArray, ys: FloatArray, n: Int, edges: List<EdgeV>, x: Float, y: Float, tolerance: Float, loopRadius: Float = 0f, loopLift: Float = 0f): Int {
        var best = -1
        var bestD = tolerance
        for ((i, e) in edges.withIndex()) {
            if (e.u !in 0 until n || e.v !in 0 until n) continue
            val d = if (e.u == e.v) {
                val dx = xs[e.u] - x
                val dy = ys[e.u] - loopLift - y
                kotlin.math.abs(sqrt(dx * dx + dy * dy) - loopRadius)
            } else {
                distanceToSegment(x, y, xs[e.u], ys[e.u], xs[e.v], ys[e.v])
            }
            if (d <= bestD && (best < 0 || d < bestD)) {
                best = i
                bestD = d
            }
        }
        return best
    }
}

/**
 * Nodes as numbered discs placed by [ForceLayout]; edges as lines with a weight badge at the midpoint and an
 * arrowhead when directed (blueprint Section 7.2).
 *
 * - Tap empty space to add a node there (pinned where it was placed).
 * - **Move** mode (default): drag a node (held 1:1 under the pointer while its neighbours sway after it) and drop it on
 *   another to add an edge (it is let go there and the new spring eases the pair apart); drop it on empty space to move
 *   and pin it. **Link** mode: dragging from a node draws a rubber band and never moves it;
 *   releasing over another node adds the edge. The mode chip makes touch and mouse unambiguous.
 * - Tap a node or an edge to select it: the toolbar then offers `Delete node` (above `minNodes`), or `Edit weight…`
 *   ([NumericKeypad], `weightMin..weightMax`) and `Delete edge`, and Delete / Backspace removes it on desktop. A tap on
 *   empty space clears a selection (and adds a node when nothing was selected). Long-press (right-click on desktop) a
 *   node for Delete node, Unpin, Add node and Clear edges; an edge for Edit weight… and Delete edge. A one-line hint,
 *   under the canvas, follows the mode (Move: tap to select, drag to move, use Link to connect; Link: drag to connect).
 * - Pinch (Ctrl / Cmd + wheel on desktop) zooms; a chip resets it.
 * - [readOnly] for the Slice, rulings and the reduction theatre; [highlight] marks EDGES by index (a graph's
 *   `InputRef.index` names an edge). With [readOnly] or [reduceMotion] the layout settles synchronously; otherwise it
 *   animates on the frame clock (dt capped, so a stalled frame never kicks it) and sleeps once at rest. The editor's own
 *   edits never re-place surviving nodes; a graph replaced from outside (a preset, Clear, another puzzle) starts over
 *   from a clean, warmed-up ring. A graph above [ForceLayout.MAX_INTERACTIVE_NODES] nodes shows a
 *   view-only summary card and is never laid out.
 *
 * Text layouts and edge arrays are built in `drawWithCache`; the draw lambda allocates nothing and reads node positions
 * straight from the layout's arrays after reading a frame counter, so physics frames redraw without recomposing.
 */
@Composable
fun GraphCanvasEditor(
    graph: ProbeValue.GraphV,
    type: ParamType.GraphP,
    maxNodes: Int,
    label: String,
    onChange: (ProbeValue.GraphV) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    highlight: Set<Int> = emptySet(),
    reduceMotion: Boolean = false,
    height: Dp = 260.dp,
) {
    val n = graph.n
    val m = graph.edges.size
    val description = stringResource(Res.string.builder_description, label)
    val directedText = stringResource(if (graph.directed) Res.string.builder_directed else Res.string.builder_undirected)
    val state = stringResource(Res.string.builder_graph_state, n, m, directedText)
    if (n > ForceLayout.MAX_INTERACTIVE_NODES) {
        val kind = if (GraphEditorMath.showsWeights(graph, type)) "$directedText · ${stringResource(Res.string.builder_weights, type.weightMin, type.weightMax)}" else directedText
        ViewOnlySummary(
            description = description,
            state = state,
            summary = stringResource(Res.string.builder_graph_summary, n, m, kind),
            banner = stringResource(Res.string.builder_view_only, ForceLayout.MAX_INTERACTIVE_NODES),
            modifier = modifier,
        )
        return
    }
    val interactive = !readOnly
    val static = readOnly || reduceMotion
    val measurer = rememberTextMeasurer()
    val labelStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textPrimary)
    val weightStyle = CounterproofTypography.codeInline.copy(color = CounterproofColors.textSecondary)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val current by rememberUpdatedState(graph)
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    val staticNow by rememberUpdatedState(static)
    val layout = remember { ForceLayout() }
    val frame = remember { mutableIntStateOf(0) }
    val wakeups = remember { Channel<Unit>(Channel.CONFLATED) }
    val zoom = remember { mutableFloatStateOf(1f) }
    val zoomed by remember { derivedStateOf { CanvasZoom.isZoomed(zoom.floatValue) } }
    var linkMode by remember { mutableStateOf(false) }
    val linkFrom = remember { mutableIntStateOf(-1) }
    val linkTarget = remember { mutableIntStateOf(-1) }
    val pointerX = remember { mutableFloatStateOf(0f) }
    val pointerY = remember { mutableFloatStateOf(0f) }
    var nodeMenu by remember { mutableIntStateOf(-1) }
    var edgeMenu by remember { mutableIntStateOf(-1) }
    var keypadFor by remember { mutableIntStateOf(-1) }
    var menuAnchor by remember { mutableStateOf(DpOffset.Zero) }
    // The selected node or edge (-1: none). Stable holders, written from the gesture handler; any new graph clears them,
    // since indices shift when nodes or edges come and go.
    val selectedNode = remember { mutableIntStateOf(-1) }
    val selectedEdge = remember { mutableIntStateOf(-1) }
    val canvasFocus = remember { FocusRequester() }
    LaunchedEffect(graph) {
        selectedNode.intValue = -1
        selectedEdge.intValue = -1
    }

    /** After any change to the layout: settle at once when static, else wake the frame loop; redraw either way. */
    fun relax() {
        if (staticNow) layout.settle() else wakeups.trySend(Unit)
        frame.intValue++
    }

    // The graph reaches the layout before layout and draw of the same frame. The editor's own edits (and small outside
    // ones, as an undo) keep every surviving node where it is; a graph replaced wholesale from outside starts over.
    val seen = remember { GraphSeen() }
    SideEffect {
        val prev = seen.last
        val arrived = prev != null && graph != prev
        val own = graph == seen.emitted
        seen.last = graph
        if (arrived) seen.emitted = null
        val replaced = interactive && prev != null && arrived && !own && !GraphEditorMath.isSmallEdit(prev, graph)
        if (replaced) {
            layout.reset(graph.n, graph.edges)
            relax()
        } else if (layout.setGraph(graph.n, graph.edges)) {
            relax()
        }
    }
    LaunchedEffect(layout) {
        while (true) {
            wakeups.receive()
            var last = -1L
            while (layout.isAwake && !staticNow) {
                val now = withFrameNanos { it }
                // Real frame time, capped: a dropped frame slows the motion for an instant instead of kicking it.
                val dt = if (last < 0L) ForceLayout.FIXED_DT else ((now - last) / 1_000_000_000f).coerceIn(0f, ForceLayout.MAX_DT)
                last = now
                layout.step(dt)
                frame.intValue++
            }
        }
    }

    fun apply(next: ProbeValue.GraphV?) {
        if (next == null) return
        seen.emitted = next
        change(next)
        commit()
    }

    fun deleteNode(node: Int) {
        val next = GraphEditorMath.deleteNode(current, node, type) ?: return
        layout.removeNode(node)
        relax()
        apply(next)
    }

    val canAdd = n < min(type.maxNodes, maxNodes)
    val selNode = selectedNode.intValue.takeIf { it in 0 until n }
    val selEdge = selectedEdge.intValue.takeIf { it in 0 until m }

    fun clearSelection() {
        selectedNode.intValue = -1
        selectedEdge.intValue = -1
    }

    /** Deletes what is selected; false when nothing is (or the node is at `minNodes`). */
    fun deleteSelection(): Boolean {
        val node = selectedNode.intValue
        val edge = selectedEdge.intValue
        return when {
            node in 0 until current.n && current.n > type.minNodes -> {
                clearSelection()
                deleteNode(node)
                true
            }

            edge in current.edges.indices -> {
                clearSelection()
                apply(GraphEditorMath.deleteEdge(current, edge))
                true
            }

            else -> false
        }
    }
    val addNodeLabel = stringResource(Res.string.builder_add_node)
    val removeNodeLabel = stringResource(Res.string.builder_remove_node)
    val removeEdgeLabel = stringResource(Res.string.builder_remove_edge)

    Column(modifier.fillMaxWidth()) {
        if (interactive) {
            // Right-aligned; scrolls sideways when a selection's actions do not fit a phone's width.
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterEnd) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selNode != null && n > type.minNodes) {
                        BuilderPill(stringResource(Res.string.builder_delete_node), onClick = { deleteSelection() }, selected = true)
                    }
                    if (selEdge != null) {
                        if (type.weightMin < type.weightMax) BuilderPill(stringResource(Res.string.builder_edit_weight), onClick = { keypadFor = selEdge })
                        BuilderPill(stringResource(Res.string.builder_delete_edge), onClick = { deleteSelection() }, selected = true)
                    }
                    if (zoomed) ResetZoomChip { scope.launch { resetZoom(zoom, reduceMotion) } }
                    ModeSwitch(linkMode, onMove = { linkMode = false }, onLink = { linkMode = true })
                    if (canAdd) BuilderPill(stringResource(Res.string.builder_chip_node), onClick = { apply(GraphEditorMath.addNode(current, type, maxNodes)) })
                }
            }
        }
        Box(Modifier.fillMaxWidth()) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .clipToBounds()
                    .onSizeChanged {
                        if (layout.setBounds(it.width.toFloat(), it.height.toFloat(), with(density) { GRAPH_PAD.toPx() })) relax()
                    }
                    .semantics {
                        contentDescription = description
                        stateDescription = state
                        if (interactive) {
                            customActions = buildList {
                                if (canAdd) {
                                    add(
                                        CustomAccessibilityAction(addNodeLabel) {
                                            apply(GraphEditorMath.addNode(current, type, maxNodes))
                                            true
                                        },
                                    )
                                }
                                if (n > type.minNodes && n > 0) {
                                    add(
                                        CustomAccessibilityAction(removeNodeLabel) {
                                            deleteNode(current.n - 1)
                                            true
                                        },
                                    )
                                }
                                if (m > 0) {
                                    add(
                                        CustomAccessibilityAction(removeEdgeLabel) {
                                            apply(GraphEditorMath.deleteEdge(current, current.edges.lastIndex))
                                            true
                                        },
                                    )
                                }
                            }
                        }
                    }
                    .then(
                        if (!interactive) {
                            Modifier
                        } else {
                            Modifier
                                .focusRequester(canvasFocus)
                                .onKeyEvent { event ->
                                    val delete = event.key == Key.Delete || event.key == Key.Backspace
                                    if (!delete || event.type != KeyEventType.KeyDown) return@onKeyEvent false
                                    deleteSelection()
                                }
                                .focusable()
                                .wheelZoom(zoom)
                                .pointerInput(type, maxNodes) {
                                    val hitPx = NODE_HIT.toPx()
                                    val edgePx = EDGE_HIT.toPx()
                                    val loopR = LOOP_RADIUS.toPx()
                                    val loopLift = NODE_RADIUS.toPx() + LOOP_RADIUS.toPx() * 0.6f
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val w = size.width.toFloat()
                                        val h = size.height.toFloat()
                                        val z = CanvasZoom.clamp(zoom.floatValue)
                                        val g = current
                                        val count = min(layout.n, g.n)
                                        val radius = hitPx / z
                                        val ax = CanvasZoom.toContent(down.position.x, w / 2f, z)
                                        val ay = CanvasZoom.toContent(down.position.y, h / 2f, z)
                                        val hitNode = GraphEditorMath.nodeAt(layout.xs, layout.ys, count, ax, ay, radius)
                                        val hitEdge = if (hitNode >= 0) -1 else GraphEditorMath.edgeAt(layout.xs, layout.ys, count, g.edges, ax, ay, edgePx / z, loopR, loopLift)

                                        fun anchorAtDown() {
                                            menuAnchor = with(density) { DpOffset(down.position.x.toDp(), (down.position.y - h).toDp()) }
                                        }

                                        fun openNodeMenu() {
                                            anchorAtDown()
                                            nodeMenu = hitNode
                                        }

                                        fun openEdgeMenu() {
                                            anchorAtDown()
                                            edgeMenu = hitEdge
                                        }

                                        if (currentEvent.buttons.isSecondaryPressed) {
                                            if (hitNode >= 0) {
                                                openNodeMenu()
                                            } else if (hitEdge >= 0) {
                                                openEdgeMenu()
                                            }
                                            return@awaitEachGesture
                                        }
                                        val press = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                            awaitCanvasPress(down.id, down.position, claimDrag = hitNode >= 0)
                                        }
                                        when (press) {
                                            null -> if (hitNode >= 0) {
                                                openNodeMenu()
                                            } else if (hitEdge >= 0) {
                                                openEdgeMenu()
                                            }

                                            CanvasPress.Tap -> when {
                                                hitNode >= 0 -> {
                                                    selectedNode.intValue = hitNode
                                                    selectedEdge.intValue = -1
                                                    runCatching { canvasFocus.requestFocus() }
                                                }

                                                hitEdge >= 0 -> {
                                                    selectedEdge.intValue = hitEdge
                                                    selectedNode.intValue = -1
                                                    runCatching { canvasFocus.requestFocus() }
                                                }

                                                selectedNode.intValue >= 0 || selectedEdge.intValue >= 0 -> clearSelection()

                                                else -> {
                                                    val next = GraphEditorMath.addNode(g, type, maxNodes)
                                                    if (next != null && layout.n == g.n) {
                                                        layout.appendNode(ax, ay)
                                                        relax()
                                                        apply(next)
                                                    }
                                                }
                                            }

                                            CanvasPress.Pinch -> trackPinch(zoom)

                                            CanvasPress.Cancel -> Unit

                                            CanvasPress.Drag -> {
                                                if (hitNode < 0) return@awaitEachGesture
                                                val link = linkMode
                                                val origX = layout.xs[hitNode]
                                                val origY = layout.ys[hitNode]
                                                val origPinned = layout.isPinned(hitNode)
                                                linkFrom.intValue = if (link) hitNode else -1
                                                pointerX.floatValue = ax
                                                pointerY.floatValue = ay
                                                var released = false
                                                var target = -1
                                                var ended = false

                                                /** The dragged node goes back where it was, pinned only if it was. */
                                                fun putBack() {
                                                    layout.moveTo(hitNode, origX, origY)
                                                    if (!origPinned) layout.unpin(hitNode)
                                                }
                                                try {
                                                    while (true) {
                                                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                                        // A torn-down gesture ends like an unfinished drag: put back, nothing added.
                                                        if (c.isCancelUp()) break
                                                        c.consume()
                                                        val px = CanvasZoom.toContent(c.position.x, w / 2f, z)
                                                        val py = CanvasZoom.toContent(c.position.y, h / 2f, z)
                                                        pointerX.floatValue = px
                                                        pointerY.floatValue = py
                                                        val over = GraphEditorMath.nodeAt(layout.xs, layout.ys, min(layout.n, current.n), px, py, radius, exclude = hitNode)
                                                        target = if (over >= 0 && GraphEditorMath.canAddEdge(current, hitNode, over, type)) over else -1
                                                        linkTarget.intValue = target
                                                        // Held 1:1 under the pointer; its neighbours follow along their springs,
                                                        // while it pushes nobody away, so a drop target stays put.
                                                        if (!link) {
                                                            layout.drag(hitNode, px, py)
                                                            if (!staticNow) wakeups.trySend(Unit)
                                                        }
                                                        frame.intValue++
                                                        if (!c.pressed) {
                                                            released = true
                                                            break
                                                        }
                                                    }
                                                    ended = true
                                                } finally {
                                                    linkFrom.intValue = -1
                                                    linkTarget.intValue = -1
                                                    // The gesture was torn down mid-drag (the editor turned read-only or left): nothing
                                                    // follows this block, so the held node must not stay where the pointer left it.
                                                    if (!ended && !link && hitNode < layout.n) {
                                                        putBack()
                                                        relax()
                                                    }
                                                }
                                                if (!link && hitNode < layout.n) {
                                                    if (!released) {
                                                        // Cancelled: the dragged node goes back.
                                                        putBack()
                                                    } else if (target >= 0) {
                                                        // Dropped on a node (an edge): let go right there, so neither endpoint
                                                        // jumps; repulsion and the new spring ease the pair to a natural length.
                                                        layout.release(hitNode)
                                                    } else {
                                                        // Dropped on empty space: it stays there, pinned, and the rest relaxes around it.
                                                        layout.pin(hitNode, pointerX.floatValue, pointerY.floatValue)
                                                    }
                                                    relax()
                                                }
                                                if (released && target >= 0) apply(GraphEditorMath.addEdge(current, hitNode, target, type))
                                            }
                                        }
                                    }
                                }
                        },
                    )
                    .drawWithCache {
                        val edges = graph.edges
                        val eu = IntArray(m) { edges[it].u }
                        val ev = IntArray(m) { edges[it].v }
                        val marked = BooleanArray(m) { it in highlight } // `in` on a Set<Int> boxes; keep it out of the draw
                        val weights: Array<TextLayoutResult>? = if (GraphEditorMath.showsWeights(graph, type)) Array(m) { measurer.measure(edges[it].w.toString(), weightStyle) } else null
                        val labels = Array(n) { measurer.measure(it.toString(), labelStyle) }
                        val directed = graph.directed
                        val r = NODE_RADIUS.toPx()
                        val loopR = LOOP_RADIUS.toPx()
                        val loopLift = r + loopR * 0.6f
                        val edgeWidth = 1.5.dp.toPx()
                        val markedWidth = 3.dp.toPx()
                        val arrow = 9.dp.toPx()
                        val loopStroke = Stroke(width = 1.5.dp.toPx())
                        val markedLoop = Stroke(width = 3.dp.toPx())
                        val ringPx = BuilderStyle.Ring.toPx()
                        val ring = Stroke(width = ringPx)
                        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
                        val badgePad = 6.dp.toPx()
                        val badgeLift = 2.dp.toPx()
                        val badgeRadius = CornerRadius(8.dp.toPx())
                        val pinDot = 2.5.dp.toPx()
                        val pivot = Offset(size.width / 2f, size.height / 2f)
                        onDrawBehind {
                            if (frame.intValue < 0) return@onDrawBehind // read: physics frames invalidate the draw only
                            val xs = layout.xs
                            val ys = layout.ys
                            val count = min(layout.n, n)
                            val z = CanvasZoom.clamp(zoom.floatValue)
                            val from = linkFrom.intValue
                            val over = linkTarget.intValue
                            val pickedNode = selectedNode.intValue
                            val pickedEdge = selectedEdge.intValue
                            withTransform({ scale(z, z, pivot) }) {
                                for (e in 0 until m) {
                                    val u = eu[e]
                                    val v = ev[e]
                                    if (u !in 0 until count || v !in 0 until count) continue
                                    val picked = e == pickedEdge
                                    val color = when {
                                        picked -> BuilderStyle.Selected
                                        marked[e] -> BuilderStyle.RootCause
                                        else -> CounterproofColors.textSecondary
                                    }
                                    val bold = marked[e] || picked
                                    if (u == v) {
                                        drawCircle(color, loopR, Offset(xs[u], ys[u] - loopLift), style = if (bold) markedLoop else loopStroke)
                                        continue
                                    }
                                    drawLine(color, Offset(xs[u], ys[u]), Offset(xs[v], ys[v]), strokeWidth = if (bold) markedWidth else edgeWidth)
                                    if (directed) {
                                        val dx = xs[v] - xs[u]
                                        val dy = ys[v] - ys[u]
                                        val d = sqrt(dx * dx + dy * dy)
                                        if (d > r * 2f) {
                                            val ux = dx / d
                                            val uy = dy / d
                                            val tipX = xs[v] - ux * r
                                            val tipY = ys[v] - uy * r
                                            val baseX = tipX - ux * arrow
                                            val baseY = tipY - uy * arrow
                                            val sideX = -uy * arrow * 0.5f
                                            val sideY = ux * arrow * 0.5f
                                            drawLine(color, Offset(tipX, tipY), Offset(baseX + sideX, baseY + sideY), strokeWidth = edgeWidth)
                                            drawLine(color, Offset(tipX, tipY), Offset(baseX - sideX, baseY - sideY), strokeWidth = edgeWidth)
                                        }
                                    }
                                }
                                if (from in 0 until count) {
                                    drawLine(BuilderStyle.Selected, Offset(xs[from], ys[from]), Offset(pointerX.floatValue, pointerY.floatValue), strokeWidth = edgeWidth, pathEffect = dash)
                                }
                                if (weights != null) {
                                    for (e in 0 until m) {
                                        val u = eu[e]
                                        val v = ev[e]
                                        if (u !in 0 until count || v !in 0 until count) continue
                                        val t = weights[e]
                                        val mx = if (u == v) xs[u] else (xs[u] + xs[v]) / 2f
                                        val my = if (u == v) ys[u] - loopLift - loopR else (ys[u] + ys[v]) / 2f
                                        val left = mx - t.size.width / 2f
                                        val top = my - t.size.height / 2f
                                        // A compact borderless `w=4` pill: bgElevated, or the Root Cause tint on a highlighted edge.
                                        drawRoundRect(
                                            if (marked[e]) BuilderStyle.RootCauseFill else CounterproofColors.bgElevated,
                                            Offset(left - badgePad, top - badgeLift),
                                            Size(t.size.width + 2f * badgePad, t.size.height + 2f * badgeLift),
                                            badgeRadius,
                                        )
                                        drawText(t, topLeft = Offset(left, top))
                                    }
                                }
                                for (i in 0 until count) {
                                    val c = Offset(xs[i], ys[i])
                                    drawCircle(if (i == from) BuilderStyle.Shape else BuilderStyle.Tile, r, c)
                                    // A crisp 2 dp ring just inside the node edge (no halo): the link source and its target.
                                    if (i == over || i == from || i == pickedNode) drawCircle(BuilderStyle.Selected, r - ringPx / 2f, c, style = ring)
                                    if (layout.isPinned(i)) drawCircle(CounterproofColors.textMuted, pinDot, Offset(xs[i] + r * 0.75f, ys[i] - r * 0.75f))
                                    val t = labels[i]
                                    drawText(t, topLeft = Offset(xs[i] - t.size.width / 2f, ys[i] - t.size.height / 2f))
                                }
                            }
                        }
                    },
            )
            if (nodeMenu in 0 until n) {
                val node = nodeMenu
                DropdownMenu(expanded = true, onDismissRequest = { nodeMenu = -1 }, offset = menuAnchor) {
                    if (n > type.minNodes) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.builder_delete_node)) }, onClick = {
                            nodeMenu = -1
                            deleteNode(node)
                        })
                    }
                    if (layout.isPinned(node)) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.builder_unpin)) }, onClick = {
                            nodeMenu = -1
                            layout.unpin(node)
                            relax()
                        })
                    }
                    if (canAdd) {
                        DropdownMenuItem(text = { Text(addNodeLabel) }, onClick = {
                            nodeMenu = -1
                            apply(GraphEditorMath.addNode(current, type, maxNodes))
                        })
                    }
                    if (m > 0) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.builder_clear_edges)) }, onClick = {
                            nodeMenu = -1
                            apply(GraphEditorMath.clearEdges(current))
                        })
                    }
                }
            }
            if (edgeMenu in 0 until m) {
                val edge = edgeMenu
                DropdownMenu(expanded = true, onDismissRequest = { edgeMenu = -1 }, offset = menuAnchor) {
                    if (type.weightMin < type.weightMax) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.builder_edit_weight)) }, onClick = {
                            edgeMenu = -1
                            keypadFor = edge
                        })
                    }
                    DropdownMenuItem(text = { Text(stringResource(Res.string.builder_delete_edge)) }, onClick = {
                        edgeMenu = -1
                        apply(GraphEditorMath.deleteEdge(current, edge))
                    })
                }
            }
            if (keypadFor in 0 until m) {
                val edge = keypadFor
                val e = graph.edges[edge]
                NumericKeypad(
                    title = "$label (${e.u}, ${e.v}).w",
                    initial = e.w.toLong(),
                    lo = type.weightMin.toLong(),
                    hi = type.weightMax.toLong(),
                    onDone = { v ->
                        keypadFor = -1
                        val w = v.coerceIn(type.weightMin.toLong(), type.weightMax.toLong()).toInt()
                        apply(GraphEditorMath.reweightEdge(current, edge, w, type))
                    },
                    onDismiss = { keypadFor = -1 },
                )
            }
        }
        // The hint follows the mode: in Move a drag moves the node, so it points at Link for connecting.
        if (interactive) BuilderMicroCue(stringResource(if (linkMode) Res.string.builder_graph_gestures_link else Res.string.builder_graph_gestures), Modifier.padding(top = 6.dp))
    }
}

/** The floating `[ Move | Link ]` segmented pill: a `bgElevated` track with the active half on `bgHover`. */
@Composable
private fun ModeSwitch(linkMode: Boolean, onMove: () -> Unit, onLink: () -> Unit) {
    Row(
        Modifier
            .height(CounterproofTokens.PillHeightCompact)
            .clip(CircleShape)
            .background(CounterproofColors.bgElevated)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeSegment(stringResource(Res.string.builder_mode_move), selected = !linkMode, onClick = onMove)
        ModeSegment(stringResource(Res.string.builder_mode_link), selected = linkMode, onClick = onLink)
    }
}

@Composable
private fun ModeSegment(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxHeight()
            .clip(CircleShape)
            .background(if (selected) CounterproofColors.bgHover else CounterproofColors.bgElevated)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = CounterproofTypography.uiCaption, color = if (selected) CounterproofColors.textPrimary else CounterproofColors.textSecondary)
    }
}

/** The last graph the layout was given, and the one the editor itself just emitted (to tell its own edits apart). */
private class GraphSeen {
    var last: ProbeValue.GraphV? = null
    var emitted: ProbeValue.GraphV? = null
}

internal val GRAPH_PAD = 24.dp
internal val EDGE_HIT = 12.dp
internal val LOOP_RADIUS = 8.dp

private fun previewType(weightMax: Int = 1, directed: Boolean = false) = ParamType.GraphP(1, 64, 256, directed, 1, weightMax, simple = true)

@Preview
@Composable
private fun GraphCanvasEditorTwoComponentsPreview() {
    // R17's reference shape: two components, (0, 1) and (2, 3).
    CounterproofPreviewTheme {
        GraphCanvasEditor(
            graph = ProbeValue.GraphV(4, listOf(EdgeV(0, 1), EdgeV(2, 3)), directed = false),
            type = previewType(),
            maxNodes = 16,
            label = "g",
            onChange = {},
            onCommit = {},
            reduceMotion = true,
            modifier = Modifier.background(CounterproofColors.bgSurface).padding(12.dp),
        )
    }
}

@Preview
@Composable
private fun GraphCanvasEditorWeightedPreview() {
    // R20's reference: a heavy direct edge 0-2 against the light path 0-1-2.
    CounterproofPreviewTheme {
        GraphCanvasEditor(
            graph = ProbeValue.GraphV(3, listOf(EdgeV(0, 2, 3), EdgeV(0, 1, 1), EdgeV(1, 2, 1)), directed = false),
            type = previewType(weightMax = 5),
            maxNodes = 16,
            label = "g",
            onChange = {},
            onCommit = {},
            highlight = setOf(0),
            reduceMotion = true,
            modifier = Modifier.background(CounterproofColors.bgSurface).padding(12.dp),
        )
    }
}

@Preview
@Composable
private fun GraphCanvasEditorDirectedPreview() {
    CounterproofPreviewTheme {
        GraphCanvasEditor(
            graph = ProbeValue.GraphV(5, listOf(EdgeV(0, 1), EdgeV(1, 2), EdgeV(2, 0), EdgeV(2, 3), EdgeV(3, 4)), directed = true),
            type = previewType(directed = true),
            maxNodes = 16,
            label = "g",
            onChange = {},
            onCommit = {},
            readOnly = true,
            modifier = Modifier.background(CounterproofColors.bgSurface).padding(12.dp),
        )
    }
}
