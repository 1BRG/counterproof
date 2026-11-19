package dev.counterproof.app.engine.probe

import dev.counterproof.app.engine.probe.ProbeCodec.Tag
import dev.counterproof.app.engine.util.ByteSource
import dev.counterproof.app.engine.util.Varint
import dev.counterproof.app.engine.util.Wtf8

/**
 * A structured view of a canonical value: a lane's result bytes ([decode]) or a probe value ([of]). Guards read element
 * counts, orders and multisets from it; the Distiller renders Kotlin literals from it; the Idempotent guard turns a
 * result back into the [ProbeValue] of a parameter ([toProbeValue]).
 *
 * Containers keep the [ProbeCodec] tag they came from, because `IntArray` (`INTS`) and `List<Int>` (`LIST` of `INT`)
 * are different Kotlin types although they hold the same numbers.
 */
sealed interface ResultValue {
    data class IntR(val value: Int) : ResultValue

    data class LongR(val value: Long) : ResultValue

    data class BoolR(val value: Boolean) : ResultValue

    data class CharR(val code: Int) : ResultValue

    data class StrR(val value: String) : ResultValue

    data object UnitR : ResultValue

    data class IntervalR(val start: Int, val end: Int) : ResultValue

    data class EdgeR(val u: Int, val v: Int, val w: Int) : ResultValue

    /** A primitive array or a probe-only sequence: [tag] is `INTS`, `LONGS`, `BOOLS`, `INTERVALS` or `TREE`. */
    data class ArrayR(val tag: Int, val items: List<ResultValue>) : ResultValue

    /** `List<T>`: [elementTag] is `INT`, `LONG`, `BOOL`, `STR`, `INTERVAL` or `EDGE`. */
    data class ListR(val elementTag: Int, val items: List<ResultValue>) : ResultValue

    /** An `IntMap`, entries sorted by key. */
    data class MapR(val entries: List<Pair<Int, Int>>) : ResultValue

    data class GraphR(val n: Int, val directed: Boolean, val edges: List<EdgeR>) : ResultValue

    /** The elements a guard counts, orders or compares as a multiset; null for a scalar or a record. */
    fun elements(): List<ResultValue>? = when (this) {
        is ArrayR -> items
        is ListR -> items
        is StrR -> value.map { CharR(it.code) }
        is GraphR -> edges
        is MapR -> entries.map { IntervalR(it.first, it.second) }
        else -> null
    }

    /** Element count (see [elements]); null for a scalar or a record. */
    fun count(): Int? = when (this) {
        is StrR -> value.length
        is MapR -> entries.size
        else -> elements()?.size
    }

    /**
     * The comparison key of a scalar or record (an element of a sequence): numbers, char codes, interval and edge fields,
     * or a string's char codes. Keys compare lexicographically with [compareKeys]; null for a container.
     */
    fun key(): LongArray? = when (this) {
        is IntR -> longArrayOf(value.toLong())
        is LongR -> longArrayOf(value)
        is BoolR -> longArrayOf(if (value) 1L else 0L)
        is CharR -> longArrayOf(code.toLong())
        is StrR -> LongArray(value.length) { value[it].code.toLong() }
        is IntervalR -> longArrayOf(start.toLong(), end.toLong())
        is EdgeR -> longArrayOf(u.toLong(), v.toLong(), w.toLong())
        UnitR, is ArrayR, is ListR, is MapR, is GraphR -> null
    }

    /**
     * This result as a value of a probe parameter of [type], or null when the shapes do not match (an `IntArray` or
     * `List<Int>` result feeds an `IntArrP` or `TreeP` parameter, a `List<Interval>` an `IntervalsP`, ...). The value is
     * not repaired or validated.
     */
    fun toProbeValue(type: ParamType): ProbeValue? {
        fun ints(): List<Int>? = when {
            this is ArrayR && tag == Tag.INTS -> items.map { (it as IntR).value }
            this is ListR && elementTag == Tag.INT -> items.map { (it as IntR).value }
            else -> null
        }
        return when (type) {
            is ParamType.IntP -> (this as? IntR)?.let { ProbeValue.IntV(it.value) }

            is ParamType.LongP -> (this as? LongR)?.let { ProbeValue.LongV(it.value) }

            ParamType.BoolP -> (this as? BoolR)?.let { ProbeValue.BoolV(it.value) }

            is ParamType.StrP -> (this as? StrR)?.let { ProbeValue.StrV(it.value) }

            is ParamType.IntArrP -> ints()?.let { ProbeValue.IntArrV(it) }

            is ParamType.LongArrP -> when {
                this is ArrayR && tag == Tag.LONGS -> ProbeValue.LongArrV(items.map { (it as LongR).value })
                this is ListR && elementTag == Tag.LONG -> ProbeValue.LongArrV(items.map { (it as LongR).value })
                else -> null
            }

            is ParamType.IntervalsP -> if (this is ListR && elementTag == Tag.INTERVAL) {
                ProbeValue.IntervalsV(items.map { (it as IntervalR).let { r -> IntervalV(r.start, r.end) } })
            } else {
                null
            }

            is ParamType.TreeP -> ints()?.let { ProbeValue.TreeV(it) }

            is ParamType.GraphP -> (this as? GraphR)?.let { g -> ProbeValue.GraphV(g.n, g.edges.map { EdgeV(it.u, it.v, it.w) }, g.directed) }
        }
    }

