package dev.counterproof.app.engine.tunnel

import kotlinx.serialization.Serializable
import kotlin.math.log2
import kotlin.math.pow

/**
 * Growth classes for the Wind Tunnel and Stress budgets (blueprint Section 4.5), ordered from slowest to fastest.
 * [g] is never below 1 for `n >= 1`, so a budget `c * g(n)` is positive for every size; logarithms are base 2 and
 * floored at `log2(2) = 1`. This is one of the few engine places that uses `Double`; it never feeds a trace hash.
 */
@Serializable
enum class ComplexityClass(val label: String) {
    CONSTANT("1"),
    LOG_N("log n"),
    N("n"),
    N_LOG_N("n log n"),
    N_SQUARED("n^2"),
    N_SQUARED_LOG_N("n^2 log n"),
    N_CUBED("n^3"),
    EXPONENTIAL("2^n"),
    ;

    fun g(n: Double): Double {
        val m = if (n < 1.0) 1.0 else n
        val lg = log2(if (m < 2.0) 2.0 else m)
        return when (this) {
            CONSTANT -> 1.0
            LOG_N -> lg
            N -> m
            N_LOG_N -> m * lg
            N_SQUARED -> m * m
            N_SQUARED_LOG_N -> m * m * lg
            N_CUBED -> m * m * m
            EXPONENTIAL -> 2.0.pow(m)
        }
    }
}
