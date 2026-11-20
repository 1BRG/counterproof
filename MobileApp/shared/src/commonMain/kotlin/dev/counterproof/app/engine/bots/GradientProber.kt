package dev.counterproof.app.engine.bots

import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Repairer
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.probe.brush.BrushRegistry
import dev.counterproof.app.engine.probe.defaultProbe
import dev.counterproof.app.engine.probe.mutate.GraphMutators
import dev.counterproof.app.engine.probe.mutate.Mutator
import dev.counterproof.app.engine.probe.mutate.TreeMutators
import dev.counterproof.app.engine.proximity.ProximityEngine
import dev.counterproof.app.engine.rating.RatingState
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.tunnel.SizeSweep
import dev.counterproof.app.engine.util.LongMath

/**
 * The Alternating Variable Method over the raw search fitness of Section 4.1 (lower is better; see
 * [ProximityEngine.searchFitness]): blueprint Section 6.1.
 *
 * Starts from the schema-minimal probe and sweeps its coordinates in order. A numeric coordinate (a scalar, an array
 * element, a character's alphabet index, an interval end) tries `+1` then `-1`; once a direction strictly lowers
 * fitness it accelerates (`step *= 2`, overflow-safe) while fitness keeps falling, and falls back to the unit step after
 * an overshoot. Sequences also get length moves (append a copy of the last element, drop the last) and copy-neighbour
 * moves (`a[i] = a[i - 1]`, `a[i - 1] = a[i]`), which satisfy equality gates; intervals get make-touching moves;
 * trees and graphs try their mutators ([TreeMutators], [GraphMutators]); a Boolean flips. A move is kept only when
 * fitness strictly falls (or, aiming at the coverage frontier, when it covers a new atom outcome).
 *
 * At a local minimum the search restarts from the next seed: the case's featured brushes, then every other applicable
 * brush (applied to the best probe so far through the engine, so anti-hash and graph brushes work), at growing sizes,
 * then random mutations of the best probe. A probe already evaluated is never run again.
 */
class GradientProber(override val maxProbes: Int = Prober.DEFAULT_MAX_PROBES) : Prober {
    override val id: String = ID
    override val displayName: String = "Gradient"
    override val rigor: RatingState = Prober.provisional(1500.0)
    override val probesPerSecond: Double = 8.0

    override fun open(case: CompiledCase, engine: BenchEngine, seed: Long, lineagePair: Int?): ProberSession = if (!SearchSession.plays(case)) FinishedSession else Session(case, engine, maxProbes, lineagePair, seed)

    /** A move along one coordinate of the current probe. */
    private sealed interface Coordinate {
        val label: String
    }

    /** `apply(probe, step)`: a numeric coordinate moved by a signed step (null when it cannot move). */
    private class Numeric(override val label: String, val apply: (Probe, Long) -> Probe?) : Coordinate

    /** One fixed rewrite. */
    private class Discrete(override val label: String, val apply: (Probe) -> Probe?) : Coordinate

    /** A random structural move, tried [tries] times. */
    private class Stochastic(override val label: String, val tries: Int, val apply: (Probe, Rng) -> Probe?) : Coordinate

    private class Eval(val outcome: RunOutcome, val gained: Boolean)

    private class Session(case: CompiledCase, engine: BenchEngine, maxProbes: Int, lineagePair: Int?, seed: Long) : SearchSession(case, engine, maxProbes, lineagePair) {
        private val schema = case.schema
        private val rng = Rng(seed)
        private val seedRng = Rng(seed).fork(SEED_SALT)
        private val frontierAim = case.claim !is Claim.Stress && case.lanes.none { it.target != null }
        private val seen = HashMap<Probe, RunOutcome>() // lookup only, never iterated

        private lateinit var current: Probe
        private lateinit var currentOutcome: RunOutcome
        private lateinit var best: Probe
        private lateinit var bestOutcome: RunOutcome
        private val seeds: Iterator<Seed> = seedPlan().iterator()
        private var seedCount = 0L

        private fun fitness(outcome: RunOutcome): Double = ProximityEngine.searchFitness(case, outcome, gauge.frontier)

        private fun improves(e: Eval): Boolean = fitness(e.outcome) < fitness(currentOutcome) || (frontierAim && e.gained)

        /** Runs [probe] unless the schema rejects it or it was already run (then null). */
        private suspend fun SequenceScope<ProberStep>.tryProbe(probe: Probe, note: String): Eval? {
            if (!SchemaValidator.isValid(probe, schema) || probe in seen) return null
            val covered = gauge.frontier.covered
            val outcome = evaluate(probe, note)
            seen[probe] = outcome
            val e = Eval(outcome, gauge.frontier.covered > covered)
            // Ties move the best probe forward, so mutation restarts walk across a plateau instead of circling one probe.
            if (fitness(outcome) <= fitness(bestOutcome)) {
                best = probe
                bestOutcome = outcome
            }
            return e
        }

