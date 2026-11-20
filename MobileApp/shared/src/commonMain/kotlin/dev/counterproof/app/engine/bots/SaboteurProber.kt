package dev.counterproof.app.engine.bots

import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.Repairer
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.probe.brush.BrushRegistry
import dev.counterproof.app.engine.probe.defaultProbe
import dev.counterproof.app.engine.probe.mutate.Mutator
import dev.counterproof.app.engine.rating.RatingState
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.tunnel.ComplexityGuard
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import dev.counterproof.app.engine.tunnel.RecipeExpander
import dev.counterproof.app.engine.tunnel.SizeSweep

/** Where a [SaboteurSession] is. */
enum class SaboteurPhase { RACE, CLIMB, REPORT }

/** A Saboteur run, with what the Wind Tunnel shows while it streams. */
interface SaboteurSession : ProberSession {
    /** The phase of the last step. */
    val phase: SaboteurPhase

    /** The family leading the race (after the race: the winner), or null before any family was measured. */
    val leader: String?

    /** The most fuel any target lane spent on a valid probe so far. */
    val peakFuel: Long
}

/**
 * The cost hunter (blueprint Section 6.1), in three phases. Target lanes are a Stress claim's stressed lanes, else
 * every lane of the claim. Stress cases run with the Wind Tunnel's fuel, so steps measure what a sweep measures.
 *
 * 1. **Race.** Every family of the size parameter (the manifest's `sweepFamilies`, else every brush of its type but
 *    the fixed-size ones) is expanded through [RecipeExpander] (seed = the session seed, defaults = the sweep defaults)
 *    at `min(64, max)` and `min(256, max)`. Families rank by `fuel(large) / max(1, fuel(small))`, then by `fuel(large)`
 *    (a cost trap counts as unbounded fuel), ties in family order.
 * 2. **Climb.** From the winner's probe at the small size, up to [climbMutations] [Mutator] steps (leaving room for the
 *    report), keeping each valid mutation that strictly raises the target fuel. A case with no size parameter climbs
 *    from the schema-minimal probe.
 * 3. **Report.** Each ranked family, winner first, is swept upward by doubling ([SizeSweep.defaultSizes]) until a
 *    size costs more than [SizeSweep.STOP_FUEL] or traps.
 *
 * Race and report steps carry their [ProbeRecipe], so a Stress breach found there can be sealed as a recipe. On a case
 * with no budget the same hunt looks for a cost trap (`OutOfFuel`, `StackOverflow`) one lane hits and another does not.
 */
