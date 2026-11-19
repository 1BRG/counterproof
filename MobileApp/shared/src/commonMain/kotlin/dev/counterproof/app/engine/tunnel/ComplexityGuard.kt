package dev.counterproof.app.engine.tunnel

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.guards.GuardViolation
import dev.counterproof.app.engine.probe.brush.BrushRegistry

/**
 * The `ComplexityBounded` guard (blueprint Section 4.3): not a per-probe check. Once per lane, sweep [SIZES] (capped at
 * the schema maximum of `sizeParam`) on every size-scalable brush family of that parameter and classify each curve
 * with [CurveFitter].
 *
 * A lane violates the guard when, for some family (in registry order, first one wins):
 * - a size traps with a cost trap under `RunConfig.Sweep` (the witness is the recipe at that size), or
 * - the fit ranks above `bound`, and it is confident or its runner-up ranks above `bound` too (the witness is the
 *   recipe at the largest swept size).
 *
 * Families whose every size the contract rejects contribute nothing; fixed-size brushes ([FIXED_SIZE_FAMILIES]) are
 * skipped, since their curves are flat by construction.
 */
object ComplexityGuard {
    val SIZES: List<Int> = listOf(16, 32, 64, 128, 256)
    const val DEFAULT_SEED = 42L

    /** Brushes whose output size does not follow the requested size. */
    val FIXED_SIZE_FAMILIES: Set<String> = setOf("single", "empty", "thue-morse", "collision-pair")

    /** The [GuardChecker][dev.counterproof.app.engine.fuzz.guards.GuardChecker] seam with the default seed. */
    val seam: (CompiledCase, Guard.ComplexityBounded, Int) -> GuardViolation? = { case, guard, lane -> check(case, guard, lane, DEFAULT_SEED) }

    /** The sweep sizes for [guard] on [case]: [SIZES] up to the schema maximum of its size parameter. */
    fun sizes(case: CompiledCase, guard: Guard.ComplexityBounded): List<Int> {
        val max = case.param(guard.sizeParam)?.type?.let { SizeSweep.maxSize(it) } ?: return emptyList()
        return SIZES.filter { it <= max }
    }

    /** The brush families swept for [guard]: every brush of the size parameter's type except fixed-size ones. */
    fun families(case: CompiledCase, guard: Guard.ComplexityBounded): List<String> {
        val type = case.param(guard.sizeParam)?.type ?: return emptyList()
        return BrushRegistry.forType(type).map { it.id }.filter { it !in FIXED_SIZE_FAMILIES }
    }

    /**
     * The first violation of [guard] by [lane] of [case], or null when every family stays within the bound (or the
     * guard cannot be judged: unknown parameter or lane, no scalable family). [checkCancel] runs before every lane run.
     */
    fun check(case: CompiledCase, guard: Guard.ComplexityBounded, lane: Int, seed: Long = DEFAULT_SEED, checkCancel: () -> Unit = {}): GuardViolation? {
        if (lane !in case.lanes.indices) return null
        val sizes = sizes(case, guard)
        if (sizes.isEmpty()) return null
        val fitter = CurveFitter()
        for (family in families(case, guard)) {
            val points = SizeSweep.points(case, lane, family, sizes, seed, guard.sizeParam, checkCancel)
            if (points.isEmpty()) continue
            val trapped = points.firstOrNull { SizeSweep.isCostTrap(it.trap) }
            if (trapped != null) {
                return violation(case, guard, lane, family, trapped, seed, "${case.lanes[lane].label} traps with ${trapped.trap} at n = ${trapped.n} on the $family family, so it is not ${guard.bound.label}")
            }
            val fit = fitter.fit(points) ?: continue
            val bound = guard.bound.ordinal
            if (fit.best.ordinal > bound && (fit.confident || fit.runnerUp.ordinal > bound)) {
                val last = points.last()
                return violation(
                    case,
                    guard,
                    lane,
                    family,
                    last,
                    seed,
                    "On the $family family ${case.lanes[lane].label} grows as ${fit.describe()} over n = ${points.first().n}..${last.n}, above the ${guard.bound.label} bound (${last.fuel} fuel at n = ${last.n})",
                )
            }
        }
        return null
    }

    private fun violation(case: CompiledCase, guard: Guard.ComplexityBounded, lane: Int, family: String, point: SweepPoint, seed: Long, detail: String): GuardViolation? {
        val recipe = ProbeRecipe(family, point.n, point.recipeSeed ?: seed, SizeSweep.defaults(case))
        val probe = RecipeExpander.expand(recipe, case.schema, guard.sizeParam, case.manifest.hashHint) ?: return null
        return GuardViolation(guard, lane, probe, detail, recipe)
    }
}
