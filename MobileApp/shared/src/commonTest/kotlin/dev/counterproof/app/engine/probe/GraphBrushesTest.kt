package dev.counterproof.app.engine.probe

import dev.counterproof.app.engine.probe.brush.BrushRegistry
import dev.counterproof.app.engine.probe.brush.GraphBrushes
import dev.counterproof.app.engine.probe.brush.RandomBrush
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The ten graph brushes of blueprint Section 4.2 and `random` on `GraphP`: schema-valid output for every node count,
 * both orientations, simple and multigraph schemas, tight edge caps and weight ranges; the structural property each
 * brush promises; determinism; registry order.
 */
class GraphBrushesTest {
    private val ids = listOf(
        "connected", "tree-plus-k", "dag-layered", "bipartite", "complete", "cycle", "two-components", "isolated-node",
        "triangle-plus-isolated", "heavy-direct-edge",
    )
    private val sizes = 0..16

    private fun schema(directed: Boolean = false, simple: Boolean = true, maxEdges: Int = 256, wMin: Int = 1, wMax: Int = 1, minNodes: Int = 0) = ParamType.GraphP(minNodes, 64, maxEdges, directed, wMin, wMax, simple)

    private val schemas: List<ParamType.GraphP> = listOf(
        schema(),
        schema(directed = true),
        schema(simple = false),
        schema(directed = true, simple = false),
        schema(wMin = 1, wMax = 5),
        schema(directed = true, wMin = -3, wMax = 7),
        schema(maxEdges = 0),
        schema(maxEdges = 1),
        schema(maxEdges = 3, wMin = 2, wMax = 2),
    )

    private fun graph(id: String, n: Int, t: ParamType.GraphP = schema(), seed: Long = 42L): ProbeValue.GraphV {
        val brush = assertNotNull(BrushRegistry.byId(id), id)
        assertTrue(brush.appliesTo(t), "$id applies to graphs")
        return brush.apply(t.defaultValue(), t, n, Rng(seed)) as ProbeValue.GraphV
    }

    private fun components(g: ProbeValue.GraphV): Int {
        val parent = IntArray(g.n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            return r
        }
        var count = g.n
        for (e in g.edges) {
            val a = find(e.u)
            val b = find(e.v)
            if (a != b) {
                parent[a] = b
                count--
            }
        }
        return count
    }

    private fun degree(g: ProbeValue.GraphV, x: Int): Int = g.edges.count { it.u == x } + g.edges.count { it.v == x }

    private fun isBipartite(g: ProbeValue.GraphV): Boolean {
        val color = IntArray(g.n) { -1 }
        for (s in 0 until g.n) {
            if (color[s] >= 0) continue
            color[s] = 0
            val queue = ArrayDeque(listOf(s))
            while (queue.isNotEmpty()) {
                val x = queue.removeFirst()
                for (e in g.edges) {
                    val y = when (x) {
                        e.u -> e.v
                        e.v -> e.u
                        else -> continue
                    }
                    if (color[y] < 0) {
                        color[y] = 1 - color[x]
                        queue += y
                    } else if (color[y] == color[x]) {
                        return false
                    }
                }
            }
        }
        return true
    }

    @Test
    fun everyBrushIsSchemaValidForEveryNodeCountAndSchema() {
        assertEquals(ids, GraphBrushes.all.map { it.id })
        for (t in schemas) {
            for (id in ids + "random") {
                for (n in sizes) {
                    val g = graph(id, n, t)
                    assertEquals(n, g.n, "$id at $n on $t")
                    assertEquals(t.directed, g.directed)
                    assertEquals(ValidationResult.Valid, SchemaValidator.validateValue(g, t), "$id at $n on $t: $g")
                    assertTrue(g.edges.size <= t.maxEdges, "$id at $n on $t")
                    assertTrue(g.edges.all { it.w in t.weightMin..t.weightMax }, "$id at $n on $t: weights")
                    assertEquals(g, Repairer.repairValue(g, t), "$id at $n on $t needs no repair")
                }
            }
        }
    }

    @Test
    fun nodeCountsAreClampedToTheSchema() {
        val t = ParamType.GraphP(2, 9, 40, false, 1, 1, true)
        for (id in ids + "random") {
            assertEquals(9, graph(id, 500, t).n, id)
            assertEquals(2, graph(id, 0, t).n, id)
        }
    }

