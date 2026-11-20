package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_add_child
import dev.counterproof.app.generated.resources.builder_add_child_to
import dev.counterproof.app.generated.resources.builder_chip_child
import dev.counterproof.app.generated.resources.builder_chip_remove_leaf
import dev.counterproof.app.generated.resources.builder_delete_node
import dev.counterproof.app.generated.resources.builder_description
import dev.counterproof.app.generated.resources.builder_remove_leaf
import dev.counterproof.app.generated.resources.builder_tree_empty
import dev.counterproof.app.generated.resources.builder_tree_state
import dev.counterproof.app.generated.resources.builder_tree_summary
import dev.counterproof.app.generated.resources.builder_view_only
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.max
import kotlin.math.min

/** Node positions of a tidy tree drawing: [xs] / [ys] per node, [depth] per node, the tree [height] and leaf count. */
internal class TreeLayout(val xs: FloatArray, val ys: FloatArray, val depth: IntArray, val height: Int, val leaves: Int) {
    val n: Int get() = xs.size
}

/**
 * The arithmetic of [TreeCanvasEditor], free of Compose so it is unit-tested: the tidy layered layout and the edits.
 * Every edit keeps the tree invariant `parent[0] == -1 && 0 <= parent[i] < i` (blueprint Section 4.2) and returns null
 * when it is refused.
 */
internal object TreeEditorMath {
    /** The parent of [i], defensively clamped into `0 until i` (and -1 for the root). */
    fun parentOf(parent: List<Int>, i: Int): Int = if (i == 0) -1 else parent[i].coerceIn(0, i - 1)

    fun depths(parent: List<Int>): IntArray {
        val d = IntArray(parent.size)
        for (i in 1 until parent.size) d[i] = d[parentOf(parent, i)] + 1
        return d
    }

    /** The longest root-to-leaf path in edges (0 for one node or none). */
    fun height(parent: List<Int>): Int = depths(parent).maxOrNull() ?: 0

    /** The largest number of edges at one node (children plus the parent edge). */
    fun maxDegree(parent: List<Int>): Int {
        val deg = IntArray(parent.size)
        for (i in 1 until parent.size) {
            deg[i]++
            deg[parentOf(parent, i)]++
        }
        return deg.maxOrNull() ?: 0
    }

    fun isValid(parent: List<Int>): Boolean = parent.isEmpty() || (parent[0] == -1 && (1 until parent.size).all { parent[it] in 0 until it })

    /**
     * The tidy layered drawing: depth sets y; x comes from a post-order leaf counter (leaves take consecutive slots in
     * depth-first order) with each parent centred over its first and last child. Nodes stay inside [pad] of the
     * edges, or at the centre when the canvas is smaller than that. No recursion, so a 2,048-node bamboo is safe.
     */
    fun layout(parent: List<Int>, width: Float, height: Float, pad: Float): TreeLayout {
        val n = parent.size
        if (n == 0) return TreeLayout(FloatArray(0), FloatArray(0), IntArray(0), 0, 0)
        val depth = depths(parent)
        // Children in index order, as compressed rows.
        val start = IntArray(n + 1)
        for (i in 1 until n) start[parentOf(parent, i) + 1]++
        for (i in 0 until n) start[i + 1] += start[i]
        val fill = start.copyOf()
        val kids = IntArray(max(n - 1, 0))
        for (i in 1 until n) {
            val p = parentOf(parent, i)
            kids[fill[p]++] = i
        }
        // Depth-first pre-order: leaves take slots 0, 1, 2, ...
        val slot = FloatArray(n)
        val stack = IntArray(n)
        var top = 0
        stack[top++] = 0
        var leaves = 0
        while (top > 0) {
            val v = stack[--top]
            if (start[v] == start[v + 1]) {
                slot[v] = leaves++.toFloat()
            } else {
                for (j in start[v + 1] - 1 downTo start[v]) stack[top++] = kids[j]
            }
        }
        // Parents centred over their children: children have larger indices, so a reverse sweep sees them first.
        for (v in n - 1 downTo 0) {
            if (start[v] != start[v + 1]) slot[v] = (slot[kids[start[v]]] + slot[kids[start[v + 1] - 1]]) / 2f
        }
        val maxDepth = depth.max()
        val left = min(pad, width / 2f)
        val spanX = max(width - 2f * left, 0f)
        val topY = min(pad, height / 2f)
        val spanY = max(height - 2f * topY, 0f)
        val xs = FloatArray(n) { left + (slot[it] + 0.5f) / leaves * spanX }
        val ys = FloatArray(n) { if (maxDepth == 0) height / 2f else topY + depth[it].toFloat() / maxDepth * spanY }
        return TreeLayout(xs, ys, depth, maxDepth, leaves)
    }

