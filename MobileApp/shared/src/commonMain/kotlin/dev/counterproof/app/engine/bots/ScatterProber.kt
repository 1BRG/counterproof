package dev.counterproof.app.engine.bots

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Repairer
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.rating.RatingState
import dev.counterproof.app.engine.run.BenchEngine

/**
 * Uniform random probes inside the schema, with no feedback (blueprint Section 6.1). Every parameter is drawn from its
 * whole range; sequence sizes are skewed small, `size = min + floor((max - min + 1) * u * u)` in integer arithmetic.
 * Each probe is repaired and run; nothing is learned between probes.
 */
class ScatterProber(override val maxProbes: Int = Prober.DEFAULT_MAX_PROBES) : Prober {
    override val id: String = ID
    override val displayName: String = "Scatter"
    override val rigor: RatingState = Prober.provisional(800.0)
    override val probesPerSecond: Double = 6.0

    override fun open(case: CompiledCase, engine: BenchEngine, seed: Long, lineagePair: Int?): ProberSession = if (!SearchSession.plays(case)) FinishedSession else Session(case, engine, maxProbes, lineagePair, seed)

    private class Session(case: CompiledCase, engine: BenchEngine, maxProbes: Int, lineagePair: Int?, seed: Long) : SearchSession(case, engine, maxProbes, lineagePair) {
        private val rng = Rng(seed)

        override suspend fun SequenceScope<ProberStep>.search() {
            var k = 0
            while (true) {
                k += 1
                evaluate(draw(case, rng), "uniform draw #$k")
            }
        }
    }

    companion object {
        const val ID = "scatter"

        /** The resolution of the skew draws: `u = a / SKEW_SCALE`. */
        private const val SKEW_SCALE = 1L shl 15

        /** One uniform probe for [case], repaired to its schema. */
        fun draw(case: CompiledCase, rng: Rng): Probe = Repairer.repair(Probe(case.schema.params.map { drawValue(it.type, rng) }), case.schema)

        /** `lo + floor((hi - lo + 1) * u * u)` with `u` uniform in `[0, 1)`: small sizes are likely, `hi` is reachable. */
        fun skewedSize(lo: Int, hi: Int, rng: Rng): Int {
            if (hi <= lo) return lo
            val span = hi.toLong() - lo.toLong() + 1L
            val a = rng.nextLong(0L, SKEW_SCALE - 1L)
            val b = rng.nextLong(0L, SKEW_SCALE - 1L)
            return (lo + span * a * b / (SKEW_SCALE * SKEW_SCALE)).toInt()
        }

        fun drawValue(type: ParamType, rng: Rng): ProbeValue = when (type) {
            is ParamType.IntP -> ProbeValue.IntV(rng.nextInt(type.min, type.max))

            is ParamType.LongP -> ProbeValue.LongV(rng.nextLong(type.min, type.max))

            ParamType.BoolP -> ProbeValue.BoolV(rng.nextBoolean())

            is ParamType.StrP -> {
                val n = skewedSize(type.minLength, type.maxLength, rng)
                val alphabet = type.alphabet.ifEmpty { "a" }
                ProbeValue.StrV(buildString(n) { repeat(n) { append(alphabet[rng.nextInt(alphabet.length)]) } })
            }

            is ParamType.IntArrP -> ProbeValue.IntArrV(List(skewedSize(type.minLength, type.maxLength, rng)) { rng.nextInt(type.min, type.max) })

            is ParamType.LongArrP -> ProbeValue.LongArrV(List(skewedSize(type.minLength, type.maxLength, rng)) { rng.nextLong(type.min, type.max) })

            is ParamType.IntervalsP -> ProbeValue.IntervalsV(
                List(skewedSize(type.minCount, type.maxCount, rng)) {
                    val a = rng.nextInt(type.min, type.max)
                    val b = rng.nextInt(type.min, type.max)
                    IntervalV(minOf(a, b), maxOf(a, b))
                },
            )

            is ParamType.TreeP -> {
                val n = skewedSize(type.minNodes, type.maxNodes, rng)
                ProbeValue.TreeV(List(n) { if (it == 0) -1 else rng.nextInt(it) })
            }

            is ParamType.GraphP -> {
                val n = skewedSize(type.minNodes, type.maxNodes, rng)
                val m = if (n <= 0) 0 else skewedSize(0, type.maxEdges, rng)
                ProbeValue.GraphV(n, List(m) { EdgeV(rng.nextInt(n), rng.nextInt(n), rng.nextInt(type.weightMin, type.weightMax)) }, type.directed)
            }
        }
    }
}
