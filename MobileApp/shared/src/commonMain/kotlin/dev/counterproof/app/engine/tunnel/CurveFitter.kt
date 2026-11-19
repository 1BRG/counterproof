package dev.counterproof.app.engine.tunnel

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * A growth-class fit of one sweep (blueprint Section 4.5).
 *
 * - [best] / [runnerUp]: the classes with the smallest and second-smallest RMSLE.
 * - [confident]: the runner-up's error exceeds the best's by at least [CurveFitter.CONFIDENCE_MARGIN].
 * - [exponent]: the least-squares slope of `ln fuel` on `ln n`; [r2] its coefficient of determination.
 * - [constant]: the best class's scale `c` in `fuel ~ c * g(n)`.
 * - [truncated]: some size of the sweep trapped with a cost trap, so the curve is a lower bound ("at least ...").
 */
data class FitResult(
    val best: ComplexityClass,
    val runnerUp: ComplexityClass,
    val confident: Boolean,
    val exponent: Double,
    val r2: Double,
    val constant: Double,
    val truncated: Boolean,
) {
    /** "n^2", "at least n^2" when truncated. */
    val label: String get() = if (truncated) "at least ${best.label}" else best.label

    /** One line for guard details and plots: "n^2 (exponent 1.98, R² 0.99)", with "likely" when not confident. */
    fun describe(): String {
        val hedge = if (confident) "" else "likely "
        return "$hedge$label (exponent ${twoDecimals(exponent)}, R² ${twoDecimals(r2)})"
    }

    private fun twoDecimals(x: Double): String {
        val cents = (x * 100.0).roundToLong()
        val sign = if (cents < 0) "-" else ""
        val abs = if (cents < 0) -cents else cents
        return "$sign${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
    }
}

/**
 * Classifies a sweep's fuel curve (blueprint Section 4.5). Uses the points with `n >= `[MIN_N], no trap and positive
 * fuel; at least [MIN_POINTS] are required.
 *
 * ```text
 * x_i = ln n_i          y_i = ln fuel_i
 * b   = sum((x - mean x)(y - mean y)) / sum((x - mean x)^2)       fitted exponent
 * R2  = 1 - SS_res / SS_tot
 * for each class g:
 *     ln c_g = mean(y_i - ln g(n_i))                               best scale in log space
 *     err_g  = sqrt(mean((y_i - ln c_g - ln g(n_i))^2))            RMSLE
 * best      = the class with the smallest err_g (ties: the slower-growing class)
 * confident = err_runnerUp - err_best >= 0.05
 * ```
 *
 * `ln g(n)` is computed directly in log space ([lnG]), so `2^n` at `n = 2048` never overflows. One of the few engine
 * places that uses `Double`; it never feeds a trace hash.
 */
class CurveFitter {
    fun fit(points: List<SweepPoint>): FitResult? {
        val truncated = points.any { SizeSweep.isCostTrap(it.trap) }
        val used = points.filter { it.n >= MIN_N && it.trap == null && it.fuel > 0 }
        if (used.size < MIN_POINTS) return null
        val count = used.size.toDouble()
        val xs = DoubleArray(used.size) { ln(used[it].n.toDouble()) }
        val ys = DoubleArray(used.size) { ln(used[it].fuel.toDouble()) }
        val mx = xs.sum() / count
        val my = ys.sum() / count
        var sxy = 0.0
        var sxx = 0.0
        var ssTot = 0.0
        for (i in xs.indices) {
            sxy += (xs[i] - mx) * (ys[i] - my)
            sxx += (xs[i] - mx) * (xs[i] - mx)
            ssTot += (ys[i] - my) * (ys[i] - my)
        }
        val exponent: Double
        val r2: Double
        // Degenerate curves are detected on the integers: a mean of equal doubles can leave a ~1e-31 residue.
        if (ssTot == 0.0 || used.all { it.fuel == used[0].fuel }) {
            // A flat curve: no growth, perfectly explained.
            exponent = 0.0
            r2 = 1.0
        } else if (sxx == 0.0 || used.all { it.n == used[0].n }) {
            // Every point at one size: no slope to fit.
            exponent = 0.0
            r2 = 0.0
        } else {
            exponent = sxy / sxx
            val intercept = my - exponent * mx
            var ssRes = 0.0
            for (i in xs.indices) {
                val e = ys[i] - (intercept + exponent * xs[i])
                ssRes += e * e
            }
            r2 = 1.0 - ssRes / ssTot
        }

        val errors = DoubleArray(ComplexityClass.entries.size)
        val lnScales = DoubleArray(ComplexityClass.entries.size)
        for (cls in ComplexityClass.entries) {
            val lg = DoubleArray(used.size) { lnG(cls, used[it].n.toDouble()) }
            var lnC = 0.0
            for (i in ys.indices) lnC += ys[i] - lg[i]
            lnC /= count
            var sq = 0.0
            for (i in ys.indices) {
                val e = ys[i] - lnC - lg[i]
                sq += e * e
            }
            errors[cls.ordinal] = sqrt(sq / count)
            lnScales[cls.ordinal] = lnC
        }
        val ranked = ComplexityClass.entries.sortedWith(compareBy<ComplexityClass> { errors[it.ordinal] }.thenBy { it.ordinal })
        val best = ranked[0]
        val runnerUp = ranked[1]
        return FitResult(
            best = best,
            runnerUp = runnerUp,
            confident = errors[runnerUp.ordinal] - errors[best.ordinal] >= CONFIDENCE_MARGIN,
            exponent = exponent,
            r2 = r2,
            constant = exp(lnScales[best.ordinal]),
            truncated = truncated,
        )
    }

    companion object {
        const val MIN_N = 32
        const val MIN_POINTS = 4
        const val CONFIDENCE_MARGIN = 0.05

        /**
         * `ln(cls.g(n))` computed in log space with the same floors as [ComplexityClass.g] (`n` at least 1, `log2 n`
         * at least 1): finite for every `n`, including `2^n` at sizes where `g` itself is `Infinity`.
         */
        fun lnG(cls: ComplexityClass, n: Double): Double {
            val m = n.coerceAtLeast(1.0)
            val lnM = ln(m)
            val lnLg = ln(log2(m.coerceAtLeast(2.0)))
            return when (cls) {
                ComplexityClass.CONSTANT -> 0.0
                ComplexityClass.LOG_N -> lnLg
                ComplexityClass.N -> lnM
                ComplexityClass.N_LOG_N -> lnM + lnLg
                ComplexityClass.N_SQUARED -> 2.0 * lnM
                ComplexityClass.N_SQUARED_LOG_N -> 2.0 * lnM + lnLg
                ComplexityClass.N_CUBED -> 3.0 * lnM
                ComplexityClass.EXPONENTIAL -> m * ln(2.0)
            }
        }
    }
}
