package dev.counterproof.app.engine.probe.brush

import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.edgeKey

/**
 * What a graph brush sees: the node count [n] (already within the schema bounds), the schema [type] and the generator.
 * Edges go through [add], which keeps every output valid for the schema: endpoints in `0 until n`, at most `maxEdges`
 * edges (later edges are dropped), weights in `weightMin..weightMax`, and no self-loop or duplicate (by [edgeKey], so
 * `(u, v)` and `(v, u)` are one edge when undirected). Only the `random` brush relaxes the last rule, and only when
 * the schema is not `simple`.
 */
class GraphContext internal constructor(val n: Int, val type: ParamType.GraphP, val rng: Rng, private val allowMulti: Boolean = false) {
    private val edges = ArrayList<EdgeV>()
    private val seen = HashSet<Long>()

    /** Edges added so far, in insertion order (which is the graph's adjacency order). */
    val size: Int get() = edges.size

    /** True once `maxEdges` edges are in the graph. */
    val full: Boolean get() = edges.size >= type.maxEdges

    /** The most edges a simple graph on [n] nodes can hold: `n(n-1)/2` undirected, `n(n-1)` directed. */
    val pairCount: Long get() = n.toLong() * (n - 1).coerceAtLeast(0) / (if (type.directed) 1 else 2)

    /** A weight for a new edge: [ParamType.GraphP.weightMin] when the range is a point (no draw), else uniform. */
    fun weight(): Int = if (type.weightMin >= type.weightMax) type.weightMin else rng.nextInt(type.weightMin, type.weightMax)

    /** Adds `(u, v, w)`; false (and nothing added) when full, out of range, a loop or a duplicate. */
    fun add(u: Int, v: Int, w: Int = weight()): Boolean {
        if (full || u !in 0 until n || v !in 0 until n) return false
        val key = edgeKey(u, v, type.directed)
        if (!allowMulti && (u == v || key in seen)) return false
        seen += key
        edges += EdgeV(u, v, w.coerceIn(type.weightMin, maxOf(type.weightMin, type.weightMax)))
        return true
    }

    /**
     * Adds up to [count] edges between random distinct nodes accepted by [allowed] (oriented `min -> max`). Random
     * draws come first; when [guaranteed], a scan in pair order tops up whatever the draws missed.
     */
    fun addRandomEdges(count: Int, guaranteed: Boolean = false, allowed: (Int, Int) -> Boolean = { _, _ -> true }): Int {
        if (n < 2 || count <= 0) return 0
        var added = 0
        var attempts = 8 * count + 16
        while (added < count && attempts-- > 0 && !full) {
            val a = rng.nextInt(n)
            val b = rng.nextInt(n)
            if (a == b) continue
            val u = minOf(a, b)
            val v = maxOf(a, b)
            if (allowed(u, v) && add(u, v)) added++
        }
        if (guaranteed) {
            for (u in 0 until n) {
                for (v in u + 1 until n) {
                    if (added >= count || full) return added
                    if (allowed(u, v) && add(u, v)) added++
                }
            }
        }
        return added
    }

    /** A random recursive spanning tree on nodes `from until to`: node `i` hangs off a uniform earlier node. */
    fun randomTree(from: Int = 0, to: Int = n) {
        for (i in from + 1 until to) add(from + rng.nextInt(i - from), i)
    }

    /** The path `from - from+1 - ... - (to-1)`. */
    fun path(from: Int = 0, to: Int = n) {
        for (i in from + 1 until to) add(i - 1, i)
    }

    internal fun build(): ProbeValue.GraphV = ProbeValue.GraphV(n, edges.toList(), type.directed)
}

/**
 * A generator for a `GraphP` parameter. The node count is `size` clamped to `minNodes..maxNodes`; everything else
 * the [GraphContext] enforces, so the result passes `SchemaValidator` without repair.
 */
class GraphBrush(
    override val id: String,
    override val label: String,
    private val generate: GraphContext.() -> Unit,
) : Brush {
    override fun appliesTo(type: ParamType): Boolean = type is ParamType.GraphP

    override fun apply(current: ProbeValue, type: ParamType, size: Int, rng: Rng): ProbeValue {
        if (type !is ParamType.GraphP) return current
        return GraphBrushes.context(type, size, rng).apply(generate).build()
    }
}

/**
 * The ten graph shapes of blueprint Section 4.2. Edges are oriented from the lower to the higher node except where a
 * shape needs otherwise (`cycle`'s closing edge `n-1 -> 0`, the triangle's `3 -> 1`), so `dag-layered` is acyclic when
 * the schema is directed. Weights are drawn from the schema range (no draw for an unweighted schema), except
 * `heavy-direct-edge`, which pins them. Shapes other than `connected`, `tree-plus-k`, `dag-layered` and `bipartite`
 * use the [Rng] only for weights.
 */
