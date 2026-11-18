package dev.counterproof.app.engine.run

import kotlinx.serialization.Serializable

/** Lanes grouped by behaviour; blocks are ordered by their smallest lane index, lanes ascending inside a block. */
@Serializable
data class Partition(val blocks: List<List<Int>>) {
    val signature: String get() = blocks.joinToString("|") { it.joinToString(",") }

    val isUnanimous: Boolean get() = blocks.size <= 1

    val lanes: List<Int> get() = blocks.flatten().sorted()

    /** The partition seen by [active] lanes only (empty blocks dropped, order kept). */
    fun restrictedTo(active: Set<Int>): Partition = Partition(blocks.map { b -> b.filter { it in active } }.filter { it.isNotEmpty() })

    /** The largest block; ties go to the block with the lowest lane. */
    fun majority(): List<Int> {
        var best: List<Int> = emptyList()
        for (b in blocks) if (b.size > best.size) best = b
        return best
    }

    /** Index of the block holding [lane], or -1. */
    fun blockOf(lane: Int): Int = blocks.indexOfFirst { lane in it }

    /** Whether [a] and [b] fall into different blocks (both must be present). */
    fun separates(a: Int, b: Int): Boolean {
        val ba = blockOf(a)
        val bb = blockOf(b)
        return ba >= 0 && bb >= 0 && ba != bb
    }

    companion object {
        val Empty = Partition(emptyList())

        /** Groups the [runs] of [lanes] (all runs when null) with [BehaviourSignature.same]. */
        fun of(runs: List<LaneRun>, lanes: Collection<Int>? = null): Partition {
            val reps = ArrayList<LaneRun>()
            val blocks = ArrayList<MutableList<Int>>()
            for (run in runs.sortedBy { it.lane }) {
                if (lanes != null && run.lane !in lanes) continue
                val i = reps.indexOfFirst { BehaviourSignature.same(it, run) }
                if (i >= 0) {
                    blocks[i] += run.lane
                } else {
                    reps += run
                    blocks += mutableListOf(run.lane)
                }
            }
            return Partition(blocks.map { it.toList() })
        }
    }
}