        private fun accept(probe: Probe, e: Eval) {
            current = probe
            currentOutcome = e.outcome
        }

        override suspend fun SequenceScope<ProberStep>.search() {
            val start = Repairer.repair(schema.defaultProbe(), schema)
            val first = evaluate(start, "start: the schema-minimal probe")
            seen[start] = first
            current = start
            currentOutcome = first
            best = start
            bestOutcome = first
            var idle = 0
            var climbing = true
            while (idle < IDLE_LIMIT) {
                val before = probesUsed
                climbing = if (climbing && pass()) true else restart()
                idle = if (probesUsed == before) idle + 1 else 0
            }
        }

        /** One sweep over every coordinate of the current probe; true when some move was kept. */
        private suspend fun SequenceScope<ProberStep>.pass(): Boolean {
            var improved = false
            var index = 0
            while (true) {
                val coordinates = coordinates(current)
                if (index >= coordinates.size) break
                if (climb(coordinates[index])) improved = true
                index += 1
            }
            return improved
        }

        private suspend fun SequenceScope<ProberStep>.climb(c: Coordinate): Boolean = when (c) {
            is Numeric -> {
                var kept = false
                for (dir in DIRECTIONS) {
                    var step = dir
                    while (true) {
                        val next = c.apply(current, step)?.let { Repairer.repair(it, schema) }?.takeIf { it != current }
                        val e = next?.let { tryProbe(it, "${c.label} ${signed(step)}") }
                        if (next != null && e != null && improves(e)) {
                            accept(next, e)
                            kept = true
                            step = if (step > 0) (if (step < MAX_STEP) step * 2 else step) else (if (step > -MAX_STEP) step * 2 else step)
                        } else if (step != dir) {
                            step = dir
                        } else {
                            break
                        }
                    }
                    if (kept) break
                }
                kept
            }

            is Discrete -> {
                val next = c.apply(current)?.let { Repairer.repair(it, schema) }?.takeIf { it != current }
                val e = next?.let { tryProbe(it, c.label) }
                if (next != null && e != null && improves(e)) {
                    accept(next, e)
                    true
                } else {
                    false
                }
            }

            is Stochastic -> {
                var kept = false
                repeat(c.tries) {
                    val next = c.apply(current, rng)?.let { Repairer.repair(it, schema) }?.takeIf { it != current }
                    val e = next?.let { tryProbe(it, c.label) }
                    if (next != null && e != null && improves(e)) {
                        accept(next, e)
                        kept = true
                    }
                }
                kept
            }
        }

        /**
         * Moves to the next seed (or a random mutation of the best probe) that has not been run yet. Returns whether to
         * climb from it: always for a featured brush (the case's own hint), otherwise only when it strictly beats the
         * best probe so far. A seed that does not is a single probe, so on a flat plateau (a greedy that happens to be
         * optimal reads distance 1 everywhere) the budget goes to many cheap restarts rather than a few full sweeps.
         */
        private suspend fun SequenceScope<ProberStep>.restart(): Boolean {
            repeat(RESTART_ATTEMPTS) {
                val seed = nextSeed()
                val floor = fitness(bestOutcome)
                val e = tryProbe(seed.probe, seed.note) ?: return@repeat
                accept(seed.probe, e)
                return seed.featured || fitness(e.outcome) < floor || (frontierAim && e.gained)
            }
            return false
        }

        private class Restart(val probe: Probe, val note: String, val featured: Boolean)

        private class Seed(val param: Int, val brush: String, val size: Int, val featured: Boolean)

        /**
         * Round one (smallest size): every parameter's featured brushes, then its other brushes. Later rounds: every
         * brush again at the next size (sized parameters only; scalar brushes ignore the size).
         */
        private fun seedPlan(): Sequence<Seed> = sequence {
            val featured = case.manifest.featuredBrushes
            for ((round, size) in SEED_SIZES.withIndex()) {
                val passes: List<Boolean?> = if (round == 0) listOf(true, false) else listOf(null)
                for (featuredPass in passes) {
                    for ((i, p) in schema.params.withIndex()) {
                        val max = SizeSweep.maxSize(p.type)
                        if (max == null && round > 0) continue
                        for (b in BrushRegistry.forType(p.type, featured)) {
                            if (featuredPass != null && (b.id in featured) != featuredPass) continue
                            yield(Seed(i, b.id, if (max == null) size else minOf(size, max), round == 0 && b.id in featured))
                        }
                    }
                }
            }
        }

