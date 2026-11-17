package dev.counterproof.app.engine.util

import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.vm.IntMapImpl
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EngineUtilTest {
    @Test
    fun fnv1aMatchesReferenceVectors() {
        assertEquals("cbf29ce484222325", StableHash.hex(StableHash.fnv64("")))
        assertEquals("af63dc4c8601ec8c", StableHash.hex(StableHash.fnv64("a")))
        assertEquals("85944171f73967e8", StableHash.hex(StableHash.fnv64("foobar")))
        assertEquals("00ff10", StableHash.hex(byteArrayOf(0, -1, 16)))
    }

    @Test
    fun varintsRoundTripWithZigzag() {
        for (v in listOf(0L, 1L, -1L, 63L, -64L, 64L, 300L, Int.MAX_VALUE.toLong(), Int.MIN_VALUE.toLong(), Long.MAX_VALUE, Long.MIN_VALUE)) {
            assertEquals(v, Varint.decodeLong(Varint.encodeLong(v)), "$v")
        }
        assertContentEquals(byteArrayOf(0), Varint.encodeLong(0))
        assertContentEquals(byteArrayOf(1), Varint.encodeLong(-1))
        assertContentEquals(byteArrayOf(2), Varint.encodeLong(1))
        assertEquals(10, Varint.encodeLong(Long.MIN_VALUE).size)
    }

    @Test
    fun base64UrlHasNoPadding() {
        val cases = mapOf("" to "", "f" to "Zg", "fo" to "Zm8", "foo" to "Zm9v", "foob" to "Zm9vYg", "fooba" to "Zm9vYmE", "foobar" to "Zm9vYmFy")
        for ((plain, encoded) in cases) {
            assertEquals(encoded, Base64Url.encode(plain.encodeToByteArray()))
            assertEquals(plain, Base64Url.decode(encoded).decodeToString())
        }
        val bytes = ByteArray(256) { it.toByte() }
        val text = Base64Url.encode(bytes)
        assertFalse(text.contains('+') || text.contains('/') || text.contains('='))
        assertContentEquals(bytes, Base64Url.decode(text))
        assertFailsWith<IllegalArgumentException> { Base64Url.decode("Zm9v=") }
        assertFailsWith<IllegalArgumentException> { Base64Url.decode("Z") }
    }

    @Test
    fun saturatingMath() {
        assertEquals(Long.MAX_VALUE, LongMath.satAdd(Long.MAX_VALUE, 1))
        assertEquals(Long.MIN_VALUE, LongMath.satAdd(Long.MIN_VALUE, -1))
        assertEquals(Long.MAX_VALUE, LongMath.satSub(Long.MAX_VALUE, -1))
        assertEquals(Long.MIN_VALUE, LongMath.satSub(Long.MIN_VALUE, 1))
        assertEquals(Long.MAX_VALUE, LongMath.satAbs(Long.MIN_VALUE))
        assertEquals(5, LongMath.satSub(2, -3))
        assertEquals(Bits.pack(-1, 7).let { Bits.hi(it) to Bits.lo(it) }, -1 to 7)
    }

    @Test
    fun probeCodecRoundTripsEveryShape() {
        val probe = Probe(
            listOf(
                ProbeValue.IntV(-5),
                ProbeValue.LongV(Long.MIN_VALUE),
                ProbeValue.BoolV(true),
                ProbeValue.StrV("héllo"),
                ProbeValue.IntArrV(listOf(1, -2, Int.MAX_VALUE)),
                ProbeValue.LongArrV(listOf(3L, -4L)),
                ProbeValue.BoolArrV(listOf(false, true)),
                ProbeValue.IntervalsV(listOf(IntervalV(1, 3), IntervalV(-2, 0))),
                ProbeValue.TreeV(listOf(-1, 0, 0, 1)),
                ProbeValue.GraphV(3, listOf(EdgeV(0, 1), EdgeV(1, 2, 9)), directed = true),
            ),
        )
        val bytes = ProbeCodec.encode(probe)
        assertEquals(probe, ProbeCodec.decodeProbe(bytes))
        assertContentEquals(bytes, ProbeCodec.encode(ProbeCodec.decodeProbe(bytes)))
        assertEquals(
            "-5, ${Long.MIN_VALUE}L, true, \"héllo\", [1, -2, ${Int.MAX_VALUE}], [3L, -4L], [false, true], " +
                "[Interval(1, 3), Interval(-2, 0)], tree[-1, 0, 0, 1], Graph(n=3, directed, [0->1:1, 1->2:9])",
            ProbeCodec.render(bytes),
        )
        for (v in probe.values) assertEquals(v, ProbeCodec.decodeValue(ProbeCodec.encode(v)))
        assertFailsWith<IllegalArgumentException> { ProbeCodec.decodeProbe(bytes.copyOf(bytes.size - 1)) }
    }

    @Test
    fun intMapGrowsAndKeepsKeysSorted() {
        val m = IntMapImpl()
        for (k in 100 downTo -100) m.put(k * 31, k)
        assertEquals(201, m.size)
        assertTrue(m.capacity >= 2 * m.size)
        assertEquals(-7, m.get(-7 * 31, 0))
        assertEquals(42, m.get(5, 42))
        val keys = m.sortedKeys()
        assertContentEquals(keys.sortedArray(), keys)
        assertFalse(m.put(31, 0))
        assertEquals(0, m.get(31, 9))
    }
}