    @Test
    fun connectedAndTreePlusKAreConnectedAndTreePlusKHasACycle() {
        for (t in listOf(schema(), schema(directed = true), schema(wMin = 1, wMax = 5))) {
            for (n in 1..16) {
                for (seed in 1L..4L) {
                    assertEquals(1, components(graph("connected", n, t, seed)), "connected at $n seed $seed")
                    val tk = graph("tree-plus-k", n, t, seed)
                    assertEquals(1, components(tk), "tree-plus-k at $n")
                    if (n >= 3) assertTrue(tk.edges.size >= n, "tree-plus-k at $n has an extra edge: ${tk.edges.size}")
                    assertTrue(tk.edges.size <= n - 1 + maxOf(1, n / 4), "tree-plus-k at $n: k <= max(1, n / 4)")
                }
            }
        }
        // With no room for an extra edge, tree-plus-k is just the spanning tree.
        assertEquals(15, graph("tree-plus-k", 16, schema(maxEdges = 15)).edges.size)
        assertEquals(3, graph("tree-plus-k", 3, schema()).edges.size, "n = 3: the only extra edge closes the triangle")
    }

    @Test
    fun dagLayeredPointsForwardAndIsWeaklyConnected() {
        for (t in listOf(schema(directed = true), schema())) {
            for (n in 1..16) {
                val g = graph("dag-layered", n, t)
                val layers = GraphBrushes.layerCount(n)
                for (e in g.edges) {
                    assertTrue(e.u < e.v, "dag-layered at $n: ${e.u} -> ${e.v}")
                    assertTrue(GraphBrushes.layerOf(e.u, n, layers) < GraphBrushes.layerOf(e.v, n, layers), "dag-layered at $n: same layer ${e.u}, ${e.v}")
                }
                // Every node outside layer 0 has an edge from an earlier layer; layer 0 nodes other than 0 may be roots.
                for (v in 0 until n) {
                    if (GraphBrushes.layerOf(v, n, layers) > 0) assertTrue(g.edges.any { it.v == v }, "dag-layered at $n: node $v has no in-edge")
                }
            }
        }
    }

    @Test
    fun bipartiteHasEdgesOnlyAcrossParitiesAndIsConnected() {
        for (n in 0..16) {
            for (seed in 1L..4L) {
                val g = graph("bipartite", n, schema(), seed)
                assertTrue(g.edges.all { (it.u + it.v) % 2 == 1 }, "bipartite at $n: $g")
                assertTrue(isBipartite(g))
                if (n >= 1) assertEquals(1, components(g), "bipartite at $n")
            }
        }
    }

    @Test
    fun completeHasEveryPairUpToTheCap() {
        for (n in 0..16) {
            assertEquals(n * (n - 1).coerceAtLeast(0) / 2, graph("complete", n).edges.size, "undirected $n")
            assertEquals(minOf(256, n * (n - 1).coerceAtLeast(0)), graph("complete", n, schema(directed = true)).edges.size, "directed $n")
        }
        assertEquals(listOf(EdgeV(0, 1), EdgeV(0, 2), EdgeV(1, 2)), graph("complete", 3).edges)
        assertEquals(listOf(EdgeV(0, 1), EdgeV(0, 2), EdgeV(0, 3)), graph("complete", 8, schema(maxEdges = 3)).edges)
        assertEquals(256, graph("complete", 64).edges.size)
    }

    @Test
    fun deterministicShapesAreExact() {
        assertEquals(emptyList(), graph("cycle", 1).edges)
        assertEquals(listOf(EdgeV(0, 1)), graph("cycle", 2).edges)
        assertEquals(listOf(EdgeV(0, 1), EdgeV(1, 2), EdgeV(2, 3), EdgeV(3, 0)), graph("cycle", 4).edges)
        assertEquals(listOf(EdgeV(0, 1), EdgeV(2, 3)), graph("two-components", 4).edges)
        assertEquals(listOf(EdgeV(1, 2), EdgeV(2, 3)), graph("isolated-node", 4).edges)
        assertEquals(listOf(EdgeV(1, 2), EdgeV(2, 3), EdgeV(3, 1)), graph("triangle-plus-isolated", 4).edges)
        assertEquals(listOf(EdgeV(0, 1), EdgeV(1, 2), EdgeV(2, 0)), graph("triangle-plus-isolated", 3).edges)
        assertEquals(emptyList(), graph("triangle-plus-isolated", 2).edges)
        val w = schema(wMin = 1, wMax = 5)
        assertEquals(listOf(EdgeV(0, 2, 5), EdgeV(0, 1, 1), EdgeV(1, 2, 1)), graph("heavy-direct-edge", 3, w).edges)
        assertEquals(listOf(EdgeV(0, 1, 5)), graph("heavy-direct-edge", 2, w).edges)
        assertEquals(listOf(EdgeV(0, 3, 5), EdgeV(0, 1, 1)), graph("heavy-direct-edge", 4, schema(maxEdges = 2, wMin = 1, wMax = 5)).edges)
        // Unweighted structured shapes ignore the seed.
        for (id in ids - setOf("connected", "tree-plus-k", "dag-layered", "bipartite")) {
            assertEquals(graph(id, 16, seed = 1L), graph(id, 16, seed = 2L), id)
        }
    }

