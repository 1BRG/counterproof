package dev.counterproof.app.engine.tunnel

import dev.counterproof.app.engine.casefile.Budget
import dev.counterproof.app.engine.probe.Probe

/**
 * A Stress budget judged over one sweep (blueprint Section 4.5).
 *
 * - [violation]: the smallest point with `fuel > budget.at(n)` or a cost trap; null when every point is within budget.
 * - [witnessRecipe]: the recipe that reproduces [violation] (its median seed for `random`).
 * - [fit]: the sweep's growth class, when there were enough points.
 * - [classExceeded]: the fit is confident and ranks above the budget's bound.
 */
data class BudgetVerdict(
    val budget: Budget,
    val violation: SweepPoint?,
    val witnessRecipe: ProbeRecipe?,
    val fit: FitResult?,
    val classExceeded: Boolean,
) {
    /** True when some point broke the budget (a Stress split). */
    val failed: Boolean get() = violation != null

    /** The size at which the budget first broke, or null. */
    val overBudgetAtN: Int? get() = violation?.n
}

object BudgetChecker {
    /** Whether [point] breaks [budget]: more fuel than `budget.at(n)`, or a cost trap. */
    fun breaks(budget: Budget, point: SweepPoint): Boolean = SizeSweep.isCostTrap(point.trap) || point.fuel > budget.at(point.n)

    /**
     * Judges the sweep [points] of [family] (swept with [seed] and [defaults]) against [budget]. [fit] defaults to
     * [CurveFitter.fit] of the same points.
     */
    fun check(
        budget: Budget,
        points: List<SweepPoint>,
        family: String,
        seed: Long,
        defaults: Probe,
        fit: FitResult? = CurveFitter().fit(points),
    ): BudgetVerdict {
        val violation = points.filter { breaks(budget, it) }.minByOrNull { it.n }
        val recipe = violation?.let { ProbeRecipe(family, it.n, it.recipeSeed ?: seed, defaults) }
        val exceeded = fit != null && fit.confident && fit.best.ordinal > budget.bound.ordinal
        return BudgetVerdict(budget, violation, recipe, fit, exceeded)
    }
}
