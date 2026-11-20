package dev.counterproof.app.presentation.components.tunnel

import dev.counterproof.app.engine.casefile.Budget
import dev.counterproof.app.engine.distill.KotlinTestEmitter
import dev.counterproof.app.engine.tunnel.BudgetChecker
import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.engine.tunnel.CurveFitter
import dev.counterproof.app.engine.tunnel.FitResult
import dev.counterproof.app.engine.tunnel.SizeSweep
import dev.counterproof.app.engine.tunnel.SweepPoint
import dev.counterproof.app.engine.vm.TrapKind
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** One measured size of a sweep as the plot draws it. */
data class TunnelPointUi(
    val n: Int,
    val fuel: Long,
    val steps: Long,
    val trap: TrapKind? = null,
    /** More fuel than the budget allows at [n], or a cost trap. */
    val overBudget: Boolean = false,
) {
    /** A cost trap (fuel, stack or heap): plotted hollow at the top edge. */
    val trapped: Boolean get() = SizeSweep.isCostTrap(trap)

    /** "fuel limit", "stack limit" or "heap limit" for a cost trap; null otherwise. */
    val trapLabel: String? get() = TunnelPlotMath.trapLabel(trap)
}

/** A marker shape per brush family, so series of one lane stay apart without colour. */
enum class TunnelMarker {
    Circle,
    Square,
    Diamond,
    Triangle,
    Cross,
    Plus,
    ;

    companion object {
        fun forIndex(index: Int): TunnelMarker = entries[index.mod(entries.size)]
    }
}

/**
 * One `(lane, family)` sweep. [key] is `"<lane>:<family>"`. [hue] picks the colour (`LaneColors.of(hue)`): the lane,
 * except on a single-lane case where each family gets its own hue. [fit] is null until four usable points exist.
 */
data class TunnelSeriesUi(
    val key: String,
    val lane: Int,
    val laneLabel: String,
    val family: String,
    val familyLabel: String,
    val points: List<TunnelPointUi>,
    val fit: FitResult? = null,
    val visible: Boolean = true,
    val running: Boolean = false,
    val hue: Int = lane,
    val marker: TunnelMarker = TunnelMarker.Circle,
) {
    /** The first point at or above the budget, if any. */
    val firstOverBudget: TunnelPointUi? get() = points.firstOrNull { it.overBudget }

    /** "sorted-up · n^2", "sorted-up · at least n" (truncated), "sorted-up · 3 points" before a fit. */
    val legendText: String get() = "$familyLabel · " + (fit?.label ?: if (points.size == 1) "1 point" else "${points.size} points")

    companion object {
        fun keyOf(lane: Int, family: String): String = "$lane:$family"
    }
}

/** A Stress budget, `constant · bound(n)`, with its label ("64·n log n"). */
data class TunnelBudgetUi(val budget: Budget) {
    val bound: ComplexityClass get() = budget.bound

    /** The fuel allowed at [n]: the engine's own [Budget.at]. */
    fun at(n: Int): Long = budget.at(n)

    /** Whether [point] breaks the budget ([BudgetChecker.breaks]: more fuel than allowed, or a cost trap). */
    fun breaks(point: SweepPoint): Boolean = BudgetChecker.breaks(budget, point)

    val label: String get() = "${TunnelPlotMath.constantText(budget.constant)}·${budget.bound.label}"
}

/** [points] as the plot draws them, flagged over budget against [budget]. */
fun tunnelPoints(points: List<SweepPoint>, budget: TunnelBudgetUi?): List<TunnelPointUi> = points.map { p ->
    TunnelPointUi(p.n, p.fuel, p.steps, p.trap, overBudget = budget?.breaks(p) == true)
}