object GraphBrushes {
    val all: List<Brush> = listOf(
        // A random recursive spanning tree, then up to n / 2 random extra edges.
        GraphBrush("connected", "Connected") {
            randomTree()
            if (n >= 3) addRandomEdges(rng.nextInt(0, n / 2))
        },
        // A spanning tree plus k >= 1 extra edges (k <= max(1, n / 4)): each extra edge closes a cycle.
        GraphBrush("tree-plus-k", "Tree + k") {
            randomTree()
            if (n >= 3) addRandomEdges(rng.nextInt(1, maxOf(1, n / 4)), guaranteed = true)
        },
        // Contiguous layers; each later node gets one edge from an earlier layer, plus random forward edges.
        GraphBrush("dag-layered", "Layered DAG") {
            if (n >= 2) {
                val layers = layerCount(n)
                for (v in 1 until n) {
                    val lv = layerOf(v, n, layers)
                    if (lv == 0) continue
                    val firstOfLayer = (0..v).first { layerOf(it, n, layers) == lv }
                    add(rng.nextInt(firstOfLayer), v)
                }
                addRandomEdges(rng.nextInt(0, n / 2)) { u, v -> layerOf(u, n, layers) < layerOf(v, n, layers) }
            }
        },
        // Even nodes on one side, odd on the other; each node links to a random earlier node of the other side.
        GraphBrush("bipartite", "Bipartite") {
            for (v in 1 until n) {
                val u = rng.nextInt(v)
                add(if ((u + v) % 2 == 1) u else v - 1, v)
            }
            if (n >= 4) addRandomEdges(rng.nextInt(0, n / 2)) { u, v -> (u + v) % 2 == 1 }
        },
        // Every pair, in lexicographic order, until maxEdges.
        GraphBrush("complete", "Complete") {
            for (u in 0 until n) {
                for (v in 0 until n) {
                    if (full) return@GraphBrush
                    if (u != v && (type.directed || u < v)) add(u, v)
                }
            }
        },
        // 0 - 1 - ... - (n-1) - 0; a single edge for n = 2.
        GraphBrush("cycle", "Cycle") {
            path()
            if (n >= 3) add(n - 1, 0)
        },
        // Two paths, 0 until h and h until n (h = ceil(n / 2)), with no edge between them.
        GraphBrush("two-components", "Two components") {
            val h = (n + 1) / 2
            path(0, h)
            path(h, n)
        },
        // Node 0 alone; nodes 1 until n on one path.
        GraphBrush("isolated-node", "Isolated node") { path(1, n) },
        // n >= 4: node 0 alone, triangle 1-2-3, then a tail 3 - 4 - ... - (n-1): m = n - 1. n = 3: the triangle 0-1-2.
        GraphBrush("triangle-plus-isolated", "Triangle + isolated") {
            when {
                n == 3 -> {
                    add(0, 1)
                    add(1, 2)
                    add(2, 0)
                }

                n >= 4 -> {
                    add(1, 2)
                    add(2, 3)
                    add(3, 1)
                    for (i in 4 until n) add(i - 1, i)
                }
            }
        },
        // The direct edge 0 -> n-1 at weightMax first (a first-arrival search fixes it), then the light path at weightMin.
        GraphBrush("heavy-direct-edge", "Heavy direct edge") {
            if (n >= 2) add(0, n - 1, type.weightMax)
            if (n >= 3) for (i in 1 until n) add(i - 1, i, type.weightMin)
        },
    )

    /** Layers of `dag-layered` on [n] nodes: about three nodes each, at least two once there are two nodes. */
    fun layerCount(n: Int): Int = minOf(n, maxOf(2, (n + 2) / 3)).coerceAtLeast(1)

    /** The layer of node [v]: contiguous blocks, so `layerOf` never decreases with the node number. */
    fun layerOf(v: Int, n: Int, layers: Int): Int = if (n <= 0) 0 else (v.toLong() * layers / n).toInt()

    internal fun context(type: ParamType.GraphP, size: Int, rng: Rng, allowMulti: Boolean = false): GraphContext {
        val lo = type.minNodes.coerceAtLeast(0)
        return GraphContext(size.coerceIn(lo, type.maxNodes.coerceAtLeast(lo)), type, rng, allowMulti)
    }

    /**
     * The `random` graph: up to `min(maxEdges, 2n)` uniform edges with uniform weights. When the schema is not
     * `simple`, loops and repeated edges are allowed, so non-simple schemas see them too.
     */
    fun random(type: ParamType.GraphP, size: Int, rng: Rng): ProbeValue.GraphV {
        val ctx = context(type, size, rng, allowMulti = !type.simple)
        val n = ctx.n
        if (n == 0) return ctx.build()
        val target = rng.nextInt(0, minOf(type.maxEdges.toLong(), 2L * n).toInt().coerceAtLeast(0))
        var attempts = 4 * target + 16
        while (ctx.size < target && attempts-- > 0) ctx.add(rng.nextInt(n), rng.nextInt(n))
        return ctx.build()
    }
}
