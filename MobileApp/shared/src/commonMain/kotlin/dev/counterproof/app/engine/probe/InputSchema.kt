package dev.counterproof.app.engine.probe

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The declared type and bounds of one probe parameter (blueprint Section 4.2). */
@Serializable
sealed interface ParamType {
    @Serializable
    @SerialName("int")
    data class IntP(val min: Int, val max: Int) : ParamType

    @Serializable
    @SerialName("long")
    data class LongP(val min: Long, val max: Long) : ParamType

    @Serializable
    @SerialName("bool")
    data object BoolP : ParamType

    @Serializable
    @SerialName("str")
    data class StrP(val alphabet: String, val minLength: Int, val maxLength: Int) : ParamType

    @Serializable
    @SerialName("ints")
    data class IntArrP(val minLength: Int, val maxLength: Int, val min: Int, val max: Int) : ParamType

    @Serializable
    @SerialName("longs")
    data class LongArrP(val minLength: Int, val maxLength: Int, val min: Long, val max: Long) : ParamType

    @Serializable
    @SerialName("intervals")
    data class IntervalsP(val minCount: Int, val maxCount: Int, val min: Int, val max: Int) : ParamType

    /** A parent array with `parent[0] = -1` and `0 <= parent[i] < i`. */
    @Serializable
    @SerialName("tree")
    data class TreeP(val minNodes: Int, val maxNodes: Int) : ParamType

    @Serializable
    @SerialName("graph")
    data class GraphP(
        val minNodes: Int,
        val maxNodes: Int,
        val maxEdges: Int,
        val directed: Boolean,
        val weightMin: Int,
        val weightMax: Int,
        val simple: Boolean,
    ) : ParamType
}

/** One named parameter. [builderMax] is the largest size the touch builder offers; brushes may go to the schema maximum. */
@Serializable
data class ParamSpec(val name: String, val type: ParamType, val builderMax: Int? = null)

@Serializable
data class InputSchema(val params: List<ParamSpec>, val magnitude: Long = 2147483648L)

/** The polynomial hash a case's lanes use, so `collision-pair` can target it. `modulus <= 0` means wrapping 64-bit. */
@Serializable
data class HashHint(val base: Long, val modulus: Long)

/** The smallest, simplest valid value of this type. */
fun ParamType.defaultValue(): ProbeValue = when (this) {
    is ParamType.IntP -> ProbeValue.IntV(0.coerceIn(min, max))

    is ParamType.LongP -> ProbeValue.LongV(0L.coerceIn(min, max))

    ParamType.BoolP -> ProbeValue.BoolV(false)

    is ParamType.StrP -> ProbeValue.StrV(fillChar().toString().repeat(minLength.coerceAtLeast(0)))

    is ParamType.IntArrP -> ProbeValue.IntArrV(List(minLength.coerceAtLeast(0)) { 0.coerceIn(min, max) })

    is ParamType.LongArrP -> ProbeValue.LongArrV(List(minLength.coerceAtLeast(0)) { 0L.coerceIn(min, max) })

    is ParamType.IntervalsP -> {
        val c = 0.coerceIn(min, max)
        ProbeValue.IntervalsV(List(minCount.coerceAtLeast(0)) { IntervalV(c, c) })
    }

    is ParamType.TreeP -> ProbeValue.TreeV(bamboo(minNodes.coerceAtLeast(0)))

    is ParamType.GraphP -> ProbeValue.GraphV(minNodes.coerceAtLeast(0), emptyList(), directed)
}

