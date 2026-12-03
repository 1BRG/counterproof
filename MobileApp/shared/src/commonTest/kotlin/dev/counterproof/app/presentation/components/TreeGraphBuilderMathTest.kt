package dev.counterproof.app.presentation.components

import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.presentation.components.builder.CanvasZoom
import dev.counterproof.app.presentation.components.builder.ForceLayout
import dev.counterproof.app.presentation.components.builder.GraphEditorMath
import dev.counterproof.app.presentation.components.builder.TreeEditorMath
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The arithmetic behind the tree and graph builders: the force layout, the tidy tree layout and every edit. */
class TreeGraphBuilderMathTest {
    private fun cycle(n: Int): List<EdgeV> = if (n < 2) emptyList() else List(n) { EdgeV(it, (it + 1) % n) }

    private fun ForceLayout.assertFinite(w: Float, h: Float) {
        for (i in 0 until n) {
            assertTrue(xs[i].isFinite() && ys[i].isFinite(), "node $i at (${xs[i]}, ${ys[i]})")
            assertTrue(xs[i] in 0f..maxOf(w, 0f) && ys[i] in 0f..maxOf(h, 0f), "node $i at (${xs[i]}, ${ys[i]}) outside $w x $h")
        }
    }

    // --- ForceLayout ---

    @Test
    fun forceLayoutWarmsUpTheSameWayWhateverTheCallOrder() {
        val a = ForceLayout().apply {
            setBounds(400f, 300f, 24f)
            setGraph(6, cycle(6))
        }
        val b = ForceLayout().apply {
            setGraph(6, cycle(6))
            setBounds(400f, 300f, 24f)
        }
        assertContentEquals(a.xs, b.xs)
        assertContentEquals(a.ys, b.ys)
        // Both ran the headless warm-up from the same ring.
        assertTrue(a.ticks in 1..ForceLayout.WARMUP_TICKS.toLong())
        assertEquals(a.ticks, b.ticks)
        // And the ticks stay in lock-step.
        repeat(20) {
            a.step()
            b.step()
        }
        assertContentEquals(a.xs, b.xs)
        assertContentEquals(a.ys, b.ys)
    }

    @Test
    fun forceLayoutConvergesAndSleeps() {
        val layout = ForceLayout().apply {
            setBounds(400f, 300f, 24f)
            setGraph(8, cycle(8) + EdgeV(0, 4))
        }
        assertTrue(layout.isAwake)
        val ticks = layout.settle()
        assertTrue(ticks < ForceLayout.SETTLE_TICKS, "settled in $ticks ticks")
        assertFalse(layout.isAwake)
        val before = layout.xs.copyOf()
        assertFalse(layout.step(), "a sleeping layout does not move")
        assertContentEquals(before, layout.xs)
        // An unchanged graph does not wake it; a new edge does.
        assertFalse(layout.setGraph(8, cycle(8) + EdgeV(0, 4)))
        assertFalse(layout.isAwake)
        assertTrue(layout.setGraph(8, cycle(8) + EdgeV(1, 5)))
        assertTrue(layout.isAwake)
    }

    @Test
    fun pinnedNodesNeverMove() {
        val layout = ForceLayout().apply {
            setBounds(400f, 300f, 24f)
            setGraph(5, cycle(5))
            pin(2, 60f, 70f)
        }
        layout.settle()
        assertEquals(60f, layout.xs[2])
        assertEquals(70f, layout.ys[2])
        assertTrue(layout.isPinned(2))
        layout.unpin(2)
        assertFalse(layout.isPinned(2))
        layout.settle()
        assertTrue(layout.xs[2] != 60f || layout.ys[2] != 70f, "an unpinned node moves again")
    }

    @Test
    fun forceLayoutKeepsFiniteCoordinatesForEverySize() {
        for (n in listOf(0, 1, 2, 16, 64)) {
            val layout = ForceLayout().apply {
                setBounds(360f, 260f, 24f)
                setGraph(n, cycle(n))
            }
            layout.settle()
            layout.assertFinite(360f, 260f)
            assertFalse(layout.isAwake, "n = $n")
        }
        // Coincident points (all pinned to one spot, then released) separate deterministically.
        val stacked = ForceLayout().apply {
            setBounds(300f, 300f, 24f)
            setGraph(3, emptyList())
            for (i in 0 until 3) pin(i, 150f, 150f)
            for (i in 0 until 3) unpin(i)
        }
        stacked.settle()
        stacked.assertFinite(300f, 300f)
        assertTrue(stacked.xs[0] != stacked.xs[1] || stacked.ys[0] != stacked.ys[1])
    }

