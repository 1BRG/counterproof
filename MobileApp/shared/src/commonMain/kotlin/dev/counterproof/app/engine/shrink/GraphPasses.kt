package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue

/** Pass 2a, `drop-edges`: remove edge blocks the way `drop-chunks` removes sequence blocks. */
object DropEdges : ShrinkPass {
    override val name = "drop-edges"

    override fun candidates(probe: Probe, schema: InputSchema): Sequence<Probe> = sequence {
        for ((i, value) in probe.values.withIndex()) {
            if (value !is ProbeValue.GraphV) continue
            val edges = value.edges
            for (block in alignedBlocks(edges.size)) {
                yield(probe.with(i, value.copy(edges = edges.subList(0, block.first) + edges.subList(block.last + 1, edges.size))))
            }
        }
    }.admissible(probe, schema)
}

/**
 * Pass 2b, `drop-nodes`: remove one node with its edges and renumber the nodes above it. Isolated nodes are tried
 * first, then leaves (degree 1), then the rest; lower node numbers first within each group.
 */
object DropNodes : ShrinkPass {
    override val name = "drop-nodes"

    override fun candidates(probe: Probe, schema: InputSchema): Sequence<Probe> = sequence {
        for ((i, value) in probe.values.withIndex()) {
            if (value !is ProbeValue.GraphV || value.n <= 0) continue
            val degree = IntArray(value.n)
            for (e in value.edges) {
                degree[e.u]++
                if (e.v != e.u) degree[e.v]++
            }
            val order = (0 until value.n).sortedWith(compareBy<Int> { group(degree[it]) }.thenBy { it })
            for (x in order) yield(probe.with(i, removeNode(value, x)))
        }
    }.admissible(probe, schema)

    private fun group(degree: Int): Int = when (degree) {
        0 -> 0
        1 -> 1
        else -> 2
    }

    internal fun removeNode(g: ProbeValue.GraphV, x: Int): ProbeValue.GraphV {
        fun renumber(v: Int) = if (v > x) v - 1 else v
        val edges = g.edges.filter { it.u != x && it.v != x }.map { EdgeV(renumber(it.u), renumber(it.v), it.w) }
        return ProbeValue.GraphV(g.n - 1, edges, g.directed)
    }
}
