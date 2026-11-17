package dev.counterproof.app.engine.probe.mutate

import dev.counterproof.app.engine.probe.Rng

/**
 * Parent-array operators that keep `parent[0] = -1` and `0 <= parent[i] < i`, so no mutation can create a cycle:
 * reattach a node, turn a suffix into a path, turn a suffix into a star, add a leaf, remove a leaf.
 */
object TreeMutators {
    const val OPERATORS = 5

    fun mutate(parent: List<Int>, rng: Rng): List<Int> {
        val p = parent.toMutableList()
        val n = p.size
        val op = rng.nextInt(OPERATORS)
        if (n == 0) return listOf(-1)
        if (n == 1 && op != 4) return p + 0
        when (op) {
            0 -> {
                val i = rng.nextInt(1, n - 1)
                p[i] = rng.nextInt(i)
            }

            1 -> {
                val k = rng.nextInt(1, n - 1)
                for (x in k until n) p[x] = x - 1
            }

            2 -> {
                val k = rng.nextInt(1, n - 1)
                val root = rng.nextInt(k)
                for (x in k until n) p[x] = root
            }

            3 -> p += rng.nextInt(n)

            else -> return removeLeaf(p, rng)
        }
        return p
    }

    /** Removes a random leaf (never the root of a multi-node tree) and renumbers the nodes above it. */
    private fun removeLeaf(p: List<Int>, rng: Rng): List<Int> {
        val n = p.size
        if (n <= 1) return emptyList()
        val hasChild = BooleanArray(n)
        for (i in 1 until n) hasChild[p[i]] = true
        val leaves = (1 until n).filter { !hasChild[it] }
        val x = rng.pick(leaves)
        val out = ArrayList<Int>(n - 1)
        for (i in 0 until n) {
            if (i == x) continue
            val q = p[i]
            out += if (q > x) q - 1 else q
        }
        return out
    }
}
