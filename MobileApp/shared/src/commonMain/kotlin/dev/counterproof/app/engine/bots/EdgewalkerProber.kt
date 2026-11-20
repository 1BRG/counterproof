package dev.counterproof.app.engine.bots

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Repairer
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.probe.ValidationResult
import dev.counterproof.app.engine.rating.RatingState
import dev.counterproof.app.engine.run.BenchEngine

/**
 * Boundary values and small structures, enumerated (blueprint Section 6.1). Each parameter gets a fixed boundary set
 * ([boundaryValues]): every value repaired to the schema and deduplicated in order. Phase A walks each parameter
 * through its set with the others held at their first value; Phase B covers every pair of values of every pair of
 * parameters. A probe already tried is never run twice. The order is fixed, so the seed changes nothing.
 */
class EdgewalkerProber(override val maxProbes: Int = Prober.DEFAULT_MAX_PROBES) : Prober {
    override val id: String = ID
    override val displayName: String = "Edgewalker"
    override val rigor: RatingState = Prober.provisional(1150.0)
    override val probesPerSecond: Double = 4.0

    override fun open(case: CompiledCase, engine: BenchEngine, seed: Long, lineagePair: Int?): ProberSession = if (!SearchSession.plays(case)) FinishedSession else Session(case, engine, maxProbes, lineagePair)

    private class Session(case: CompiledCase, engine: BenchEngine, maxProbes: Int, lineagePair: Int?) : SearchSession(case, engine, maxProbes, lineagePair) {
        override suspend fun SequenceScope<ProberStep>.search() {
            for ((probe, note) in enumerate(case.schema)) evaluate(probe, note)
        }
    }