    @Test
    fun forceLayoutSurvivesTinyCanvases() {
        for ((w, h) in listOf(0f to 0f, 10f to 10f, 47f to 300f, Float.NaN to 100f)) {
            val layout = ForceLayout().apply {
                setBounds(w, h, 24f)
                setGraph(16, cycle(16))
            }
            layout.settle()
            val sw = if (w.isFinite()) w else 0f
            layout.assertFinite(sw, h)
            layout.pin(0, -50f, 9999f)
            layout.assertFinite(sw, h)
        }
    }

    @Test
    fun survivingNodesKeepTheirPlacesAcrossEdits() {
        val layout = ForceLayout().apply {
            setBounds(400f, 300f, 24f)
            setGraph(4, cycle(4))
            settle()
        }
        val x3 = layout.xs[3]
        val y3 = layout.ys[3]
        layout.removeNode(1) // node 3 becomes node 2
        assertEquals(3, layout.n)
        assertEquals(x3, layout.xs[2])
        assertEquals(y3, layout.ys[2])
        layout.appendNode(100f, 120f)
        assertEquals(4, layout.n)
        assertTrue(layout.isPinned(3))
        assertEquals(100f, layout.xs[3])
        // setGraph with the same count keeps every position.
        val xs = layout.xs.copyOf()
        layout.setGraph(4, listOf(EdgeV(0, 3)))
        assertContentEquals(xs, layout.xs)
        assertEquals(2, layout.nodeAt(layout.xs[2] + 3f, layout.ys[2], 10f))
        assertEquals(-1, layout.nodeAt(-500f, -500f, 10f))
    }

