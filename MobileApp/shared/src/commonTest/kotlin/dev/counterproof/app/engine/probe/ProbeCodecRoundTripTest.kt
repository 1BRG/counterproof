package dev.counterproof.app.engine.probe

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ProbeCodecRoundTripTest {
    private val allVariants: List<ProbeValue> = listOf(
        ProbeValue.IntV(0),
        ProbeValue.IntV(-7),
        ProbeValue.IntV(Int.MIN_VALUE),
        ProbeValue.IntV(Int.MAX_VALUE),
        ProbeValue.LongV(Long.MIN_VALUE),
        ProbeValue.LongV(1L shl 40),
        ProbeValue.BoolV(true),
        ProbeValue.BoolV(false),
        ProbeValue.StrV(""),
        ProbeValue.StrV("abcé中"),
        ProbeValue.IntArrV(emptyList()),
        ProbeValue.IntArrV(listOf(3, 9, 9, -1, Int.MIN_VALUE)),
        ProbeValue.LongArrV(listOf(Long.MAX_VALUE, 0L, -5L)),
        ProbeValue.BoolArrV(listOf(true, false, true)),
        ProbeValue.IntervalsV(listOf(IntervalV(1, 3), IntervalV(-4, -4))),
        ProbeValue.TreeV(listOf(-1, 0, 0, 1)),
        ProbeValue.GraphV(4, listOf(EdgeV(0, 1, 5), EdgeV(2, 3), EdgeV(3, 0, -2)), directed = true),
        ProbeValue.GraphV(0, emptyList(), directed = false),
    )

    @Test
    fun binaryRoundTripOfEveryVariant() {
        for (v in allVariants) {
            assertEquals(v, ProbeCodec.decodeValue(ProbeCodec.encode(v)), "value $v")
        }
        val probe = Probe(allVariants)
        assertEquals(probe, ProbeCodec.decodeProbe(ProbeCodec.encode(probe)))
    }

    @Test
    fun jsonRoundTripOfEveryVariant() {
        for (v in allVariants) {
            assertEquals(v, ProbeJson.decodeValue(ProbeJson.encodeValue(v)), "value $v")
        }
        val probe = Probe(allVariants)
        assertEquals(probe, ProbeJson.decode(ProbeJson.encode(probe)))
    }

    @Test
    fun jsonUsesTheManifestFormat() {
        val probe = Probe(ProbeValue.IntArrV(listOf(3, 9, 9)))
        assertEquals("""{"values":[{"type":"ints","values":[3,9,9]}]}""", ProbeJson.encode(probe))
        assertEquals(probe, ProbeJson.decode("""{"values":[{"type":"ints","values":[3,9,9]}]}"""))
        assertEquals("""{"type":"graph","n":2,"edges":[{"u":0,"v":1,"w":1}],"directed":false}""", ProbeJson.encodeValue(ProbeValue.GraphV(2, listOf(EdgeV(0, 1)), false)))
    }

    @Test
    fun probeSizeComponents() {
        val size = ProbeSize.of(Probe(ProbeValue.IntArrV(listOf(0, 1, -4)), ProbeValue.StrV("a"), ProbeValue.GraphV(2, listOf(EdgeV(0, 1, 3)), false)))
        assertEquals(3 + 1 + (2 + 1), size.elements)
        // ints: 0 + 1 + 3; "a" = 97 -> 7; graph: n=2 -> 2, edge 0 + 1 + 2.
        assertEquals(4L + 7L + 2L + 3L, size.bitLength)
        assertEquals(64L, ProbeSize.bits(Long.MIN_VALUE))
        assertEquals(0L, ProbeSize.bits(0L))
        assertEquals(1L, ProbeSize.bits(-1L))
        assertEquals(2, ProbeSize.of(ProbeValue.TreeV(listOf(-1, 0))).elements)
        assertEquals(0L, ProbeSize.of(ProbeValue.TreeV(listOf(-1, 0))).bitLength)
    }

    @Test
    fun probeSizeOrderIsElementsThenBitsThenBytes() {
        fun size(vararg xs: Int) = ProbeSize.of(Probe(ProbeValue.IntArrV(xs.toList())))
        // Fewer elements wins even with larger magnitudes.
        assertTrue(size(1_000_000) < size(0, 0))
        // Same count: smaller total bit length wins.
        assertTrue(size(1, 1) < size(0, 4))
        // Same count and bits: canonical bytes decide, unsigned.
        val a = size(2, 1)
        val b = size(1, 2)
        assertNotEquals(0, a.compareTo(b))
        assertEquals(-a.compareTo(b).coerceIn(-1, 1), b.compareTo(a).coerceIn(-1, 1))
        // Unsigned byte comparison: a byte >= 0x80 sorts after 0x01.
        val lo = ProbeSize(1, 1, byteArrayOf(0x01))
        val hi = ProbeSize(1, 1, byteArrayOf(0x80.toByte()))
        assertTrue(lo < hi)
        // A proper prefix is smaller.
        assertTrue(ProbeSize(1, 1, byteArrayOf(1)) < ProbeSize(1, 1, byteArrayOf(1, 0)))
        assertEquals(size(4, 5), size(4, 5))
        assertEquals(size(4, 5).hashCode(), size(4, 5).hashCode())
        // Sorting is total and stable across equal sizes.
        val sorted = listOf(size(9, 9, 9), size(), size(3), size(0, 0)).sorted()
        assertEquals(listOf(0, 1, 2, 3), sorted.map { it.elements })
    }

    @Test
    fun rngIsDeterministic() {
        val a = Rng(42L)
        val b = Rng(42L)
        val xs = List(100) { a.nextLong() }
        assertEquals(xs, List(100) { b.nextLong() })
        assertNotEquals(xs, List(100) { Rng(43L).nextLong() })
        // Pinned first outputs: the sequence is part of the app's contract.
        val pinned = Rng(0L)
        assertContentEquals(longArrayOf(PIN0, PIN1), longArrayOf(pinned.nextLong(), pinned.nextLong()))
    }

    @Test
    fun rngBoundsAndHelpers() {
        val rng = Rng(7L)
        repeat(2_000) {
            assertTrue(rng.nextInt(10) in 0 until 10)
            assertTrue(rng.nextInt(-3, 3) in -3..3)
            assertTrue(rng.nextLong(Long.MIN_VALUE, Long.MIN_VALUE + 2) in Long.MIN_VALUE..Long.MIN_VALUE + 2)
            rng.nextLong(Long.MIN_VALUE, Long.MAX_VALUE)
        }
        assertEquals(5, rng.nextInt(5, 5))
        val seen = BooleanArray(6)
        repeat(600) { seen[rng.nextInt(6)] = true }
        assertTrue(seen.all { it })
        val list = (0 until 20).toMutableList()
        rng.shuffle(list)
        assertEquals((0 until 20).toList(), list.sorted())
        assertTrue(rng.pick(listOf("x", "y")) in setOf("x", "y"))
        // Forking does not advance the parent and is reproducible.
        val p1 = Rng(9L)
        val p2 = Rng(9L)
        assertEquals(p1.fork(1L).nextLong(), p2.fork(1L).nextLong())
        assertNotEquals(Rng(9L).fork(1L).nextLong(), Rng(9L).fork(2L).nextLong())
        assertEquals(p1.nextLong(), p2.nextLong())
        var trues = 0
        repeat(1_000) { if (rng.nextBoolean()) trues++ }
        assertTrue(trues in 400..600)
    }

    private companion object {
        // xoshiro256** seeded by SplitMix64(0): reference outputs.
        val PIN0 = 0x99EC5F36CB75F2B4uL.toLong()
        val PIN1 = 0xBF6E1F784956452AuL.toLong()
    }
}