class SaboteurProber(
    override val maxProbes: Int = Prober.DEFAULT_MAX_PROBES,
    val climbMutations: Int = CLIMB_MUTATIONS,
) : Prober {
    override val id: String = ID
    override val displayName: String = "Saboteur"
    override val rigor: RatingState = Prober.provisional(1300.0)
    override val probesPerSecond: Double = 4.0

    override fun open(case: CompiledCase, engine: BenchEngine, seed: Long, lineagePair: Int?): SaboteurSession = if (!SearchSession.plays(case)) Finished else Session(case, engine, maxProbes, lineagePair, seed, climbMutations)

    private object Finished : SaboteurSession {
        override fun next(): ProberStep? = null
        override val probesUsed: Int get() = 0
        override val phase: SaboteurPhase get() = SaboteurPhase.RACE
        override val leader: String? get() = null
        override val peakFuel: Long get() = 0L
    }

    private class Entry(val family: String, val order: Int) {
        var small: Long? = null
        var large: Long? = null
        var smallProbe: Probe? = null
        var smallOutcome: RunOutcome? = null

        fun ratio(): Double {
            val big = large ?: small ?: 0L
            val base = small ?: big
            return big.toDouble() / maxOf(1L, base).toDouble()
        }

        fun top(): Long = large ?: small ?: 0L
    }

    private class Session(
        case: CompiledCase,
        engine: BenchEngine,
        maxProbes: Int,
        lineagePair: Int?,
        private val seed: Long,
        private val climbMutations: Int,
    ) : SearchSession(case, engine, maxProbes, lineagePair),
        SaboteurSession {
        override var phase: SaboteurPhase = SaboteurPhase.RACE
            private set
        override var leader: String? = null
            private set
        override var peakFuel: Long = 0L
            private set

        private val schema = case.schema
        private val rng = Rng(seed).fork(CLIMB_SALT)
        private val targets: List<Int> = (case.claim as? Claim.Stress)?.stressed ?: case.claim.lanes
        private val seen = HashMap<Probe, RunOutcome>() // lookup only, never iterated

        /** The size parameter: the Stress claim's (or the manifest's), else the first parameter with a size. */
        private val sizeParam: String? = SizeSweep.sizeParamName(case) ?: schema.params.firstOrNull { SizeSweep.maxSize(it.type) != null }?.name
        private val maxSize: Int = sizeParam?.let { case.param(it) }?.type?.let { SizeSweep.maxSize(it) } ?: 0
        private val defaults: Probe = SizeSweep.defaults(case)

        private val families: List<String> = run {
            val type = sizeParam?.let { case.param(it) }?.type ?: return@run emptyList()
            val applicable = BrushRegistry.forType(type).map { it.id }
            case.manifest.sweepFamilies.filter { it in applicable }.ifEmpty { applicable.filter { it !in ComplexityGuard.FIXED_SIZE_FAMILIES } }
        }

        /** The target fuel of a valid outcome: the costliest target lane, a cost trap counting as unbounded. */
        private fun fuel(outcome: RunOutcome): Long {
            var top = 0L
            for (lane in targets) {
                val run = outcome.lane(lane) ?: continue
                val f = if (SizeSweep.isCostTrap(run.trap?.kind)) TRAP_FUEL else run.fuel
                if (f > top) top = f
                if (run.fuel > peakFuel) peakFuel = run.fuel
            }
            return top
        }

        private suspend fun SequenceScope<ProberStep>.measure(probe: Probe, note: String, recipe: ProbeRecipe? = null): RunOutcome {
            seen[probe]?.let { return it }
            val outcome = evaluate(probe, note, recipe)
            seen[probe] = outcome
            return outcome
        }

        private fun recipeAt(family: String, n: Int): Pair<ProbeRecipe, Probe>? {
            val recipe = ProbeRecipe(family, n, seed, defaults)
            val probe = RecipeExpander.expand(recipe, schema, sizeParam, case.manifest.hashHint) ?: return null
            return if (SchemaValidator.isValid(probe, schema)) recipe to probe else null
        }

        override suspend fun SequenceScope<ProberStep>.search() {
            val ranked = race()
            climb(ranked)
            report(ranked)
        }

        private suspend fun SequenceScope<ProberStep>.race(): List<Entry> {
            phase = SaboteurPhase.RACE
            if (families.isEmpty() || maxSize <= 0) return emptyList()
            val sizes = listOf(minOf(RACE_SMALL, maxSize), minOf(RACE_LARGE, maxSize)).distinct()
            val entries = ArrayList<Entry>()
            for ((order, family) in families.withIndex()) {
                val entry = Entry(family, order)
                for ((k, n) in sizes.withIndex()) {
                    val (recipe, probe) = recipeAt(family, n) ?: continue
                    // The first family measured leads until another overtakes it (a breach can end the race right here).
                    if (leader == null) leader = family
                    val outcome = measure(probe, "race: $family at n = $n", recipe)
                    if (!outcome.valid) continue
                    val f = fuel(outcome)
                    if (k == 0) {
                        entry.small = f
                        entry.smallProbe = probe
                        entry.smallOutcome = outcome
                    } else {
                        entry.large = f
                    }
                }
                if (entry.small != null || entry.large != null) {
                    entries += entry
                    leader = rank(entries).first().family
                }
            }
            return rank(entries)
        }

        private fun rank(entries: List<Entry>): List<Entry> = entries.sortedWith(
            compareByDescending<Entry> { it.ratio() }.thenByDescending { it.top() }.thenBy { it.order },
        )

        private suspend fun SequenceScope<ProberStep>.climb(ranked: List<Entry>) {
            phase = SaboteurPhase.CLIMB
            val winner = ranked.firstOrNull { it.smallProbe != null }
            var current: Probe
            var currentFuel: Long
            if (winner != null) {
                current = winner.smallProbe!!
                currentFuel = fuel(winner.smallOutcome!!)
            } else {
                current = Repairer.repair(schema.defaultProbe(), schema)
                val start = measure(current, "climb: start from the schema-minimal probe")
                currentFuel = if (start.valid) fuel(start) else -1L
            }
            val reserve = minOf(ranked.size * SizeSweep.defaultSizes(maxSize).size, remaining / 2)
            val budget = minOf(climbMutations, remaining - reserve)
            for (k in 1..budget) {
                val candidate = Mutator.mutate(current, schema, rng)
                if (candidate in seen) continue
                val outcome = measure(candidate, "climb: mutation $k (best ${currentFuel.coerceAtLeast(0L)} fuel)")
                if (!outcome.valid) continue
                val f = fuel(outcome)
                if (f > currentFuel) {
                    current = candidate
                    currentFuel = f
                }
            }
        }

        private suspend fun SequenceScope<ProberStep>.report(ranked: List<Entry>) {
            phase = SaboteurPhase.REPORT
            for (entry in ranked) {
                for (n in SizeSweep.defaultSizes(maxSize)) {
                    val (recipe, probe) = recipeAt(entry.family, n) ?: continue
                    val known = seen[probe]
                    val outcome = known ?: measure(probe, "report: ${entry.family} at n = $n", recipe)
                    if (!outcome.valid) continue
                    val f = fuel(outcome)
                    if (f == TRAP_FUEL || f > SizeSweep.STOP_FUEL) break
                }
            }
        }
    }

    companion object {
        const val ID = "saboteur"
        const val CLIMB_MUTATIONS = 200
        const val RACE_SMALL = 64
        const val RACE_LARGE = 256

        /** A cost trap ranks above any measured fuel. */
        private const val TRAP_FUEL = Long.MAX_VALUE / 4
        private const val CLIMB_SALT = 0x5AB0_7E0EL
    }
}
