// The blueprint's file tree groups shrink passes by structure (SequencePasses, GraphPasses, TreePasses, ...).
@file:Suppress("ktlint:standard:filename")

package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue

/**
 * Pass 3, `contract-tree`, on parent arrays (`parent[0] = -1`, `0 <= parent[i] < i`):
 * 1. remove the highest-numbered node (always a leaf), then every other leaf, highest first;
 * 2. remove an inner node by attaching its children to its parent, highest first; the root goes only when it has
 *    a single child, which becomes the new root.
 * Nodes above the removed one are renumbered down by one, which keeps `parent[i] < i`.
 */
object ContractTree : ShrinkPass {
    override val name = "contract-tree"

    override fun candidates(probe: Probe, schema: InputSchema): Sequence<Probe> = sequence {
        for ((i, value) in probe.values.withIndex()) {
            if (value !is ProbeValue.TreeV) continue
            val parent = value.parent
            val n = parent.size
            if (n == 0) continue
            val children = IntArray(n)
            for (c in 1 until n) if (parent[c] in 0 until n) children[parent[c]]++
            yield(probe.with(i, ProbeValue.TreeV(parent.subList(0, n - 1))))
            for (x in n - 2 downTo 1) if (children[x] == 0) yield(probe.with(i, ProbeValue.TreeV(remove(parent, x))))
            for (x in n - 1 downTo 1) if (children[x] > 0) yield(probe.with(i, ProbeValue.TreeV(remove(parent, x))))
            if (n >= 2 && children[0] == 1) yield(probe.with(i, ProbeValue.TreeV(removeRoot(parent))))
        }
    }.admissible(probe, schema)

    /** Removes node `x >= 1`; its children move to its parent. */
    internal fun remove(parent: List<Int>, x: Int): List<Int> {
        val up = parent[x]
        val out = ArrayList<Int>(parent.size - 1)
        for (c in parent.indices) {
            if (c == x) continue
            val p = parent[c]
            out += when {
                p == x -> up
                p > x -> p - 1
                else -> p
            }
        }
        return out
    }

    /** Removes the root of a tree whose root has one child (necessarily node 1). */
    internal fun removeRoot(parent: List<Int>): List<Int> = List(parent.size - 1) { c -> if (c == 0) -1 else parent[c + 1] - 1 }
}
