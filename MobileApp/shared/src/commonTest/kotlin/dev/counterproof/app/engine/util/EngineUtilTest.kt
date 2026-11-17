package dev.counterproof.app.engine.util

import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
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

    @Test
    fun intMapLayoutDependsOnlyOnTheKeySet() {
        // Keys chosen to collide heavily in an 8..64-slot table (multiples of a large power of two), plus extremes.
        val keys = (0 until 40).map { it * 65536 } + listOf(Int.MIN_VALUE, Int.MAX_VALUE, -1, 0x5bd1e995)
        val rng = Rng(7)
        var reference: List<Int?>? = null
        repeat(25) { round ->
            val order = keys.toMutableList().also { rng.shuffle(it) }
            val m = IntMapImpl()
            for (k in order) m.put(k, k xor round)
            for (k in order) assertTrue(m.containsKey(k), "key $k")
            for (k in order) assertEquals(k xor round, m.get(k, 1), "value of $k")
            assertFalse(m.containsKey(12345))
            assertEquals(keys.size, m.size)
            val layout = m.slotKeys()
            if (reference == null) reference = layout else assertEquals(reference, layout, "round $round")
        }
        // Overwrites keep the layout; the value changes.
        val m = IntMapImpl()
        for (k in keys) m.put(k, 1)
        val before = m.slotKeys()
        for (k in keys.reversed()) assertFalse(m.put(k, 2))
        assertEquals(before, m.slotKeys())
        assertEquals(2, m.get(Int.MIN_VALUE, 0))
    }

    @Test
    fun wtf8IsUtf8ForWellFormedTextAndLosslessForLoneSurrogates() {
        for (s in listOf("", "a", "café", "€", "😀", "a😀b", "\u0000", "߿ࠀ￿")) {
            assertContentEquals(s.encodeToByteArray(), Wtf8.encode(s), s)
            assertEquals(s, Wtf8.decode(Wtf8.encode(s)))
        }
        // Lone surrogates survive the round trip and never collide with U+FFFD (which UTF-8 would substitute).
        for (s in listOf("\uD800", "\uDC00", "x\uD83D", "\uDE00y", "\uDE00\uD83D", "\uD83D😀")) {
            assertEquals(s, Wtf8.decode(Wtf8.encode(s)), "round trip of ${s.map { it.code }}")
        }
        assertFalse(Wtf8.encode("\uD800").contentEquals(Wtf8.encode("�")))
        // Only canonical bytes decode.
        val bad = listOf(
            byteArrayOf(0xC0.toByte(), 0x80.toByte()), // overlong NUL
            byteArrayOf(0xE0.toByte(), 0x80.toByte(), 0x80.toByte()), // overlong 3-byte
            byteArrayOf(0xF4.toByte(), 0x90.toByte(), 0x80.toByte(), 0x80.toByte()), // above U+10FFFF
            byteArrayOf(0xE2.toByte(), 0x82.toByte()), // truncated
            byteArrayOf(0x80.toByte()), // stray continuation
            byteArrayOf(0xED.toByte(), 0xA0.toByte(), 0xBD.toByte(), 0xED.toByte(), 0xB8.toByte(), 0x80.toByte()), // pair as two
        )
        for (b in bad) assertFailsWith<IllegalArgumentException>(StableHash.hex(b)) { Wtf8.decode(b) }
    }

    @Test
    fun probeCodecRejectsNonCanonicalBytes() {
        val loneSurrogate = Probe(listOf(ProbeValue.StrV("a\uD800")))
        assertEquals(loneSurrogate, ProbeCodec.decodeProbe(ProbeCodec.encode(loneSurrogate)))
        assertFalse(ProbeCodec.encode(loneSurrogate).contentEquals(ProbeCodec.encode(Probe(listOf(ProbeValue.StrV("a�"))))))
        val one = ProbeCodec.encode(ProbeValue.IntV(1))
        assertContentEquals(byteArrayOf(ProbeCodec.Tag.INT.toByte(), 2), one)
        // The same Int with an overlong varint (0x82 0x00) decodes to an equal value but is not canonical.
        assertFailsWith<IllegalArgumentException> { ProbeCodec.decodeValue(byteArrayOf(ProbeCodec.Tag.INT.toByte(), 0x82.toByte(), 0)) }
        val probe = ProbeCodec.encode(Probe(listOf(ProbeValue.IntV(1))))
        val overlong = probe.copyOf(probe.size - 1) + byteArrayOf(0x82.toByte(), 0)
        assertFailsWith<IllegalArgumentException> { ProbeCodec.decodeProbe(overlong) }
        // Invalid UTF-8 in a string payload is rejected instead of being replaced by U+FFFD.
        val badString = byteArrayOf(ProbeCodec.Tag.STR.toByte(), 1, 0xFF.toByte())
        assertFailsWith<IllegalArgumentException> { ProbeCodec.decodeValue(badString) }
    }
}