        private fun nextSeed(): Restart {
            seedCount += 1
            while (seeds.hasNext()) {
                val s = seeds.next()
                val probe = engine.applyBrush(case, best, s.param, s.brush, s.size, seedRng.fork(seedCount)) ?: continue
                if (probe in seen) continue
                return Restart(probe, "seed: ${s.brush} on ${schema.params[s.param].name} (n = ${s.size})", s.featured)
            }
            var probe = best
            val count = 1 + rng.nextInt(3)
            repeat(count) { probe = Mutator.mutate(probe, schema, rng) }
            return Restart(probe, "seed: $count random mutation${if (count == 1) "" else "s"} of the best probe", featured = false)
        }

        /** The coordinates of [probe], in sweep order. */
        private fun coordinates(probe: Probe): List<Coordinate> {
            val out = ArrayList<Coordinate>()
            for ((i, spec) in schema.params.withIndex()) {
                val name = spec.name
                when (val type = spec.type) {
                    is ParamType.IntP -> out += Numeric(name) { p, step ->
                        val v = p.values[i] as? ProbeValue.IntV ?: return@Numeric null
                        p.with(i, ProbeValue.IntV(LongMath.satAdd(v.value.toLong(), step).coerceIn(type.min.toLong(), type.max.toLong()).toInt()))
                    }

                    is ParamType.LongP -> out += Numeric(name) { p, step ->
                        val v = p.values[i] as? ProbeValue.LongV ?: return@Numeric null
                        p.with(i, ProbeValue.LongV(LongMath.satAdd(v.value, step).coerceIn(type.min, type.max)))
                    }

                    ParamType.BoolP -> out += Discrete("flip $name") { p -> (p.values[i] as? ProbeValue.BoolV)?.let { p.with(i, ProbeValue.BoolV(!it.value)) } }

                    is ParamType.IntArrP -> sequenceMoves(out, i, name, (probe.values[i] as? ProbeValue.IntArrV)?.values?.size ?: 0, type.min.toLong(), type.max.toLong(), type.minLength, type.maxLength, { (it as? ProbeValue.IntArrV)?.values?.map(Int::toLong) }) { xs -> ProbeValue.IntArrV(xs.map(Long::toInt)) }

                    is ParamType.LongArrP -> sequenceMoves(out, i, name, (probe.values[i] as? ProbeValue.LongArrV)?.values?.size ?: 0, type.min, type.max, type.minLength, type.maxLength, { (it as? ProbeValue.LongArrV)?.values }) { xs -> ProbeValue.LongArrV(xs) }

                    is ParamType.StrP -> {
                        val alphabet = type.alphabet.ifEmpty { "a" }
                        sequenceMoves(
                            out,
                            i,
                            name,
                            (probe.values[i] as? ProbeValue.StrV)?.value?.length ?: 0,
                            0L,
                            alphabet.length - 1L,
                            type.minLength,
                            type.maxLength,
                            { v -> (v as? ProbeValue.StrV)?.value?.map { ch -> alphabet.indexOf(ch).coerceAtLeast(0).toLong() } },
                        ) { xs -> ProbeValue.StrV(xs.joinToString("") { alphabet[it.toInt()].toString() }) }
                    }

                    is ParamType.IntervalsP -> intervalMoves(out, i, name, probe, type)

                    is ParamType.TreeP -> out += Stochastic("reshape $name", STRUCTURE_TRIES) { p, r ->
                        (p.values[i] as? ProbeValue.TreeV)?.let { p.with(i, ProbeValue.TreeV(TreeMutators.mutate(it.parent, r))) }
                    }

                    is ParamType.GraphP -> out += Stochastic("rewire $name", STRUCTURE_TRIES) { p, r ->
                        (p.values[i] as? ProbeValue.GraphV)?.let { p.with(i, GraphMutators.mutate(it, type, r)) }
                    }
                }
            }
            return out
        }

