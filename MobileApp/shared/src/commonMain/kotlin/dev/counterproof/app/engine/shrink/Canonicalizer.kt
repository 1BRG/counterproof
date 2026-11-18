package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue

/**
 * Pass 7, `shift-and-rank`: subtract the minimum from a whole array (moving it onto the legal value nearest zero), then
 * replace values by their rank among the distinct values, which preserves every comparison. Interval endpoints are
 * shifted and ranked jointly.
 */
object ShiftAndRank : ShrinkPass {
    override val name = "shift-and-rank"

    override fun candidates(probe: Probe, schema: InputSchema): Sequence<Probe> = sequence {
        for ((i, value) in probe.values.withIndex()) {
            val type = schema.params.getOrNull(i)?.type
            when (value) {
                is ProbeValue.IntArrV -> {
                    val t = type as? ParamType.IntArrP
                    val lo = t?.min?.toLong() ?: Int.MIN_VALUE.toLong()
                    val hi = t?.max?.toLong() ?: Int.MAX_VALUE.toLong()
                    for (c in canonicalForms(value.values.map { it.toLong() }, lo, hi)) yield(probe.with(i, ProbeValue.IntArrV(c.map { it.toInt() })))
                }

                is ProbeValue.LongArrV -> {
                    val t = type as? ParamType.LongArrP
                    for (c in canonicalForms(value.values, t?.min ?: Long.MIN_VALUE, t?.max ?: Long.MAX_VALUE)) yield(probe.with(i, ProbeValue.LongArrV(c)))
                }

                is ProbeValue.IntervalsV -> {
                    val t = type as? ParamType.IntervalsP
                    val lo = t?.min?.toLong() ?: Int.MIN_VALUE.toLong()
                    val hi = t?.max?.toLong() ?: Int.MAX_VALUE.toLong()
                    val flat = value.items.flatMap { listOf(it.start.toLong(), it.end.toLong()) }
                    for (c in canonicalForms(flat, lo, hi)) {
                        yield(probe.with(i, ProbeValue.IntervalsV(List(value.items.size) { k -> IntervalV(c[2 * k].toInt(), c[2 * k + 1].toInt()) })))
                    }
                }

                else -> Unit
            }
        }
    }.admissible(probe, schema)

    /** The shifted form, then the ranked form, of [values] within `[lo, hi]` (forms that leave the range are skipped). */
    internal fun canonicalForms(values: List<Long>, lo: Long, hi: Long): List<List<Long>> {
        if (values.isEmpty()) return emptyList()
        val base = nearZero(lo, hi)
        val out = ArrayList<List<Long>>()
        val min = values.min()
        if (min != base) {
            val shifted = values.map { shiftedValue(it, min, base) }
            if (shifted.all { it != null && it in lo..hi }) out += shifted.map { it!! }
        }
        val distinct = values.distinct().sorted()
        val rankOf = HashMap<Long, Long>() // lookup only
        distinct.forEachIndexed { r, v -> rankOf[v] = r.toLong() }
        val maxRank = (distinct.size - 1).toLong()
        if (base <= hi - maxRank) out += values.map { base + rankOf.getValue(it) }
        return out
    }

    /** `x - (min - base)`, or null on overflow. */
    private fun shiftedValue(x: Long, min: Long, base: Long): Long? {
        val offset = x - min // x >= min, so offset >= 0 unless it overflowed
        if (offset < 0) return null
        val r = base + offset
        return if (offset > 0 && r < base) null else r
    }
}

/**
 * Pass 8, `relabel`: renumber graph nodes in breadth-first order from node 0 (then from each unvisited node in order),
 * writing undirected edges with the smaller endpoint first; try the sorted form of each array. Kept only if
 * `ProbeSize` falls (as for every pass).
 */
object Relabel : ShrinkPass {
    override val name = "relabel"

    override fun candidates(probe: Probe, schema: InputSchema): Sequence<Probe> = sequence {
        for ((i, value) in probe.values.withIndex()) {
            when (value) {
                is ProbeValue.GraphV -> yield(probe.with(i, bfsRelabel(value)))
                is ProbeValue.IntArrV -> yield(probe.with(i, ProbeValue.IntArrV(value.values.sorted())))
                is ProbeValue.LongArrV -> yield(probe.with(i, ProbeValue.LongArrV(value.values.sorted())))
                else -> Unit
            }
        }
    }.admissible(probe, schema)

    internal fun bfsRelabel(g: ProbeValue.GraphV): ProbeValue.GraphV {
        val n = g.n
        if (n == 0) return g
        val adjacency = List(n) { ArrayList<Int>() }
        for (e in g.edges) {
            adjacency[e.u] += e.v
            adjacency[e.v] += e.u
        }
        val label = IntArray(n) { -1 }
        var next = 0
        val queue = IntArray(n)
        for (start in 0 until n) {
            if (label[start] >= 0) continue
            var head = 0
            var tail = 0
            label[start] = next++
            queue[tail++] = start
            while (head < tail) {
                val x = queue[head++]
                for (y in adjacency[x]) {
                    if (label[y] < 0) {
                        label[y] = next++
                        queue[tail++] = y
                    }
                }
            }
        }
        val edges = g.edges.map { e ->
            val u = label[e.u]
            val v = label[e.v]
            if (!g.directed && v < u) EdgeV(v, u, e.w) else EdgeV(u, v, e.w)
        }
        return ProbeValue.GraphV(n, edges, g.directed)
    }
}