/** The point under the crosshair, with what the readout strip shows. */
data class TunnelHoverUi(
    val seriesKey: String,
    val family: String,
    val lane: Int,
    val n: Int,
    val fuel: Long,
    val steps: Long,
    val trap: TrapKind? = null,
    val overBudget: Boolean = false,
    /** The series' fit label ("n^2", "at least n^2"), or null before a fit. */
    val fitLabel: String? = null,
    /** The budget at [n], when the case has one. */
    val budgetAtN: Long? = null,
) {
    /** "sorted-up · n = 64 · fuel 35,362 · steps 4,541 · fit n^2", with "· stack limit" for a trap. */
    val text: String
        get() = buildList {
            add(family)
            add("n = $n")
            add(if (TunnelPlotMath.trapLabel(trap) != null) "fuel ≥ ${KotlinTestEmitter.formatCount(fuel)}" else "fuel ${KotlinTestEmitter.formatCount(fuel)}")
            add("steps ${KotlinTestEmitter.formatCount(steps)}")
            TunnelPlotMath.trapLabel(trap)?.let { add(it) }
            budgetAtN?.let { add("budget ${KotlinTestEmitter.formatCount(it)}" + if (overBudget) " (over)" else "") }
            fitLabel?.let { add("fit $it") }
        }.joinToString(" · ")

    companion object {
        fun of(series: TunnelSeriesUi, point: TunnelPointUi, budget: TunnelBudgetUi?): TunnelHoverUi = TunnelHoverUi(
            seriesKey = series.key,
            family = series.familyLabel,
            lane = series.lane,
            n = point.n,
            fuel = point.fuel,
            steps = point.steps,
            trap = point.trap,
            overBudget = point.overBudget,
            fitLabel = series.fit?.label,
            budgetAtN = budget?.at(point.n),
        )
    }
}

/**
 * The plot's pure arithmetic (log-log mapping, ticks, curves, snapping), kept out of the draw code so it can be unit
 * tested. Curves are evaluated in log space through [CurveFitter.lnG], the fitter's own `ln g(n)`.
 */
object TunnelPlotMath {
    /** The default y-axis: fuel decades 10^2 .. 10^7. */
    const val MIN_DECADE = 2
    const val MAX_DECADE = 7

    /** Samples per fitted curve and per budget line. */
    const val CURVE_SAMPLES = 64

    /** The default x-axis without data or schema sizes: 16 .. 1,024. */
    const val DEFAULT_MIN_N = 16
    const val DEFAULT_MAX_N = 1024

    /** The guide classes drawn through the selected series. */
    val GUIDES: List<ComplexityClass> = listOf(ComplexityClass.N, ComplexityClass.N_LOG_N, ComplexityClass.N_SQUARED)

    private val LN_10 = ln(10.0)

    fun trapLabel(trap: TrapKind?): String? = when (trap) {
        TrapKind.OutOfFuel -> "fuel limit"
        TrapKind.StackOverflow -> "stack limit"
        TrapKind.HeapLimit -> "heap limit"
        else -> null
    }

    /** "64" for whole constants, else one decimal ("12.5"). */
    fun constantText(c: Double): String {
        val tenths = kotlin.math.round(c * 10.0).toLong()
        return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${kotlin.math.abs(tenths % 10)}"
    }

    /**
     * The x-range as `[log2 lo, log2 hi]`: powers of two around [sizes] and every point's `n`, at least one doubling
     * wide.
     */
    fun xRange(sizes: List<Int>, series: List<TunnelSeriesUi>): FloatArray {
        var lo = Int.MAX_VALUE
        var hi = 0
        for (s in sizes) {
            if (s > 0) {
                lo = min(lo, s)
                hi = max(hi, s)
            }
        }
        for (s in series) {
            for (p in s.points) {
                if (p.n > 0) {
                    lo = min(lo, p.n)
                    hi = max(hi, p.n)
                }
            }
        }
        if (hi == 0) {
            lo = DEFAULT_MIN_N
            hi = DEFAULT_MAX_N
        }
        var a = floor(log2(lo.toDouble())).toFloat()
        var b = ceil(log2(hi.toDouble())).toFloat()
        if (b - a < 1f) {
            a -= 0.5f
            b += 0.5f
        }
        return floatArrayOf(a, b)
    }

    /**
     * The y-range as `[lo, hi]` decades: [MIN_DECADE] .. [MAX_DECADE], widened to every untrapped point's fuel and
     * the budget across [xRange].
     */
    fun yRange(series: List<TunnelSeriesUi>, budget: TunnelBudgetUi?, xRange: FloatArray): FloatArray {
        var lo = MIN_DECADE.toDouble()
        var hi = MAX_DECADE.toDouble()
        for (s in series) {
            for (p in s.points) {
                if (!p.trapped && p.fuel > 0) {
                    val d = log10(p.fuel.toDouble())
                    lo = min(lo, floor(d))
                    hi = max(hi, ceil(d))
                }
            }
        }
        if (budget != null) {
            for (x in floatArrayOf(xRange[0], xRange[1])) {
                val d = log10(budget.at(nAt(x)).coerceAtLeast(1).toDouble())
                lo = min(lo, floor(d))
                hi = max(hi, ceil(d))
            }
        }
        return floatArrayOf(lo.toFloat(), hi.toFloat())
    }

