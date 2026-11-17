package dev.counterproof.app.engine.probe

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One argument of a probe, in the canonical structured form shared by builders, the VM and capsules. */
@Serializable
sealed interface ProbeValue {
    @Serializable
    @SerialName("int")
    data class IntV(val value: Int) : ProbeValue

    @Serializable
    @SerialName("long")
    data class LongV(val value: Long) : ProbeValue

    @Serializable
    @SerialName("bool")
    data class BoolV(val value: Boolean) : ProbeValue

    @Serializable
    @SerialName("str")
    data class StrV(val value: String) : ProbeValue

    @Serializable
    @SerialName("ints")
    data class IntArrV(val values: List<Int>) : ProbeValue

    @Serializable
    @SerialName("longs")
    data class LongArrV(val values: List<Long>) : ProbeValue

    @Serializable
    @SerialName("bools")
    data class BoolArrV(val values: List<Boolean>) : ProbeValue

    @Serializable
    @SerialName("intervals")
    data class IntervalsV(val items: List<IntervalV>) : ProbeValue

    /** A rooted tree as a parent array (`-1` for the root). Marshals into an `IntArray` parameter. */
    @Serializable
    @SerialName("tree")
    data class TreeV(val parent: List<Int>) : ProbeValue

    @Serializable
    @SerialName("graph")
    data class GraphV(val n: Int, val edges: List<EdgeV>, val directed: Boolean) : ProbeValue
}

@Serializable
data class IntervalV(val start: Int, val end: Int)

@Serializable
data class EdgeV(val u: Int, val v: Int, val w: Int = 1)