    private fun ForceLayout.dist(a: Int, b: Int): Float {
        val dx = xs[a] - xs[b]
        val dy = ys[a] - ys[b]
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    /** Steps until asleep (at most [limit]), returning the largest single-step move of any node and direction reversals of [watch]. */
    private fun ForceLayout.runWatching(watch: Int, limit: Int = 2000): Pair<Float, Int> {
        var maxMove = 0f
        var reversals = 0
        var pdx = 0f
        var pdy = 0f
        var steps = 0
        while (isAwake && steps < limit) {
            val bx = xs.copyOf()
            val by = ys.copyOf()
            step()
            for (i in 0 until n) maxMove = maxOf(maxMove, kotlin.math.hypot(xs[i] - bx[i], ys[i] - by[i]))
            val dx = xs[watch] - bx[watch]
            val dy = ys[watch] - by[watch]
            if (dx * pdx + dy * pdy < 0f && kotlin.math.hypot(dx, dy) > 0.05f) reversals++
            pdx = dx
            pdy = dy
            steps++
        }
        assertFalse(isAwake, "asleep within $limit steps")
        return maxMove to reversals
    }

    @Test
    fun aNewEdgeGlidesItsEndpointsTogetherWithoutOvershoot() {
        val layout = ForceLayout().apply {
            setBounds(400f, 300f, 24f)
            setGraph(4, listOf(EdgeV(0, 1), EdgeV(2, 3)))
            settle()
        }
        val others = layout.xs.copyOf()
        val before = layout.dist(0, 2)
        assertTrue(layout.setGraph(4, listOf(EdgeV(0, 1), EdgeV(2, 3), EdgeV(0, 2))))
        // Positions are untouched by the edit itself: nothing resets.
        assertContentEquals(others, layout.xs)
        val (maxMove, reversals) = layout.runWatching(0)
        assertEquals(0, reversals, "overdamped: node 0 never swings back")
        assertTrue(maxMove < 4f, "no kick: at most $maxMove px in one step")
        assertTrue(layout.dist(0, 2) < before, "the new spring pulled the pair together")
    }

    @Test
    fun anAddedNodeSpawnsInAnOpenSpotAndSettlesCalmly() {
        val layout = ForceLayout().apply {
            setBounds(400f, 300f, 24f)
            setGraph(5, cycle(5))
            settle()
        }
        val kept = layout.xs.copyOf()
        layout.setGraph(6, cycle(5))
        for (i in 0 until 5) assertEquals(kept[i], layout.xs[i], "node $i keeps its place")
        val r = 24f * ForceLayout.NODE_RADIUS_PER_PADDING
        for (i in 0 until 5) assertTrue(layout.dist(5, i) > 4f * r, "spawned clear of node $i: ${layout.dist(5, i)}")
        val (maxMove, _) = layout.runWatching(5)
        assertTrue(maxMove < 4f, "no slam: at most $maxMove px in one step")
    }

    @Test
    fun aDraggedNodeIsHeldUnderThePointerWhileItsNeighboursFollow() {
        val layout = ForceLayout().apply {
            setBounds(400f, 300f, 24f)
            setGraph(3, listOf(EdgeV(0, 1)))
            settle()
        }
        assertFalse(layout.isAwake)
        val x1 = layout.xs[1]
        val y1 = layout.ys[1]
        val x2 = layout.xs[2]
        val y2 = layout.ys[2]
        // Drag node 0 to a far corner: it sits exactly under the pointer and node 1 follows on its spring.
        repeat(120) {
            layout.drag(0, 40f, 40f)
            assertTrue(layout.step(), "a held node keeps the layout awake")
            assertEquals(40f, layout.xs[0])
            assertEquals(40f, layout.ys[0])
        }
        val pulled = kotlin.math.hypot(layout.xs[1] - x1, layout.ys[1] - y1)
        val unlinked = kotlin.math.hypot(layout.xs[2] - x2, layout.ys[2] - y2)
        assertTrue(pulled > 20f, "the neighbour followed: $pulled px")
        assertTrue(unlinked < pulled, "an unlinked node is not pushed by the held one")
        layout.release(0)
        assertFalse(layout.isPinned(0))
        assertEquals(-1, layout.dragged)
        layout.settle()
        assertFalse(layout.isAwake)
    }

    @Test
    fun aStalledFrameIsCappedAndResetStartsOver() {
        val a = ForceLayout().apply {
            setBounds(400f, 300f, 24f)
            setGraph(6, cycle(6))
        }
        val b = ForceLayout().apply {
            setBounds(400f, 300f, 24f)
            setGraph(6, cycle(6))
        }
        a.step(5f) // a two-second hitch...
        b.step(ForceLayout.MAX_DT) // ...advances no further than the cap
        assertContentEquals(a.xs, b.xs)
        assertContentEquals(a.ys, b.ys)

        a.pin(2, 30f, 30f)
        a.reset(6, cycle(6))
        val fresh = ForceLayout().apply {
            setBounds(400f, 300f, 24f)
            setGraph(6, cycle(6))
        }
        assertFalse(a.isPinned(2), "a reset drops the pins")
        assertContentEquals(fresh.xs, a.xs, "a reset lays out from the same warmed-up ring as a fresh layout")
    }

    @Test
    fun smallEditsAreToldApartFromReplacements() {
        val g = ProbeValue.GraphV(4, listOf(EdgeV(0, 1), EdgeV(2, 3)), false)
        assertTrue(GraphEditorMath.isSmallEdit(g, g.copy(edges = g.edges + EdgeV(1, 2))))
        assertTrue(GraphEditorMath.isSmallEdit(g, g.copy(edges = listOf(EdgeV(0, 1)))))
        assertTrue(GraphEditorMath.isSmallEdit(g, g.copy(n = 5)))
        assertTrue(GraphEditorMath.isSmallEdit(g, g.copy(edges = listOf(EdgeV(0, 1, 4), EdgeV(2, 3)))), "a reweight")
        assertFalse(GraphEditorMath.isSmallEdit(g, g.copy(edges = emptyList())), "Clear")
        assertFalse(GraphEditorMath.isSmallEdit(g, ProbeValue.GraphV(6, cycle(6), false)), "another puzzle")
    }

    @Test
    fun canvasZoomMapsBackAndClamps() {
        assertEquals(150f, CanvasZoom.toContent(200f, 100f, 2f))
        assertEquals(200f, CanvasZoom.toScreen(150f, 100f, 2f))
        assertEquals(CanvasZoom.MAX, CanvasZoom.clamp(40f))
        assertEquals(CanvasZoom.MIN, CanvasZoom.clamp(0f))
        assertEquals(1f, CanvasZoom.clamp(Float.NaN))
        assertTrue(CanvasZoom.wheel(1f, -1f) > 1f)
        assertTrue(CanvasZoom.wheel(1f, 1f) < 1f)
    }

    // --- TreeEditorMath ---

    /** Every tree of [n] nodes: each `parent[i]` ranges over `0 until i`. */
    private fun allTrees(n: Int): List<List<Int>> {
        var out = listOf(listOf(-1))
        for (i in 1 until n) out = out.flatMap { t -> (0 until i).map { t + it } }
        return out
    }

    @Test
    fun tidyLayoutCentresParentsAndLayersByDepth() {
        val balanced = listOf(-1, 0, 0, 1, 1, 2, 2)
        val geo = TreeEditorMath.layout(balanced, 700f, 300f, 20f)
        assertEquals(2, geo.height)
        assertEquals(4, geo.leaves)
        for (i in 1 until balanced.size) assertTrue(geo.ys[i] > geo.ys[balanced[i]], "child $i below its parent")
        for (v in 0..2) {
            val kids = (0 until balanced.size).filter { balanced[it] == v }
            assertEquals((geo.xs[kids.first()] + geo.xs[kids.last()]) / 2f, geo.xs[v], 0.01f, "node $v centred")
        }
        // Leaves left to right in depth-first order, evenly spaced.
        assertTrue(geo.xs[3] < geo.xs[4] && geo.xs[4] < geo.xs[5] && geo.xs[5] < geo.xs[6])
        assertEquals(20f, geo.ys[0])
        assertEquals(280f, geo.ys[3])
        // Same depth, same y.
        assertEquals(geo.ys[1], geo.ys[2])
    }

    @Test
    fun tidyLayoutHandlesEdgeShapesAndTinyCanvases() {
        assertEquals(0, TreeEditorMath.layout(emptyList(), 100f, 100f, 20f).n)
        val one = TreeEditorMath.layout(listOf(-1), 100f, 80f, 20f)
        assertEquals(50f, one.xs[0])
        assertEquals(40f, one.ys[0])
        val bamboo = List(2048) { it - 1 }
        val deep = TreeEditorMath.layout(bamboo, 300f, 200f, 20f)
        assertEquals(2047, deep.height)
        assertTrue(deep.xs.all { it == deep.xs[0] })
        val star = List(64) { if (it == 0) -1 else 0 }
        val wide = TreeEditorMath.layout(star, 300f, 200f, 20f)
        assertEquals(63, wide.leaves)
        for ((w, h) in listOf(0f to 0f, 10f to 10f)) {
            val geo = TreeEditorMath.layout(listOf(-1, 0, 0, 1), w, h, 24f)
            for (i in 0 until geo.n) assertTrue(geo.xs[i].isFinite() && geo.ys[i].isFinite() && geo.xs[i] in 0f..w && geo.ys[i] in 0f..h)
        }
        assertEquals(2, TreeEditorMath.maxDegree(bamboo))
        assertEquals(63, TreeEditorMath.maxDegree(star))
        assertEquals(1, TreeEditorMath.height(star))
    }

    @Test
    fun addChildAppendsAValidLeaf() {
        assertEquals(listOf(-1), TreeEditorMath.addChild(emptyList(), 0, 4))
        assertEquals(listOf(-1, 0, 1), TreeEditorMath.addChild(listOf(-1, 0), 1, 4))
        assertNull(TreeEditorMath.addChild(listOf(-1, 0), 5, 4), "no such node")
        assertNull(TreeEditorMath.addChild(listOf(-1, 0, 0, 0), 0, 4), "at maxNodes")
        assertNull(TreeEditorMath.addChild(emptyList(), 0, 0))
    }

    @Test
    fun reparentRenumbersBreadthFirstAndRefusesCycles() {
        // Bamboo 0-1-2-3; move 3 under the root: BFS order 0, 1, 3, 2.
        assertEquals(listOf(-1, 0, 0, 1), TreeEditorMath.reparent(listOf(-1, 0, 1, 2), 3, 0))
        // Move 1 (with child 2) under 3 in [-1, 0, 1, 0]: BFS 0, 3, 1, 2.
        assertEquals(listOf(-1, 0, 1, 2), TreeEditorMath.reparent(listOf(-1, 0, 1, 0), 1, 3))
        assertNull(TreeEditorMath.reparent(listOf(-1, 0, 1, 2), 0, 3), "the root stays the root")
        assertNull(TreeEditorMath.reparent(listOf(-1, 0, 1, 2), 2, 2), "not under itself")
        assertNull(TreeEditorMath.reparent(listOf(-1, 0, 1, 2), 1, 3), "not into its own subtree")
        assertNull(TreeEditorMath.reparent(listOf(-1, 0, 1, 2), 2, 1), "already its parent")
        assertFalse(TreeEditorMath.canReparent(listOf(-1, 0, 1, 2), 1, 3))
        assertTrue(TreeEditorMath.canReparent(listOf(-1, 0, 1, 2), 3, 0))
        // Exhaustive: every reparent of every 5-node tree keeps the invariant and the node count.
        for (t in allTrees(5)) {
            for (node in t.indices) {
                for (np in t.indices) {
                    val r = TreeEditorMath.reparent(t, node, np) ?: continue
                    assertEquals(t.size, r.size)
                    assertTrue(TreeEditorMath.isValid(r), "$t: $node -> $np gave $r")
                    assertEquals(TreeEditorMath.height(t) >= 0, true)
                }
            }
        }
    }

    @Test
    fun deleteNodeReattachesChildrenAndRespectsMinNodes() {
        // [-1, 0, 1, 1]: delete 1; its children 2 and 3 move up to the root.
        assertEquals(listOf(-1, 0, 0), TreeEditorMath.deleteNode(listOf(-1, 0, 1, 1), 1, 1))
        // [-1, 0, 0, 1, 2]: delete 1; 3 joins the root after 2, BFS 0, 2, 3, 4.
        assertEquals(listOf(-1, 0, 0, 1), TreeEditorMath.deleteNode(listOf(-1, 0, 0, 1, 2), 1, 1))
        assertNull(TreeEditorMath.deleteNode(listOf(-1, 0, 1), 0, 1), "never the root")
        assertNull(TreeEditorMath.deleteNode(listOf(-1, 0, 1), 2, 3), "at minNodes")
        assertNull(TreeEditorMath.deleteNode(listOf(-1, 0, 1), 9, 1))
        for (t in allTrees(5)) {
            for (node in 1 until t.size) {
                val r = assertNotNull(TreeEditorMath.deleteNode(t, node, 1))
                assertEquals(t.size - 1, r.size)
                assertTrue(TreeEditorMath.isValid(r), "$t: delete $node gave $r")
            }
        }
        assertEquals(listOf(-1, 0), TreeEditorMath.removeLeaf(listOf(-1, 0, 1), 1))
        assertNull(TreeEditorMath.removeLeaf(listOf(-1), 1))
        assertNull(TreeEditorMath.renumberBreadthFirst(intArrayOf(-1, 2, 1)), "a cycle is unreachable")
    }

    // --- GraphEditorMath ---

    private val undirected = ParamType.GraphP(1, 64, 4, directed = false, weightMin = 1, weightMax = 5, simple = true)
    private val directed = undirected.copy(directed = true)
    private val multi = undirected.copy(simple = false, maxEdges = 8)

    private fun g(n: Int, vararg edges: Pair<Int, Int>, dir: Boolean = false) = ProbeValue.GraphV(n, edges.map { EdgeV(it.first, it.second) }, dir)

    @Test
    fun addAndDeleteNodesRenumberEdges() {
        assertEquals(3, GraphEditorMath.addNode(g(2), undirected, 16)?.n)
        assertNull(GraphEditorMath.addNode(g(16), undirected, 16), "builder limit")
        assertNull(GraphEditorMath.addNode(g(3), undirected.copy(maxNodes = 3), 16), "schema limit")
        val graph = ProbeValue.GraphV(4, listOf(EdgeV(0, 1, 2), EdgeV(1, 2, 3), EdgeV(2, 3, 4), EdgeV(3, 0, 5)), false)
        val d = assertNotNull(GraphEditorMath.deleteNode(graph, 1, undirected))
        assertEquals(3, d.n)
        assertEquals(listOf(EdgeV(1, 2, 4), EdgeV(2, 0, 5)), d.edges)
        assertNull(GraphEditorMath.deleteNode(g(1), 0, undirected), "at minNodes")
        assertNull(GraphEditorMath.deleteNode(g(3), 3, undirected))
    }

    @Test
    fun addEdgeHonoursSimpleDirectionAndMaxEdges() {
        val base = g(3, 0 to 1)
        assertEquals(EdgeV(1, 2, 1), GraphEditorMath.addEdge(base, 1, 2, undirected)?.edges?.last())
        assertNull(GraphEditorMath.addEdge(base, 1, 1, undirected), "self-loop on a simple graph")
        assertNull(GraphEditorMath.addEdge(base, 0, 1, undirected), "duplicate")
        assertNull(GraphEditorMath.addEdge(base, 1, 0, undirected), "reversed duplicate is the same undirected edge")
        assertNull(GraphEditorMath.addEdge(base, 0, 3, undirected), "no node 3")
        val dbase = g(3, 0 to 1, dir = true)
        assertNotNull(GraphEditorMath.addEdge(dbase, 1, 0, directed), "directed (1, 0) differs from (0, 1)")
        assertNull(GraphEditorMath.addEdge(dbase, 0, 1, directed))
        assertNotNull(GraphEditorMath.addEdge(base, 1, 1, multi), "loops on a multigraph")
        assertNotNull(GraphEditorMath.addEdge(base, 0, 1, multi), "repeats on a multigraph")
        val full = g(3, 0 to 1, 1 to 2, 0 to 2, 2 to 0)
        assertNull(GraphEditorMath.addEdge(full, 1, 1, multi.copy(maxEdges = 4)), "maxEdges")
        assertEquals(3, GraphEditorMath.addEdge(base, 1, 2, undirected.copy(weightMin = 3, weightMax = 7))?.edges?.last()?.w, "default weight clamped")
    }

    @Test
    fun edgeEditsClampAndRemove() {
        val base = g(3, 0 to 1, 1 to 2)
        assertEquals(5, GraphEditorMath.reweightEdge(base, 1, 99, undirected)?.edges?.get(1)?.w)
        assertEquals(1, GraphEditorMath.reweightEdge(base, 0, -4, undirected)?.edges?.get(0)?.w)
        assertNull(GraphEditorMath.reweightEdge(base, 2, 3, undirected))
        assertEquals(listOf(EdgeV(1, 2)), GraphEditorMath.deleteEdge(base, 0)?.edges)
        assertNull(GraphEditorMath.deleteEdge(base, 5))
        assertEquals(emptyList(), GraphEditorMath.clearEdges(base)?.edges)
        assertNull(GraphEditorMath.clearEdges(g(2)))
        assertTrue(GraphEditorMath.showsWeights(base, undirected))
        assertFalse(GraphEditorMath.showsWeights(base, undirected.copy(weightMax = 1)))
    }

    @Test
    fun hitTestingFindsNodesAndEdges() {
        val xs = floatArrayOf(0f, 100f, 100f)
        val ys = floatArrayOf(0f, 0f, 100f)
        assertEquals(1, GraphEditorMath.nodeAt(xs, ys, 3, 95f, 4f, 10f))
        assertEquals(-1, GraphEditorMath.nodeAt(xs, ys, 3, 50f, 50f, 10f))
        assertEquals(2, GraphEditorMath.nodeAt(xs, ys, 3, 100f, 100f, 10f, exclude = 1))
        assertEquals(-1, GraphEditorMath.nodeAt(xs, ys, 3, 100f, 0f, 10f, exclude = 1))
        assertEquals(5f, GraphEditorMath.distanceToSegment(50f, 5f, 0f, 0f, 100f, 0f), 0.001f)
        assertEquals(5f, GraphEditorMath.distanceToSegment(-3f, 4f, 0f, 0f, 100f, 0f), 0.001f, "past an end: to the end")
        assertEquals(5f, GraphEditorMath.distanceToSegment(3f, 4f, 0f, 0f, 0f, 0f), 0.001f, "a point segment")
        val edges = listOf(EdgeV(0, 1), EdgeV(1, 2), EdgeV(2, 2))
        assertEquals(0, GraphEditorMath.edgeAt(xs, ys, 3, edges, 50f, 4f, 8f))
        assertEquals(1, GraphEditorMath.edgeAt(xs, ys, 3, edges, 104f, 50f, 8f))
        assertEquals(-1, GraphEditorMath.edgeAt(xs, ys, 3, edges, 50f, 50f, 8f))
        // The self-loop: a circle of radius 10 centred 20 above node 2.
        assertEquals(2, GraphEditorMath.edgeAt(xs, ys, 3, edges, 110f, 80f, 3f, loopRadius = 10f, loopLift = 20f))
    }
}