        /** Length, element and copy-neighbour moves of a sequence of [n] numbers in `lo..hi` (chars as alphabet indices). */
        private fun sequenceMoves(
            out: MutableList<Coordinate>,
            i: Int,
            name: String,
            n: Int,
            lo: Long,
            hi: Long,
            minLength: Int,
            maxLength: Int,
            read: (ProbeValue) -> List<Long>?,
            write: (List<Long>) -> ProbeValue,
        ) {
            fun edit(p: Probe, f: (MutableList<Long>) -> Boolean): Probe? {
                val xs = read(p.values[i])?.toMutableList() ?: return null
                return if (f(xs)) p.with(i, write(xs)) else null
            }
            out += Discrete("$name: append a copy of the last") { p ->
                edit(p) { xs ->
                    if (xs.size >= maxLength) return@edit false
                    xs += xs.lastOrNull() ?: 0L.coerceIn(lo, hi)
                    true
                }
            }
            out += Discrete("$name: drop the last") { p ->
                edit(p) { xs ->
                    if (xs.size <= minLength || xs.isEmpty()) return@edit false
                    xs.removeAt(xs.lastIndex)
                    true
                }
            }
            for (e in 1 until n) {
                out += Discrete("$name[$e] = $name[${e - 1}]") { p ->
                    edit(p) { xs ->
                        if (e >= xs.size || xs[e] == xs[e - 1]) return@edit false
                        xs[e] = xs[e - 1]
                        true
                    }
                }
                out += Discrete("$name[${e - 1}] = $name[$e]") { p ->
                    edit(p) { xs ->
                        if (e >= xs.size || xs[e] == xs[e - 1]) return@edit false
                        xs[e - 1] = xs[e]
                        true
                    }
                }
            }
            for (e in 0 until n) {
                out += Numeric("$name[$e]") { p, step ->
                    edit(p) { xs ->
                        if (e >= xs.size) return@edit false
                        xs[e] = LongMath.satAdd(xs[e], step).coerceIn(lo, hi)
                        true
                    }
                }
            }
        }

        private fun intervalMoves(out: MutableList<Coordinate>, i: Int, name: String, probe: Probe, type: ParamType.IntervalsP) {
            val n = (probe.values[i] as? ProbeValue.IntervalsV)?.items?.size ?: 0
            fun edit(p: Probe, f: (MutableList<IntervalV>) -> Boolean): Probe? {
                val xs = (p.values[i] as? ProbeValue.IntervalsV)?.items?.toMutableList() ?: return null
                return if (f(xs)) p.with(i, ProbeValue.IntervalsV(xs)) else null
            }
            val lo = type.min.toLong()
            val hi = type.max.toLong()
            out += Discrete("$name: append a copy of the last") { p ->
                edit(p) { xs ->
                    if (xs.size >= type.maxCount) return@edit false
                    val c = 0L.coerceIn(lo, hi).toInt()
                    xs += xs.lastOrNull() ?: IntervalV(c, c)
                    true
                }
            }
            out += Discrete("$name: drop the last") { p ->
                edit(p) { xs ->
                    if (xs.size <= type.minCount || xs.isEmpty()) return@edit false
                    xs.removeAt(xs.lastIndex)
                    true
                }
            }
            for (k in 1 until n) {
                out += Discrete("$name[${k - 1}].end = $name[$k].start") { p ->
                    edit(p) { xs ->
                        if (k >= xs.size || xs[k - 1].end == xs[k].start) return@edit false
                        xs[k - 1] = xs[k - 1].copy(end = xs[k].start)
                        true
                    }
                }
                out += Discrete("$name[$k].start = $name[${k - 1}].end") { p ->
                    edit(p) { xs ->
                        if (k >= xs.size || xs[k].start == xs[k - 1].end) return@edit false
                        xs[k] = xs[k].copy(start = xs[k - 1].end)
                        true
                    }
                }
            }
            for (k in 0 until n) {
                out += Numeric("$name[$k].start") { p, step ->
                    edit(p) { xs ->
                        if (k >= xs.size) return@edit false
                        xs[k] = xs[k].copy(start = LongMath.satAdd(xs[k].start.toLong(), step).coerceIn(lo, hi).toInt())
                        true
                    }
                }
                out += Numeric("$name[$k].end") { p, step ->
                    edit(p) { xs ->
                        if (k >= xs.size) return@edit false
                        xs[k] = xs[k].copy(end = LongMath.satAdd(xs[k].end.toLong(), step).coerceIn(lo, hi).toInt())
                        true
                    }
                }
            }
        }
    }

    companion object {
        const val ID = "gradient"

        /** Seed brush sizes, in rounds (clamped to each parameter's maximum). */
        val SEED_SIZES: List<Int> = listOf(4, 8, 16, 2, 32)

        private val DIRECTIONS = longArrayOf(1L, -1L)
        private const val MAX_STEP = 1L shl 62
        private const val STRUCTURE_TRIES = 4
        private const val RESTART_ATTEMPTS = 32
        private const val IDLE_LIMIT = 8
        private const val SEED_SALT = 0x5EED_6AD1L

        private fun signed(step: Long): String = if (step > 0) "+$step" else "$step"

        private fun Probe.with(index: Int, value: ProbeValue): Probe = Probe(values.toMutableList().also { it[index] = value })
    }
}
