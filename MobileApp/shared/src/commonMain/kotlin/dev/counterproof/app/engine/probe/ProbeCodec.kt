package dev.counterproof.app.engine.probe

import dev.counterproof.app.engine.util.ByteSink
import dev.counterproof.app.engine.util.ByteSource
import dev.counterproof.app.engine.util.Varint
import dev.counterproof.app.engine.util.Wtf8

/**
 * The canonical byte form of probes and VM results. Every value starts with a one-byte [Tag]; integers are zigzag
 * varints, strings are [Wtf8] (UTF-8, plus a lossless form for unpaired surrogates) with a varint byte length, and
 * lists carry a varint count. Equal values always encode to equal bytes and different values to different bytes, so
 * lanes are compared (and trace-hashed) by bytes. Decoding accepts only canonical bytes: anything that would not
 * re-encode to the same bytes (overlong varints, ill-formed strings, ...) is rejected.
 *
 * Result-only shapes: [Tag.CHAR], [Tag.UNIT], [Tag.INTERVAL], [Tag.EDGE], [Tag.LIST] (followed by the element tag,
 * the count and untagged payloads) and [Tag.INT_MAP] (count, then key/value pairs sorted by key).
 */
object ProbeCodec {
    object Tag {
        const val INT = 0x01
        const val LONG = 0x02
        const val BOOL = 0x03
        const val STR = 0x04
        const val INTS = 0x05
        const val LONGS = 0x06
        const val BOOLS = 0x07
        const val INTERVALS = 0x08
        const val TREE = 0x09
        const val GRAPH = 0x0A
        const val CHAR = 0x10
        const val UNIT = 0x11
        const val INTERVAL = 0x12
        const val EDGE = 0x13
        const val LIST = 0x14
        const val INT_MAP = 0x15
        const val PROBE = 0x20
    }

    // ------------------------------------------------------------------ encoding

    fun encode(probe: Probe): ByteArray {
        val out = ByteSink()
        out.write(Tag.PROBE)
        Varint.writeSize(out, probe.values.size)
        for (v in probe.values) writeValue(out, v)
        return out.toByteArray()
    }

    fun encode(value: ProbeValue): ByteArray = ByteSink().also { writeValue(it, value) }.toByteArray()

    fun writeValue(out: ByteSink, value: ProbeValue) {
        when (value) {
            is ProbeValue.IntV -> {
                out.write(Tag.INT)
                Varint.writeInt(out, value.value)
            }

            is ProbeValue.LongV -> {
                out.write(Tag.LONG)
                Varint.writeLong(out, value.value)
            }

            is ProbeValue.BoolV -> {
                out.write(Tag.BOOL)
                out.write(if (value.value) 1 else 0)
            }

            is ProbeValue.StrV -> {
                out.write(Tag.STR)
                writeString(out, value.value)
            }

            is ProbeValue.IntArrV -> {
                out.write(Tag.INTS)
                Varint.writeSize(out, value.values.size)
                for (x in value.values) Varint.writeInt(out, x)
            }

            is ProbeValue.LongArrV -> {
                out.write(Tag.LONGS)
                Varint.writeSize(out, value.values.size)
                for (x in value.values) Varint.writeLong(out, x)
            }

            is ProbeValue.BoolArrV -> {
                out.write(Tag.BOOLS)
                Varint.writeSize(out, value.values.size)
                for (x in value.values) out.write(if (x) 1 else 0)
            }

            is ProbeValue.IntervalsV -> {
                out.write(Tag.INTERVALS)
                Varint.writeSize(out, value.items.size)
                for (it in value.items) writeInterval(out, it.start, it.end)
            }

            is ProbeValue.TreeV -> {
                out.write(Tag.TREE)
                Varint.writeSize(out, value.parent.size)
                for (x in value.parent) Varint.writeInt(out, x)
            }

            is ProbeValue.GraphV -> {
                out.write(Tag.GRAPH)
                Varint.writeSize(out, value.n)
                out.write(if (value.directed) 1 else 0)
                Varint.writeSize(out, value.edges.size)
                for (e in value.edges) writeEdge(out, e.u, e.v, e.w)
            }
        }
    }

    fun writeString(out: ByteSink, s: String) {
        val bytes = Wtf8.encode(s)
        Varint.writeSize(out, bytes.size)
        out.write(bytes)
    }

    /** Untagged interval payload. */
    fun writeInterval(out: ByteSink, start: Int, end: Int) {
        Varint.writeInt(out, start)
        Varint.writeInt(out, end)
    }

    /** Untagged edge payload. */
    fun writeEdge(out: ByteSink, u: Int, v: Int, w: Int) {
        Varint.writeInt(out, u)
        Varint.writeInt(out, v)
        Varint.writeInt(out, w)
    }

    // ------------------------------------------------------------------ decoding

    fun decodeProbe(bytes: ByteArray): Probe {
        val src = ByteSource(bytes)
        require(src.read() == Tag.PROBE) { "Not a canonical probe" }
        val n = Varint.readSize(src)
        val values = List(n) { readValue(src) }
        require(src.remaining == 0) { "Trailing bytes after probe" }
        val probe = Probe(values)
        require(encode(probe).contentEquals(bytes)) { "Non-canonical probe encoding" }
        return probe
    }

    fun decodeValue(bytes: ByteArray): ProbeValue {
        val src = ByteSource(bytes)
        val v = readValue(src)
        require(src.remaining == 0) { "Trailing bytes after value" }
        require(encode(v).contentEquals(bytes)) { "Non-canonical value encoding" }
        return v
    }