/** Boundary values of this type: each bound (min, max, empty, longest) alone. Never empty. */
fun ParamType.extremeValues(): List<ProbeValue> {
    val out = when (this) {
        is ParamType.IntP -> listOf(ProbeValue.IntV(min), ProbeValue.IntV(max))

        is ParamType.LongP -> listOf(ProbeValue.LongV(min), ProbeValue.LongV(max))

        ParamType.BoolP -> listOf(ProbeValue.BoolV(false), ProbeValue.BoolV(true))

        is ParamType.StrP -> {
            val first = fillChar()
            val last = if (alphabet.isEmpty()) first else alphabet.last()
            listOf(
                ProbeValue.StrV(first.toString().repeat(minLength.coerceAtLeast(0))),
                ProbeValue.StrV(first.toString().repeat(maxLength.coerceAtLeast(0))),
                ProbeValue.StrV(last.toString().repeat(maxLength.coerceAtLeast(0))),
            )
        }

        is ParamType.IntArrP -> listOf(minLength, maxLength).flatMap { n ->
            listOf(min, max).map { x -> ProbeValue.IntArrV(List(n.coerceAtLeast(0)) { x }) }
        }

        is ParamType.LongArrP -> listOf(minLength, maxLength).flatMap { n ->
            listOf(min, max).map { x -> ProbeValue.LongArrV(List(n.coerceAtLeast(0)) { x }) }
        }

        is ParamType.IntervalsP -> listOf(
            ProbeValue.IntervalsV(List(minCount.coerceAtLeast(0)) { IntervalV(min, min) }),
            ProbeValue.IntervalsV(List(maxCount.coerceAtLeast(0)) { IntervalV(min, max) }),
            ProbeValue.IntervalsV(List(maxCount.coerceAtLeast(0)) { IntervalV(max, max) }),
        )

        is ParamType.TreeP -> listOf(
            ProbeValue.TreeV(bamboo(minNodes.coerceAtLeast(0))),
            ProbeValue.TreeV(bamboo(maxNodes.coerceAtLeast(0))),
            ProbeValue.TreeV(List(maxNodes.coerceAtLeast(0)) { if (it == 0) -1 else 0 }),
        )

        is ParamType.GraphP -> {
            val n = maxNodes.coerceAtLeast(0)
            listOf(
                ProbeValue.GraphV(minNodes.coerceAtLeast(0), emptyList(), directed),
                ProbeValue.GraphV(n, emptyList(), directed),
                ProbeValue.GraphV(n, denseEdges(n, maxEdges, directed, simple, weightMin), directed),
                ProbeValue.GraphV(n, denseEdges(n, maxEdges, directed, simple, weightMax), directed),
            )
        }
    }
    return out.distinct()
}

/** The probe whose every parameter is [ParamType.defaultValue]. */
fun InputSchema.defaultProbe(): Probe = Probe(params.map { it.type.defaultValue() })

/**
 * Boundary probes: each parameter in turn takes each of its [extremeValues] while the others stay at their default.
 * Distinct, in parameter order. Used by validator calibration.
 */
fun InputSchema.extremeProbes(): List<Probe> {
    val base = params.map { it.type.defaultValue() }
    val out = ArrayList<Probe>()
    for ((i, spec) in params.withIndex()) {
        for (v in spec.type.extremeValues()) {
            out += Probe(base.toMutableList().also { it[i] = v })
        }
    }
    return out.distinct()
}

internal fun ParamType.StrP.fillChar(): Char = if (alphabet.isEmpty()) 'a' else alphabet[0]

internal fun bamboo(n: Int): List<Int> = List(n) { it - 1 }

/** Up to [count] edges in a fixed order: all pairs `u < v` (or `u != v` when directed), then repeats/loops if not simple. */
internal fun denseEdges(n: Int, count: Int, directed: Boolean, simple: Boolean, w: Int): List<EdgeV> {
    val out = ArrayList<EdgeV>()
    if (n <= 0 || count <= 0) return out
    outer@ for (u in 0 until n) {
        for (v in 0 until n) {
            if (u == v || (!directed && v < u)) continue
            if (out.size >= count) break@outer
            out += EdgeV(u, v, w)
        }
    }
    if (!simple) {
        var i = 0
        while (out.size < count) {
            out += EdgeV(i % n, i % n, w)
            i++
        }
    }
    return out
}
