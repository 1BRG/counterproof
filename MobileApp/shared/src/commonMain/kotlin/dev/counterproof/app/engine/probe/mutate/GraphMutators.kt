package dev.counterproof.app.engine.probe.mutate

import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng

/**
 * Graph operators: add an edge, remove an edge, rewire one endpoint, change a weight, add a node, merge two nodes.
 * Loops and duplicates they create in a `simple` graph are dropped by the repairer.
 */
object GraphMutators {
    const val OPERATORS = 6

    fun mutate(g: ProbeValue.GraphV, type: ParamType.GraphP, rng: Rng): ProbeValue.GraphV {
        val n = g.n
        val edges = g.edges.toMutableList()
        fun weight(): Int = rng.nextInt(type.weightMin, type.weightMax)
        var op = rng.nextInt(OPERATORS)
        if (n == 0) op = 4
        if (edges.isEmpty() && op in 1..3) op = 0
        when (op) {
            0 -> edges += EdgeV(rng.nextInt(n), rng.nextInt(n), weight())

            1 -> edges.removeAt(rng.nextInt(edges.size))

            2 -> {
                val i = rng.nextInt(edges.size)
                val e = edges[i]
                edges[i] = if (rng.nextBoolean()) e.copy(u = rng.nextInt(n)) else e.copy(v = rng.nextInt(n))
            }

            3 -> {
                val i = rng.nextInt(edges.size)
                val e = edges[i]
                val w = ScalarMutators.mutate(e.w.toLong(), type.weightMin.toLong(), type.weightMax.toLong(), 32, rng)
                edges[i] = e.copy(w = w.toInt())
            }

            4 -> {
                if (n > 0 && rng.nextBoolean()) edges += EdgeV(rng.nextInt(n), n, weight())
                return ProbeValue.GraphV(n + 1, edges, g.directed)
            }

            else -> {
                if (n < 2) return ProbeValue.GraphV(n + 1, edges, g.directed)
                val b = rng.nextInt(1, n - 1)
                val a = rng.nextInt(b)
                fun map(x: Int): Int = when {
                    x == b -> a
                    x > b -> x - 1
                    else -> x
                }
                return ProbeValue.GraphV(n - 1, edges.map { EdgeV(map(it.u), map(it.v), it.w) }, g.directed)
            }
        }
        return ProbeValue.GraphV(n, edges, g.directed)
    }
}
