package dev.counterproof.app.engine.probe.brush

import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng

/** What a tree brush sees: the node count [n] (already within the schema bounds) and the generator. */
class TreeContext internal constructor(val n: Int, val rng: Rng)

/**
 * A generator for a `TreeP` parameter. Every output is a parent list with `parent[0] = -1` and `0 <= parent[i] < i`
 * (blueprint Section 4.2), so it is a valid rooted tree for any node count, including 0 and 1.
 */
class TreeBrush(
    override val id: String,
    override val label: String,
    private val generate: TreeContext.() -> List<Int>,
) : Brush {
    override fun appliesTo(type: ParamType): Boolean = type is ParamType.TreeP

    override fun apply(current: ProbeValue, type: ParamType, size: Int, rng: Rng): ProbeValue {
        if (type !is ParamType.TreeP) return current
        val n = size.coerceIn(type.minNodes.coerceAtLeast(0), type.maxNodes.coerceAtLeast(type.minNodes.coerceAtLeast(0)))
        return ProbeValue.TreeV(if (n == 0) emptyList() else TreeContext(n, rng).generate())
    }
}

/**
 * The six tree shapes of blueprint Section 4.2. All but `random-recursive` are deterministic in the node count, so the
 * Wind Tunnel's structured sweeps measure exactly one tree per size.
 */
object TreeBrushes {
    val all: List<Brush> = listOf(
        // A path: the deepest tree, parent[i] = i - 1.
        TreeBrush("bamboo", "Bamboo") { List(n) { it - 1 } },
        // Every node hangs off the root.
        TreeBrush("star", "Star") { List(n) { if (it == 0) -1 else 0 } },
        // A spine of the first ceil(n / 2) nodes; the remaining nodes are leaves dealt round-robin onto the spine.
        TreeBrush("caterpillar", "Caterpillar") {
            val spine = spineOf(n)
            List(n) { i -> if (i < spine) i - 1 else (i - spine) % spine }
        },
        // A complete binary heap: parent[i] = (i - 1) / 2.
        TreeBrush("balanced", "Balanced") { List(n) { if (it == 0) -1 else (it - 1) / 2 } },
        // A bamboo handle of max(1, n / 2) nodes with a star of the remaining nodes on its tip.
        TreeBrush("broom", "Broom") {
            val handle = handleOf(n)
            List(n) { i -> if (i < handle) i - 1 else handle - 1 }
        },
        // Each node picks a uniformly random earlier node: expected depth O(log n).
        TreeBrush("random-recursive", "Random recursive") { List(n) { if (it == 0) -1 else rng.nextInt(it) } },
    )

    /** The spine length of a caterpillar on [n] nodes: `ceil(n / 2)`, at least 1. */
    fun spineOf(n: Int): Int = ((n + 1) / 2).coerceAtLeast(1)

    /** The handle length of a broom on [n] nodes: `max(1, n / 2)`. */
    fun handleOf(n: Int): Int = maxOf(1, n / 2)
}