    companion object {
        const val ID = "edgewalker"

        /** The fixed enumeration of [schema]: Phase A, then Phase B, each probe once, with a note naming it. */
        fun enumerate(schema: InputSchema): Sequence<Pair<Probe, String>> = sequence {
            val params = schema.params
            if (params.isEmpty()) return@sequence
            val sets = params.map { boundaryValues(it.type) }
            val firsts = sets.map { it.first().second }
            val seen = HashSet<Probe>() // membership only
            fun probeOf(vararg changes: Pair<Int, ProbeValue>): Probe {
                val values = firsts.toMutableList()
                for ((i, v) in changes) values[i] = v
                return Repairer.repair(Probe(values), schema)
            }
            // Phase A.
            for ((i, set) in sets.withIndex()) {
                for ((label, value) in set) {
                    val p = probeOf(i to value)
                    if (seen.add(p)) yield(p to "${params[i].name}: $label")
                }
            }
            // Phase B.
            for (i in params.indices) {
                for (j in i + 1 until params.size) {
                    for ((la, a) in sets[i]) {
                        for ((lb, b) in sets[j]) {
                            val p = probeOf(i to a, j to b)
                            if (seen.add(p)) yield(p to "${params[i].name}: $la · ${params[j].name}: $lb")
                        }
                    }
                }
            }
        }

        /** The boundary set of one parameter type: labelled values, valid and distinct, in a fixed order. Never empty. */
        fun boundaryValues(type: ParamType): List<Pair<String, ProbeValue>> {
            val raw: List<Pair<String, ProbeValue>> = when (type) {
                is ParamType.IntP -> scalars(type.min.toLong(), type.max.toLong()).map { (l, x) -> l to ProbeValue.IntV(x.toInt()) }
                is ParamType.LongP -> scalars(type.min, type.max).map { (l, x) -> l to ProbeValue.LongV(x) }
                ParamType.BoolP -> listOf("false" to ProbeValue.BoolV(false), "true" to ProbeValue.BoolV(true))
                is ParamType.IntArrP -> arrays(type.minLength, type.maxLength, type.min.toLong(), type.max.toLong()).map { (l, xs) -> l to ProbeValue.IntArrV(xs.map { it.toInt() }) }
                is ParamType.LongArrP -> arrays(type.minLength, type.maxLength, type.min, type.max).map { (l, xs) -> l to ProbeValue.LongArrV(xs) }
                is ParamType.StrP -> strings(type)
                is ParamType.IntervalsP -> intervals(type)
                is ParamType.TreeP -> trees(type)
                is ParamType.GraphP -> graphs(type)
            }
            val seen = HashSet<ProbeValue>() // membership only
            val out = ArrayList<Pair<String, ProbeValue>>()
            for ((label, value) in raw) {
                val repaired = Repairer.repairValue(value, type)
                if (SchemaValidator.validateValue(repaired, type) !is ValidationResult.Valid) continue
                if (seen.add(repaired)) out += label to repaired
            }
            if (out.isEmpty()) out += "default" to Repairer.repairValue(raw.firstOrNull()?.second ?: ProbeValue.BoolV(false), type)
            return out
        }

        /** `min`, `min + 1`, `-1`, `0`, `1`, `max - 1`, `max`, where in range. */
        private fun scalars(min: Long, max: Long): List<Pair<String, Long>> {
            val out = ArrayList<Pair<String, Long>>()
            fun add(label: String, x: Long?) {
                if (x != null && x in min..max) out += label to x
            }
            add("min", min)
            add("min + 1", if (min < Long.MAX_VALUE) min + 1 else null)
            add("-1", -1L)
            add("0", 0L)
            add("1", 1L)
            add("max - 1", if (max > Long.MIN_VALUE) max - 1 else null)
            add("max", max)
            return out
        }

        /** The lengths a sequence walks: `minLength`, `minLength + 1`, 2 and 3, inside the schema range, distinct. */
        private fun lengths(minLength: Int, maxLength: Int, extra: List<Int>): List<Int> = (listOf(minLength, minLength + 1) + extra).filter { it in minLength..maxLength && it >= 0 }.distinct()

        /** A run of `n` small consecutive values starting near zero, kept inside `lo..hi`. */
        private fun ascending(n: Int, lo: Long, hi: Long): List<Long> {
            if (n == 0) return emptyList()
            val zero = 0L.coerceIn(lo, hi)
            val start = if (hi - zero >= n - 1L || hi - zero < 0L) zero else maxOf(lo, hi - (n - 1L))
            return List(n) { minOf(hi, start + it) }
        }

        private fun arrays(minLength: Int, maxLength: Int, lo: Long, hi: Long): List<Pair<String, List<Long>>> {
            val zero = 0L.coerceIn(lo, hi)
            val other = if (zero < hi) {
                zero + 1
            } else if (zero > lo) {
                zero - 1
            } else {
                zero
            }
            val out = ArrayList<Pair<String, List<Long>>>()
            for (n in lengths(minLength, maxLength, listOf(2, 3))) {
                val up = ascending(n, lo, hi)
                out += "all-min × $n" to List(n) { lo }
                out += "all-max × $n" to List(n) { hi }
                out += "all-zero × $n" to List(n) { zero }
                out += "all-equal × $n" to List(n) { other }
                out += "sorted-up × $n" to up
                out += "sorted-down × $n" to up.reversed()
                out += "extremes × $n" to List(n) { if (it % 2 == 0) lo else hi }
                out += "two-values × $n" to List(n) { if (it < (n + 1) / 2) zero else other }
            }
            return out
        }

        private fun strings(type: ParamType.StrP): List<Pair<String, ProbeValue>> {
            val alphabet = type.alphabet.ifEmpty { "a" }
            val c0 = alphabet[0]
            val c1 = alphabet.firstOrNull { it != c0 } ?: c0
            val out = ArrayList<Pair<String, ProbeValue>>()
            for (n in lengths(type.minLength, type.maxLength, listOf(0, 1, 2)).sorted()) {
                out += "all-same × $n" to ProbeValue.StrV(c0.toString().repeat(n))
                out += "alternating × $n" to ProbeValue.StrV(buildString { repeat(n) { append(if (it % 2 == 0) c0 else c1) } })
                out += "alternating' × $n" to ProbeValue.StrV(buildString { repeat(n) { append(if (it % 2 == 0) c1 else c0) } })
            }
            return out
        }

        private fun intervals(type: ParamType.IntervalsP): List<Pair<String, ProbeValue>> {
            val lo = type.min.toLong()
            val hi = type.max.toLong()
            val out = ArrayList<Pair<String, ProbeValue>>()
            for (n in (listOf(type.minCount) + listOf(1, 2, 3)).filter { it in type.minCount..type.maxCount && it >= 0 }.distinct()) {
                // Shapes span at most 2n + 1 points from a base near zero, shifted down when the range ends sooner.
                val span = 2L * n + 1
                val zero = 0L.coerceIn(lo, hi)
                val base = if (hi - zero >= span) zero else maxOf(lo, hi - span)
                fun iv(s: Long, e: Long) = IntervalV(minOf(hi, base + s).toInt(), minOf(hi, base + e).toInt())
                out += "touching × $n" to ProbeValue.IntervalsV(List(n) { iv(it.toLong(), it + 1L) })
                out += "nested × $n" to ProbeValue.IntervalsV(List(n) { iv(it.toLong(), 2L * n - 1 - it) })
                out += "identical × $n" to ProbeValue.IntervalsV(List(n) { iv(0, 1) })
                out += "point × $n" to ProbeValue.IntervalsV(List(n) { iv(it.toLong(), it.toLong()) })
                out += "disjoint × $n" to ProbeValue.IntervalsV(List(n) { iv(2L * it, 2L * it + 1) })
            }
            return out
        }

        private fun trees(type: ParamType.TreeP): List<Pair<String, ProbeValue>> {
            val out = ArrayList<Pair<String, ProbeValue>>()
            for (n in (listOf(type.minNodes) + listOf(1, 2, 3, 4)).filter { it in type.minNodes..type.maxNodes && it >= 0 }.distinct()) {
                out += "bamboo × $n" to ProbeValue.TreeV(List(n) { it - 1 })
                out += "star × $n" to ProbeValue.TreeV(List(n) { if (it == 0) -1 else 0 })
            }
            return out
        }

        private fun graphs(type: ParamType.GraphP): List<Pair<String, ProbeValue>> {
            val w = type.weightMin
            fun g(n: Int, vararg edges: Pair<Int, Int>) = ProbeValue.GraphV(n, edges.map { (u, v) -> EdgeV(u, v, w) }, type.directed)
            fun path(n: Int, from: Int = 0) = (from + 1 until n).map { (it - 1) to it }.toTypedArray()
            val out = ArrayList<Pair<String, ProbeValue>>()
            for (n in (listOf(type.minNodes) + listOf(1, 2, 3, 4)).filter { it in type.minNodes..type.maxNodes && it >= 0 }.distinct()) {
                out += "empty × $n" to g(n)
                if (n >= 2) out += "single edge × $n" to g(n, 0 to 1)
                if (n >= 3) out += "path × $n" to g(n, *path(n))
                if (n >= 3) out += "triangle × $n" to g(n, 0 to 1, 1 to 2, 2 to 0)
                if (n >= 4) out += "two-components × $n" to g(n, 0 to 1, 2 to 3)
                if (n >= 3) out += "isolated-node × $n" to g(n, *path(n, from = 1))
                if (n >= 4) out += "triangle-plus-isolated × $n" to g(n, 1 to 2, 2 to 3, 3 to 1)
            }
            return out
        }
    }
}