    fun readValue(src: ByteSource): ProbeValue = when (val tag = src.read()) {
        Tag.INT -> ProbeValue.IntV(Varint.readInt(src))

        Tag.LONG -> ProbeValue.LongV(Varint.readLong(src))

        Tag.BOOL -> ProbeValue.BoolV(readBool(src))

        Tag.STR -> ProbeValue.StrV(readString(src))

        Tag.INTS -> ProbeValue.IntArrV(List(Varint.readSize(src)) { Varint.readInt(src) })

        Tag.LONGS -> ProbeValue.LongArrV(List(Varint.readSize(src)) { Varint.readLong(src) })

        Tag.BOOLS -> ProbeValue.BoolArrV(List(Varint.readSize(src)) { readBool(src) })

        Tag.INTERVALS -> ProbeValue.IntervalsV(List(Varint.readSize(src)) { IntervalV(Varint.readInt(src), Varint.readInt(src)) })

        Tag.TREE -> ProbeValue.TreeV(List(Varint.readSize(src)) { Varint.readInt(src) })

        Tag.GRAPH -> {
            val n = Varint.readSize(src)
            val directed = readBool(src)
            val edges = List(Varint.readSize(src)) { EdgeV(Varint.readInt(src), Varint.readInt(src), Varint.readInt(src)) }
            ProbeValue.GraphV(n, edges, directed)
        }

        else -> throw IllegalArgumentException("Unknown probe value tag $tag")
    }

    private fun readBool(src: ByteSource): Boolean = when (val b = src.read()) {
        0 -> false
        1 -> true
        else -> throw IllegalArgumentException("Invalid Boolean byte $b")
    }

    private fun readString(src: ByteSource): String = Wtf8.decode(src.read(Varint.readSize(src)))

    // ------------------------------------------------------------------ rendering

    /**
     * Human-readable text of any canonical value or probe (results included): `3`, `5L`, `true`, `"ab"`, `'c'`,
     * `Unit`, `[1, 2]`, `Interval(1, 3)`, `Edge(0, 1, 5)`, `{1=2}`, `Graph(n=3, directed, [0->1:1])`, ...
     */
    fun render(bytes: ByteArray): String {
        val src = ByteSource(bytes)
        val sb = StringBuilder()
        if (bytes.isNotEmpty() && (bytes[0].toInt() and 0xFF) == Tag.PROBE) {
            src.read()
            val n = Varint.readSize(src)
            for (i in 0 until n) {
                if (i > 0) sb.append(", ")
                renderTagged(src, sb)
            }
        } else {
            renderTagged(src, sb)
        }
        return sb.toString()
    }

    private fun renderTagged(src: ByteSource, sb: StringBuilder) = renderPayload(src.read(), src, sb)

    private fun renderPayload(tag: Int, src: ByteSource, sb: StringBuilder) {
        when (tag) {
            Tag.INT -> sb.append(Varint.readInt(src))

            Tag.LONG -> sb.append(Varint.readLong(src)).append('L')

            Tag.BOOL -> sb.append(readBool(src))

            Tag.STR -> sb.append('"').append(readString(src)).append('"')

            Tag.CHAR -> sb.append('\'').append(Varint.readInt(src).toChar()).append('\'')

            Tag.UNIT -> sb.append("Unit")

            Tag.INTS, Tag.TREE -> renderList(src, sb, if (tag == Tag.TREE) "tree[" else "[") { sb.append(Varint.readInt(src)) }

            Tag.LONGS -> renderList(src, sb, "[") { sb.append(Varint.readLong(src)).append('L') }

            Tag.BOOLS -> renderList(src, sb, "[") { sb.append(readBool(src)) }

            Tag.INTERVALS -> renderList(src, sb, "[") { renderPayload(Tag.INTERVAL, src, sb) }

            Tag.INTERVAL -> sb.append("Interval(").append(Varint.readInt(src)).append(", ").append(Varint.readInt(src)).append(')')

            Tag.EDGE -> sb.append("Edge(").append(Varint.readInt(src)).append(", ").append(Varint.readInt(src)).append(", ")
                .append(Varint.readInt(src)).append(')')

            Tag.LIST -> {
                val element = src.read()
                renderList(src, sb, "[") { renderPayload(element, src, sb) }
            }

            Tag.INT_MAP -> {
                val n = Varint.readSize(src)
                sb.append('{')
                for (i in 0 until n) {
                    if (i > 0) sb.append(", ")
                    sb.append(Varint.readInt(src)).append('=').append(Varint.readInt(src))
                }
                sb.append('}')
            }

            Tag.GRAPH -> {
                val n = Varint.readSize(src)
                val directed = readBool(src)
                sb.append("Graph(n=").append(n).append(if (directed) ", directed, " else ", undirected, ")
                renderList(src, sb, "[") {
                    sb.append(Varint.readInt(src)).append(if (directed) "->" else "-").append(Varint.readInt(src))
                        .append(':').append(Varint.readInt(src))
                }
                sb.append(')')
            }

            else -> throw IllegalArgumentException("Unknown value tag $tag")
        }
    }

    private inline fun renderList(src: ByteSource, sb: StringBuilder, open: String, item: () -> Unit) {
        val n = Varint.readSize(src)
        sb.append(open)
        for (i in 0 until n) {
            if (i > 0) sb.append(", ")
            item()
        }
        sb.append(']')
    }
}