    /** Readable text in [ProbeCodec.render]'s style: `3`, `5L`, `'c'`, `[1, 2]`, `Interval(1, 3)`, ... */
    fun render(): String = when (this) {
        is IntR -> value.toString()
        is LongR -> "${value}L"
        is BoolR -> value.toString()
        is CharR -> "'${code.toChar()}'"
        is StrR -> "\"$value\""
        UnitR -> "Unit"
        is IntervalR -> "Interval($start, $end)"
        is EdgeR -> "Edge($u, $v, $w)"
        is ArrayR -> items.joinToString(", ", if (tag == Tag.TREE) "tree[" else "[", "]") { it.render() }
        is ListR -> items.joinToString(", ", "[", "]") { it.render() }
        is MapR -> entries.joinToString(", ", "{", "}") { "${it.first}=${it.second}" }
        is GraphR -> "Graph(n=$n, ${if (directed) "directed" else "undirected"}, ${edges.joinToString(", ", "[", "]") { "${it.u}-${it.v}:${it.w}" }})"
    }

    companion object {
        /** Decodes canonical bytes (a lane result or a single probe value); throws [IllegalArgumentException] when malformed. */
        fun decode(bytes: ByteArray): ResultValue {
            val src = ByteSource(bytes)
            val v = read(src.read(), src)
            require(src.remaining == 0) { "Trailing bytes after value" }
            return v
        }

        /** The structured view of a probe value. */
        fun of(value: ProbeValue): ResultValue = when (value) {
            is ProbeValue.IntV -> IntR(value.value)
            is ProbeValue.LongV -> LongR(value.value)
            is ProbeValue.BoolV -> BoolR(value.value)
            is ProbeValue.StrV -> StrR(value.value)
            is ProbeValue.IntArrV -> ArrayR(Tag.INTS, value.values.map { IntR(it) })
            is ProbeValue.LongArrV -> ArrayR(Tag.LONGS, value.values.map { LongR(it) })
            is ProbeValue.BoolArrV -> ArrayR(Tag.BOOLS, value.values.map { BoolR(it) })
            is ProbeValue.IntervalsV -> ArrayR(Tag.INTERVALS, value.items.map { IntervalR(it.start, it.end) })
            is ProbeValue.TreeV -> ArrayR(Tag.TREE, value.parent.map { IntR(it) })
            is ProbeValue.GraphV -> GraphR(value.n, value.directed, value.edges.map { EdgeR(it.u, it.v, it.w) })
        }

        /** Lexicographic order of two [key]s; a proper prefix is smaller. */
        fun compareKeys(a: LongArray, b: LongArray): Int {
            for (i in 0 until minOf(a.size, b.size)) {
                val c = a[i].compareTo(b[i])
                if (c != 0) return c
            }
            return a.size.compareTo(b.size)
        }

        /** Whether [a] and [b] hold the same elements with the same multiplicities (by [key]). */
        fun sameMultiset(a: List<ResultValue>, b: List<ResultValue>): Boolean {
            if (a.size != b.size) return false
            val ka = a.map { it.key() ?: return false }.sortedWith(::compareKeys)
            val kb = b.map { it.key() ?: return false }.sortedWith(::compareKeys)
            return ka.indices.all { ka[it].contentEquals(kb[it]) }
        }

        private fun read(tag: Int, src: ByteSource): ResultValue = when (tag) {
            Tag.INT -> IntR(Varint.readInt(src))

            Tag.LONG -> LongR(Varint.readLong(src))

            Tag.BOOL -> BoolR(readBool(src))

            Tag.CHAR -> CharR(Varint.readInt(src))

            Tag.UNIT -> UnitR

            Tag.STR -> StrR(Wtf8.decode(src.read(Varint.readSize(src))))

            Tag.INTERVAL -> IntervalR(Varint.readInt(src), Varint.readInt(src))

            Tag.EDGE -> EdgeR(Varint.readInt(src), Varint.readInt(src), Varint.readInt(src))

            Tag.INTS, Tag.TREE -> ArrayR(tag, List(Varint.readSize(src)) { IntR(Varint.readInt(src)) })

            Tag.LONGS -> ArrayR(tag, List(Varint.readSize(src)) { LongR(Varint.readLong(src)) })

            Tag.BOOLS -> ArrayR(tag, List(Varint.readSize(src)) { BoolR(readBool(src)) })

            Tag.INTERVALS -> ArrayR(tag, List(Varint.readSize(src)) { IntervalR(Varint.readInt(src), Varint.readInt(src)) })

            Tag.LIST -> {
                val element = src.read()
                require(element in LIST_ELEMENTS) { "Invalid list element tag $element" }
                ListR(element, List(Varint.readSize(src)) { read(element, src) })
            }

            Tag.INT_MAP -> MapR(List(Varint.readSize(src)) { Varint.readInt(src) to Varint.readInt(src) })

            Tag.GRAPH -> {
                val n = Varint.readSize(src)
                val directed = readBool(src)
                GraphR(n, directed, List(Varint.readSize(src)) { EdgeR(Varint.readInt(src), Varint.readInt(src), Varint.readInt(src)) })
            }

            else -> throw IllegalArgumentException("Unknown value tag $tag")
        }

        private val LIST_ELEMENTS = setOf(Tag.INT, Tag.LONG, Tag.BOOL, Tag.STR, Tag.INTERVAL, Tag.EDGE)

        private fun readBool(src: ByteSource): Boolean = when (val b = src.read()) {
            0 -> false
            1 -> true
            else -> throw IllegalArgumentException("Invalid Boolean byte $b")
        }
    }
}