    /** True when [candidate] is [node] or one of its descendants. */
    fun inSubtree(parent: List<Int>, node: Int, candidate: Int): Boolean {
        var c = candidate
        while (c >= 0) {
            if (c == node) return true
            c = parentOf(parent, c)
        }
        return false
    }

    /** A new last node, a child of [target] (always valid: `target < newIndex`). An empty tree gets its root. */
    fun addChild(parent: List<Int>, target: Int, maxNodes: Int): List<Int>? {
        if (parent.size >= maxNodes) return null
        if (parent.isEmpty()) return listOf(-1)
        if (target !in parent.indices) return null
        return parent + target
    }

    /** Whether [reparent] would accept moving [node] under [newParent]. */
    fun canReparent(parent: List<Int>, node: Int, newParent: Int): Boolean = node in 1 until parent.size &&
        newParent in parent.indices &&
        newParent != node &&
        parentOf(parent, node) != newParent &&
        !inSubtree(parent, node, newParent)

    /**
     * Moves [node] (with its subtree) under [newParent], then renumbers breadth-first from the root so the invariant
     * holds again. Refuses the root, a no-op, and a parent inside [node]'s own subtree (which would make a cycle).
     */
    fun reparent(parent: List<Int>, node: Int, newParent: Int): List<Int>? {
        if (!canReparent(parent, node, newParent)) return null
        val links = IntArray(parent.size) { parentOf(parent, it) }
        links[node] = newParent
        return renumberBreadthFirst(links)
    }

    /**
     * Deletes [node]: its children move up to its parent, and the tree is renumbered breadth-first. Refuses the root
     * and a tree already at [minNodes].
     */
    fun deleteNode(parent: List<Int>, node: Int, minNodes: Int): List<Int>? {
        val n = parent.size
        if (node !in 1 until n || n <= minNodes) return null
        val links = IntArray(n) { parentOf(parent, it) }
        val up = links[node]
        for (c in node + 1 until n) if (links[c] == node) links[c] = up
        return renumberBreadthFirst(links, skip = node)
    }

    /** Drops the last node, which is always a leaf (its index is larger than any parent's). */
    fun removeLeaf(parent: List<Int>, minNodes: Int): List<Int>? = if (parent.isEmpty() || parent.size <= minNodes) null else parent.dropLast(1)

    /**
     * Renumbers a rooted tree given as arbitrary parent links (`links[0] == -1`, any order otherwise) breadth-first
     * from node 0, children in old-index order, leaving out [skip]. Returns null when some node is unreachable (a
     * cycle or a dangling link).
     */
    fun renumberBreadthFirst(links: IntArray, skip: Int = -1): List<Int>? {
        val n = links.size
        if (n == 0) return emptyList()
        val start = IntArray(n + 1)
        for (i in 1 until n) {
            if (i == skip) continue
            val p = links[i]
            if (p !in 0 until n || p == skip || p == i) return null
            start[p + 1]++
        }
        for (i in 0 until n) start[i + 1] += start[i]
        val fill = start.copyOf()
        val kids = IntArray(start[n])
        for (i in 1 until n) if (i != skip) kids[fill[links[i]]++] = i
        val newIndex = IntArray(n) { -1 }
        val order = IntArray(n)
        var head = 0
        var tail = 0
        order[tail++] = 0
        newIndex[0] = 0
        while (head < tail) {
            val v = order[head++]
            for (j in start[v] until start[v + 1]) {
                val c = kids[j]
                if (newIndex[c] >= 0) return null
                newIndex[c] = tail
                order[tail++] = c
            }
        }
        val expected = if (skip in 1 until n) n - 1 else n
        if (tail != expected) return null
        return List(tail) { k -> if (k == 0) -1 else newIndex[links[order[k]]] }
    }
}

