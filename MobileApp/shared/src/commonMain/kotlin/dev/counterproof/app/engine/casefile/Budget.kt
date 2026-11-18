package dev.counterproof.app.engine.casefile

import dev.counterproof.app.engine.tunnel.ComplexityClass
import kotlinx.serialization.Serializable

/**
 * A Stress claim's cost bound: a lane may spend at most `constant * bound.g(n)` fuel on a probe whose [sizeParam]
 * has `n` elements (blueprint Section 4.5). Uses `Double` by design; it only ever compares against a fuel count.
 */
@Serializable
data class Budget(val bound: ComplexityClass, val constant: Double, val sizeParam: String) {
    fun at(n: Int): Long {
        val v = constant * bound.g(n.toDouble())
        return if (v >= Long.MAX_VALUE.toDouble()) Long.MAX_VALUE else v.toLong()
    }
}