    /** The integer powers of two within [xRange] (16, 32, 64, ...). */
    fun xTicks(xRange: FloatArray): IntArray {
        val first = ceil(xRange[0]).toInt().coerceAtLeast(0)
        val last = floor(xRange[1]).toInt().coerceAtMost(30)
        if (last < first) return IntArray(0)
        return IntArray(last - first + 1) { 1 shl (first + it) }
    }

    /** The decades within [yRange] (2 .. 7 for 10^2 .. 10^7). */
    fun yTicks(yRange: FloatArray): IntArray {
        val first = ceil(yRange[0]).toInt()
        val last = floor(yRange[1]).toInt()
        if (last < first) return IntArray(0)
        return IntArray(last - first + 1) { first + it }
    }

    /** "10²" .. "10⁷". */
    fun decadeLabel(decade: Int): String = "10" + decade.toString().map { SUPERSCRIPTS[it - '0'] }.joinToString("")

    private val SUPERSCRIPTS = charArrayOf('⁰', '¹', '²', '³', '⁴', '⁵', '⁶', '⁷', '⁸', '⁹')

    /** n at the log2 position [x]. */
    fun nAt(x: Float): Int = kotlin.math.round(2.0.pow(x.toDouble())).toInt().coerceAtLeast(1)

    /** n (fractional) at the log2 position [x]. */
    fun nAtExact(x: Float): Double = 2.0.pow(x.toDouble())

    /** `log2 n`. */
    fun xOf(n: Int): Float = log2(n.coerceAtLeast(1).toDouble()).toFloat()

    /** `log10 fuel` (fuel below 1 counts as 1). */
    fun yOf(fuel: Long): Float = log10(fuel.coerceAtLeast(1).toDouble()).toFloat()

    /** `log10` of a fitted curve `constant · g(n)` at [n], computed in log space ([CurveFitter.lnG]). */
    fun fitLog10(fit: FitResult, n: Double): Float = ((ln(fit.constant.coerceAtLeast(Double.MIN_VALUE)) + CurveFitter.lnG(fit.best, n)) / LN_10).toFloat()

    /** `log10` of the guide [cls] through `(n0, fuel0)` at [n]: `fuel0 · g(n) / g(n0)`. */
    fun guideLog10(cls: ComplexityClass, n0: Int, fuel0: Long, n: Double): Float = (yOf(fuel0) + (CurveFitter.lnG(cls, n) - CurveFitter.lnG(cls, n0.toDouble())) / LN_10).toFloat()

    /**
     * [v] clamped to `lo..hi`, or [lo] when the range is empty (a canvas smaller than the label being placed, such as a
     * 0 x 0 or mid-animation measure), where `coerceIn` would throw.
     */
    fun clampLabel(v: Float, lo: Float, hi: Float): Float = if (hi < lo) lo else v.coerceIn(lo, hi)

    /** The anchor of the guide lines: the first point of [series] that did not trap and spent fuel. */
    fun guideAnchor(series: TunnelSeriesUi?): TunnelPointUi? = series?.points?.firstOrNull { !it.trapped && it.fuel > 0 }

    /**
     * The index of the point nearest `(x, y)` among `count` positions in [xs] / [ys], or -1 when none lies within
     * [radius].
     */
    fun nearest(xs: FloatArray, ys: FloatArray, count: Int, x: Float, y: Float, radius: Float): Int {
        var best = -1
        var bestD = radius * radius
        for (i in 0 until count) {
            val dx = xs[i] - x
            val dy = ys[i] - y
            val d = dx * dx + dy * dy
            if (d <= bestD) {
                bestD = d
                best = i
            }
        }
        return best
    }

    /**
     * The plot's state description: `"2 series · sorted-up n^2, random n log n · over budget at n = 64"`; "within
     * budget" when the case has a budget and nothing broke it; "No sweeps yet" without data.
     */
    fun stateDescription(series: List<TunnelSeriesUi>, budget: TunnelBudgetUi?): String {
        val shown = series.filter { it.visible && it.points.isNotEmpty() }
        if (series.none { it.points.isNotEmpty() }) return "No sweeps yet"
        val parts = ArrayList<String>(3)
        parts += if (shown.size == 1) "1 series" else "${shown.size} series"
        val fits = shown.mapNotNull { s -> s.fit?.let { "${s.familyLabel} ${it.label}" } }
        if (fits.isNotEmpty()) parts += fits.joinToString(", ")
        if (budget != null) {
            val over = shown.mapNotNull { it.firstOverBudget?.n }.minOrNull()
            parts += if (over != null) "over budget at n = $over" else "within budget"
        }
        return parts.joinToString(" · ")
    }
}