/**
 * A tidy layered tree drawing (blueprint Section 7.2): depth sets y, a post-order leaf counter sets x with parents
 * centred over their children. No physics.
 *
 * - Drag from a node into empty space (farther than the hit radius from any node) to add a child to it; a dashed
 *   rubber band previews it.
 * - Drop a node on another to re-parent it (refused into its own subtree); the tree is renumbered breadth-first so
 *   `parent[i] < i` holds again.
 * - Long-press (right-click on desktop) a node for Add child and Delete node (its children move up). Tap selects a
 *   node for the "+ Child" chip.
 * - Pinch (Ctrl / Cmd + wheel on desktop) zooms; a chip resets it (a spring, or a snap with [reduceMotion]).
 * - [readOnly] for the Slice, rulings and the reduction theatre; [highlight] rings nodes by index. A tree larger than
 *   [ForceLayout.MAX_INTERACTIVE_NODES] shows a view-only summary card instead of a canvas.
 *
 * Positions and text layouts are built in `drawWithCache`; the draw lambda allocates nothing and reads the zoom and the
 * drag state, so a drag or pinch redraws without recomposing.
 */
@Composable
fun TreeCanvasEditor(
    parent: List<Int>,
    minNodes: Int,
    maxNodes: Int,
    label: String,
    onChange: (List<Int>) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    highlight: Set<Int> = emptySet(),
    reduceMotion: Boolean = false,
    height: Dp = 240.dp,
) {
    val n = parent.size
    val description = stringResource(Res.string.builder_description, label)
    val treeHeight = remember(parent) { TreeEditorMath.height(parent) }
    val state = if (n == 0) stringResource(Res.string.builder_tree_empty) else stringResource(Res.string.builder_tree_state, n, treeHeight)
    if (n > ForceLayout.MAX_INTERACTIVE_NODES) {
        val degree = remember(parent) { TreeEditorMath.maxDegree(parent) }
        ViewOnlySummary(
            description = description,
            state = state,
            summary = stringResource(Res.string.builder_tree_summary, n, treeHeight, degree),
            banner = stringResource(Res.string.builder_view_only, ForceLayout.MAX_INTERACTIVE_NODES),
            modifier = modifier,
        )
        return
    }
    val interactive = !readOnly
    val measurer = rememberTextMeasurer()
    val labelStyle = MonoType.caption.copy(color = BenchTokens.TextPrimary)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val current by rememberUpdatedState(parent)
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    val selected = remember { mutableIntStateOf(-1) }
    val zoom = remember { mutableFloatStateOf(1f) }
    val zoomed by remember { derivedStateOf { CanvasZoom.isZoomed(zoom.floatValue) } }
    val dragFrom = remember { mutableIntStateOf(-1) }
    val dragX = remember { mutableFloatStateOf(0f) }
    val dragY = remember { mutableFloatStateOf(0f) }
    // -1: no drop, -2: empty space (adds a child), >= 0: a valid new parent.
    val dropTarget = remember { mutableIntStateOf(-1) }
    var menuFor by remember { mutableIntStateOf(-1) }
    var menuAnchor by remember { mutableStateOf(DpOffset.Zero) }

    val addChildLabel = stringResource(Res.string.builder_add_child)
    val addTarget = selected.intValue.takeIf { it in 0 until n } ?: 0
    val addChildToLabel = stringResource(Res.string.builder_add_child_to, addTarget)
    val removeLeafLabel = stringResource(Res.string.builder_remove_leaf)
    val canAdd = n < maxNodes
    val canRemove = n > minNodes && n > 0

    fun apply(next: List<Int>?) {
        if (next == null) return
        if (selected.intValue >= next.size) selected.intValue = -1
        change(next)
        commit()
    }

    fun addChild() = apply(TreeEditorMath.addChild(current, selected.intValue.takeIf { it in current.indices } ?: 0, maxNodes))
    fun removeLeaf() = apply(TreeEditorMath.removeLeaf(current, minNodes))

    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .clipToBounds()
                    .semantics {
                        contentDescription = description
                        stateDescription = state
                        if (interactive) {
                            customActions = buildList {
                                if (canAdd) {
                                    add(
                                        CustomAccessibilityAction(if (n == 0) addChildLabel else addChildToLabel) {
                                            addChild()
                                            true
                                        },
                                    )
                                }
                                if (canRemove) {
                                    add(
                                        CustomAccessibilityAction(removeLeafLabel) {
                                            removeLeaf()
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
                                .wheelZoom(zoom)
                                .pointerInput(minNodes, maxNodes) {
                                    val padPx = TREE_PAD.toPx()
                                    val hitPx = NODE_HIT.toPx()
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val w = size.width.toFloat()
                                        val h = size.height.toFloat()
                                        val z = zoom.floatValue
                                        val snapshot = current
                                        val geo = TreeEditorMath.layout(snapshot, w, h, padPx)
                                        val radius = hitPx / CanvasZoom.clamp(z)
                                        val ax = CanvasZoom.toContent(down.position.x, w / 2f, z)
                                        val ay = CanvasZoom.toContent(down.position.y, h / 2f, z)
                                        val hit = GraphEditorMath.nodeAt(geo.xs, geo.ys, geo.n, ax, ay, radius)

                                        fun openMenu(node: Int) {
                                            val canDelete = node > 0 && snapshot.size > minNodes
                                            if (snapshot.size >= maxNodes && !canDelete) return
                                            selected.intValue = node
                                            menuAnchor = with(density) { DpOffset(down.position.x.toDp(), (down.position.y - h).toDp()) }
                                            menuFor = node
                                        }

                                        if (currentEvent.buttons.isSecondaryPressed) {
                                            if (hit >= 0) openMenu(hit)
                                            return@awaitEachGesture
                                        }
                                        val press = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                            awaitCanvasPress(down.id, down.position, claimDrag = hit >= 0)
                                        }
                                        when (press) {
                                            null -> if (hit >= 0) openMenu(hit)

                                            CanvasPress.Tap -> selected.intValue = if (hit >= 0 && hit != selected.intValue) hit else -1

                                            CanvasPress.Pinch -> trackPinch(zoom)

                                            CanvasPress.Cancel -> Unit

                                            CanvasPress.Drag -> {
                                                if (hit < 0) return@awaitEachGesture
                                                dragFrom.intValue = hit
                                                dragX.floatValue = ax
                                                dragY.floatValue = ay
                                                var released = false
                                                var target = -1
                                                try {
                                                    while (true) {
                                                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                                        // A torn-down gesture is no drop: nothing is re-parented or added.
                                                        if (c.isCancelUp()) break
                                                        c.consume()
                                                        val px = CanvasZoom.toContent(c.position.x, w / 2f, z)
                                                        val py = CanvasZoom.toContent(c.position.y, h / 2f, z)
                                                        dragX.floatValue = px
                                                        dragY.floatValue = py
                                                        val over = GraphEditorMath.nodeAt(geo.xs, geo.ys, geo.n, px, py, radius)
                                                        dropTarget.intValue = when {
                                                            over == hit -> -1
                                                            over >= 0 -> if (TreeEditorMath.canReparent(snapshot, hit, over)) over else -1
                                                            snapshot.size < maxNodes -> -2
                                                            else -> -1
                                                        }
                                                        if (!c.pressed) {
                                                            released = true
                                                            break
                                                        }
                                                    }
                                                } finally {
                                                    // Also when the gesture is torn down mid-drag (read-only, left the screen): no
                                                    // band or drop ring may stay drawn.
                                                    target = dropTarget.intValue
                                                    dragFrom.intValue = -1
                                                    dropTarget.intValue = -1
                                                }
                                                if (!released) return@awaitEachGesture
                                                when {
                                                    target >= 0 -> apply(TreeEditorMath.reparent(snapshot, hit, target))
                                                    target == -2 -> apply(TreeEditorMath.addChild(snapshot, hit, maxNodes))
                                                }
                                            }
                                        }
                                    }
                                }
                        },
                    )
                    .drawWithCache {
                        val padPx = TREE_PAD.toPx()
                        val geo = TreeEditorMath.layout(parent, size.width, size.height, padPx)
                        val xs = geo.xs
                        val ys = geo.ys
                        val links = IntArray(n) { TreeEditorMath.parentOf(parent, it) }
                        val marked = BooleanArray(n) { it in highlight } // `in` on a Set<Int> boxes; keep it out of the draw
                        val labels = Array(n) { measurer.measure(it.toString(), labelStyle) }
                        val r = NODE_RADIUS.toPx()
                        val edgeWidth = 1.5.dp.toPx()
                        val outline = Stroke(width = 1.5.dp.toPx())
                        val ring = Stroke(width = 2.5.dp.toPx())
                        val bandWidth = 1.5.dp.toPx()
                        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
                        val pivot = Offset(size.width / 2f, size.height / 2f)
                        val rootColor = LaneColors.of(0)
                        onDrawBehind {
                            val z = CanvasZoom.clamp(zoom.floatValue)
                            val from = dragFrom.intValue
                            val sel = selected.intValue
                            val drop = dropTarget.intValue
                            withTransform({ scale(z, z, pivot) }) {
                                for (i in 1 until n) {
                                    val p = links[i]
                                    drawLine(BenchTokens.TextMuted, Offset(xs[p], ys[p]), Offset(xs[i], ys[i]), strokeWidth = edgeWidth)
                                }
                                if (from in 0 until n) {
                                    val color = if (drop == -1) BenchTokens.TextMuted else BenchTokens.TextPrimary
                                    drawLine(color, Offset(xs[from], ys[from]), Offset(dragX.floatValue, dragY.floatValue), strokeWidth = bandWidth, pathEffect = dash)
                                    if (drop == -2) drawCircle(BenchTokens.TextPrimary, r, Offset(dragX.floatValue, dragY.floatValue), style = outline)
                                }
                                for (i in 0 until n) {
                                    val c = Offset(xs[i], ys[i])
                                    drawCircle(if (i == sel || i == from) BenchTokens.Grid else BenchTokens.SurfaceRaised, r, c)
                                    drawCircle(if (i == 0) rootColor else BenchTokens.TextMuted, r, c, style = outline)
                                    if (i == drop) drawCircle(BenchTokens.TextPrimary, r + 4f, c, style = ring)
                                    if (marked[i]) drawCircle(BenchTokens.Signal, r + 2f, c, style = ring)
                                    val t = labels[i]
                                    drawText(t, topLeft = Offset(xs[i] - t.size.width / 2f, ys[i] - t.size.height / 2f))
                                }
                            }
                        }
                    },
            )
            if (menuFor in 0 until n) {
                val node = menuFor
                DropdownMenu(expanded = true, onDismissRequest = { menuFor = -1 }, offset = menuAnchor) {
                    if (n < maxNodes) {
                        DropdownMenuItem(text = { Text(addChildLabel) }, onClick = {
                            menuFor = -1
                            apply(TreeEditorMath.addChild(current, node, maxNodes))
                        })
                    }
                    if (node > 0 && n > minNodes) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.builder_delete_node)) }, onClick = {
                            menuFor = -1
                            apply(TreeEditorMath.deleteNode(current, node, minNodes))
                        })
                    }
                }
            }
        }
        if (interactive) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (zoomed) ResetZoomChip { scope.launch { resetZoom(zoom, reduceMotion) } }
                if (canRemove) {
                    AssistChip(
                        onClick = { removeLeaf() },
                        label = { Text(stringResource(Res.string.builder_chip_remove_leaf), style = MonoType.caption, color = BenchTokens.TextPrimary) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = BenchTokens.Surface),
                    )
                }
                if (canAdd) {
                    AssistChip(
                        onClick = { addChild() },
                        label = { Text(stringResource(Res.string.builder_chip_child), style = MonoType.caption, color = BenchTokens.TextPrimary) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = BenchTokens.Surface),
                    )
                }
            }
        }
    }
}

internal val TREE_PAD = 24.dp
internal val NODE_RADIUS = 13.dp

/** Half of the 48 dp minimum touch target. */
internal val NODE_HIT = 24.dp

@Preview
@Composable
private fun TreeCanvasEditorPreview() {
    AppTheme(isDarkMode = true) {
        TreeCanvasEditor(
            parent = listOf(-1, 0, 0, 1, 1, 2, 2), // balanced, 7 nodes
            minNodes = 1,
            maxNodes = 12,
            label = "parent",
            onChange = {},
            onCommit = {},
            highlight = setOf(3),
            modifier = Modifier.background(BenchTokens.Surface).padding(12.dp),
        )
    }
}

@Preview
@Composable
private fun TreeCanvasEditorBambooPreview() {
    AppTheme(isDarkMode = true) {
        TreeCanvasEditor(
            parent = List(2048) { it - 1 },
            minNodes = 1,
            maxNodes = 2048,
            label = "parent",
            onChange = {},
            onCommit = {},
            readOnly = true,
            modifier = Modifier.background(BenchTokens.Surface).padding(12.dp),
        )
    }
}
