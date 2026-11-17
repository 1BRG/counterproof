package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.probe.ProbeCodec.Tag
import dev.counterproof.app.engine.util.ByteSink
import dev.counterproof.app.engine.util.Varint

/** Encodes a returned slot value of a given static type into [ProbeCodec]'s canonical bytes. */
internal object ResultEncoder {
    fun encode(type: KiteType, value: Long, heap: Heap): ByteArray {
        val out = ByteSink()
        write(out, type, value, heap)
        return out.toByteArray()
    }

    private fun write(out: ByteSink, type: KiteType, v: Long, heap: Heap) {
        when (type) {
            KiteType.Int -> tagged(out, Tag.INT) { Varint.writeInt(out, v.toInt()) }

            KiteType.Long -> tagged(out, Tag.LONG) { Varint.writeLong(out, v) }

            KiteType.Boolean -> tagged(out, Tag.BOOL) { out.write(if (v != 0L) 1 else 0) }

            KiteType.Char -> tagged(out, Tag.CHAR) { Varint.writeInt(out, v.toInt()) }

            KiteType.Unit -> out.write(Tag.UNIT)

            KiteType.String -> tagged(out, Tag.STR) { payload(out, type, v, heap) }

            KiteType.Interval -> tagged(out, Tag.INTERVAL) { payload(out, type, v, heap) }

            KiteType.Edge -> tagged(out, Tag.EDGE) { payload(out, type, v, heap) }

            KiteType.IntArray -> {
                val a = (heap[v.toInt()] as HeapObject.Ints).a
                out.write(Tag.INTS)
                Varint.writeSize(out, a.size)
                for (x in a) Varint.writeInt(out, x)
            }

            KiteType.LongArray -> {
                val a = (heap[v.toInt()] as HeapObject.Longs).a
                out.write(Tag.LONGS)
                Varint.writeSize(out, a.size)
                for (x in a) Varint.writeLong(out, x)
            }

            KiteType.BooleanArray -> {
                val a = (heap[v.toInt()] as HeapObject.Bools).a
                out.write(Tag.BOOLS)
                Varint.writeSize(out, a.size)
                for (x in a) out.write(if (x) 1 else 0)
            }

            KiteType.Graph -> {
                val g = heap[v.toInt()] as HeapObject.GraphObj
                out.write(Tag.GRAPH)
                Varint.writeSize(out, g.n)
                out.write(if (g.directed) 1 else 0)
                Varint.writeSize(out, g.m)
                for (i in 0 until g.m) ProbeCodec.writeEdge(out, g.eu[i], g.ev[i], g.ew[i])
            }

            KiteType.IntMap -> {
                val map = (heap[v.toInt()] as HeapObject.IntMapObj).map
                val keys = map.sortedKeys()
                out.write(Tag.INT_MAP)
                Varint.writeSize(out, keys.size)
                for (k in keys) {
                    Varint.writeInt(out, k)
                    Varint.writeInt(out, map.get(k, 0))
                }
            }

            is KiteType.ListOf -> {
                val list = heap[v.toInt()] as HeapObject.ListObj
                out.write(Tag.LIST)
                out.write(elementTag(type.element))
                Varint.writeSize(out, list.size)
                for (i in 0 until list.size) payload(out, type.element, list.data[i], heap)
            }
        }
    }

    private inline fun tagged(out: ByteSink, tag: Int, body: () -> Unit) {
        out.write(tag)
        body()
    }

    private fun elementTag(type: KiteType): Int = when (type) {
        KiteType.Int -> Tag.INT
        KiteType.Long -> Tag.LONG
        KiteType.Boolean -> Tag.BOOL
        KiteType.String -> Tag.STR
        KiteType.Interval -> Tag.INTERVAL
        KiteType.Edge -> Tag.EDGE
        else -> error("Not a list element type: $type")
    }

    /** The untagged payload of a scalar or record. */
    private fun payload(out: ByteSink, type: KiteType, v: Long, heap: Heap) {
        when (type) {
            KiteType.Int -> Varint.writeInt(out, v.toInt())
            KiteType.Long -> Varint.writeLong(out, v)
            KiteType.Boolean -> out.write(if (v != 0L) 1 else 0)
            KiteType.String -> ProbeCodec.writeString(out, (heap[v.toInt()] as HeapObject.Str).value)
            KiteType.Interval -> (heap[v.toInt()] as HeapObject.IntervalObj).let { ProbeCodec.writeInterval(out, it.start, it.end) }
            KiteType.Edge -> (heap[v.toInt()] as HeapObject.EdgeObj).let { ProbeCodec.writeEdge(out, it.u, it.v, it.w) }
            else -> error("No payload form for $type")
        }
    }
}
