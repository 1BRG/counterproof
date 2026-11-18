package dev.counterproof.app.engine.casefile

import dev.counterproof.app.engine.tunnel.ComplexityClass
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A property a lane must satisfy with no vote (blueprint Section 4.3). Checked per probe by `GuardChecker` (Epic 8),
 * except [ComplexityBounded], which is swept by the Wind Tunnel.
 */
@Serializable
sealed interface Guard {
    /** Requires one parameter whose type equals the return type: feeding the result back gives the same result. */
    @Serializable
    @SerialName("idempotent")
    data object Idempotent : Guard

    /** Reordering the named array, interval list or edge list does not change the result. */
    @Serializable
    @SerialName("order-insensitive")
    data class OrderInsensitive(val param: String) : Guard

    /** The result has as many elements as the named parameter (or no more, when [allowShorter]). */
    @Serializable
    @SerialName("length-preserving")
    data class LengthPreserving(val param: String, val allowShorter: Boolean = false) : Guard

    /** The lane's cost curve on [sizeParam] never fits a class above [bound]. */
    @Serializable
    @SerialName("complexity")
    data class ComplexityBounded(val bound: ComplexityClass, val sizeParam: String) : Guard

    /** P1: the result is sorted ascending. */
    @Serializable
    @SerialName("sorted-output")
    data object SortedOutput : Guard

    /** P1: the result is a permutation of the named parameter. */
    @Serializable
    @SerialName("permutation")
    data class PermutationOfInput(val param: String) : Guard
}

/** The parameter a guard names, if any. */
val Guard.paramName: String?
    get() = when (this) {
        is Guard.OrderInsensitive -> param
        is Guard.LengthPreserving -> param
        is Guard.ComplexityBounded -> sizeParam
        is Guard.PermutationOfInput -> param
        Guard.Idempotent, Guard.SortedOutput -> null
    }