    @Test
    fun componentShapesHaveTheirComponentCounts() {
        for (n in 0..16) {
            assertEquals(if (n == 0) 0 else 1, components(graph("cycle", n)), "cycle $n")
            assertEquals(minOf(n, 2), components(graph("two-components", n)), "two-components $n")
            assertEquals(minOf(n, 2), components(graph("isolated-node", n)), "isolated-node $n")
            if (n >= 1) assertEquals(0, degree(graph("isolated-node", n), 0), "isolated-node $n: node 0 alone")
            if (n >= 3) assertEquals(n, graph("cycle", n).edges.size, "cycle $n")
        }
        for (n in 4..16) {
            val g = graph("triangle-plus-isolated", n)
            assertEquals(n - 1, g.edges.size, "triangle-plus-isolated $n: m == n - 1")
            assertEquals(0, degree(g, 0))
            assertEquals(2, components(g))
            assertFalse(isBipartite(g), "the odd cycle 1-2-3")
        }
    }

    @Test
    fun heavyDirectEdgeOutweighsTheLightPath() {
        for (n in 3..16) {
            val t = schema(wMin = 1, wMax = n + 4)
            val g = graph("heavy-direct-edge", n, t)
            assertEquals(EdgeV(0, n - 1, n + 4), g.edges.first())
            val path = g.edges.drop(1)
            assertEquals(n - 1, path.size)
            assertTrue(path.sumOf { it.w } < g.edges.first().w, "n = $n: the path is lighter")
        }
        val directed = graph("heavy-direct-edge", 3, schema(directed = true, wMin = 1, wMax = 5))
        assertTrue(directed.directed && directed.edges.all { it.u < it.v })
    }

    @Test
    fun randomIsDeterministicPerSeedAndUsesMultiEdgesOnlyWhenAllowed() {
        val t = schema(wMin = 1, wMax = 9)
        assertEquals(graph("random", 12, t, 7L), graph("random", 12, t, 7L))
        assertNotEquals(graph("random", 12, t, 7L), graph("random", 12, t, 8L))
        for (id in listOf("connected", "tree-plus-k", "dag-layered", "bipartite")) {
            assertEquals(graph(id, 16, t, 3L), graph(id, 16, t, 3L), id)
        }
        val multi = schema(simple = false)
        val withRepeats = (1L..40L).any { seed ->
            val g = graph("random", 4, multi, seed)
            g.edges.any { it.u == it.v } || g.edges.map { minOf(it.u, it.v) to maxOf(it.u, it.v) }.let { it.size != it.distinct().size }
        }
        assertTrue(withRepeats, "a non-simple schema sees loops or repeated edges")
        assertTrue(RandomBrush.appliesTo(t))
    }

    @Test
    fun registryAppendsGraphBrushesAndKeepsEarlierOrders() {
        val all = BrushRegistry.all.map { it.id }
        assertEquals(all.distinct(), all, "brush ids are unique")
        assertEquals(ids, all.takeLast(ids.size), "graph brushes come last")
        assertEquals(listOf("random") + ids, BrushRegistry.forType(schema()).map { it.id })
        assertEquals(
            listOf("two-components", "connected", "isolated-node", "random", "tree-plus-k"),
            BrushRegistry.forType(schema(), listOf("two-components", "connected", "isolated-node")).map { it.id }.take(5),
        )
        for (other in listOf(ParamType.IntArrP(0, 8, 0, 9), ParamType.StrP("ab", 0, 8), ParamType.IntervalsP(0, 8, 0, 9), ParamType.TreeP(1, 8), ParamType.IntP(0, 9))) {
            assertTrue(BrushRegistry.forType(other).none { it.id in ids }, "$other")
        }
    }
}
