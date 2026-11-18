package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.fillChar

/** Block sizes for delta debugging's complement step: `n`, `n/2`, `n/4`, ..., `1` (distinct, descending). */
internal fun chunkSizes(n: Int): List<Int> {
    if (n <= 0) return emptyList()
    val out = ArrayList<Int>()
    var s = n
    while (s >= 1) {
        if (out.lastOrNull() != s) out += s
        s /= 2
    }
    if (out.last() != 1) out += 1
    return out
}

/** For each block size, every aligned block `[offset, offset + size)` of a length-[n] sequence. */
internal fun alignedBlocks(n: Int): Sequence<IntRange> = sequence {
    for (s in chunkSizes(n)) {
        var off = 0
        while (off < n) {
            yield(off until minOf(off + s, n))
            off += s
        }
    }
}

/**
 * Pass 1, `drop-chunks`: for each array, string or interval list of length n, remove a block of size n (the whole
 * sequence), then n/2, n/4, down to 1, at every aligned offset.
 */
object DropChunks : ShrinkPass {
    override val name = "drop-chunks"

    override fun candidates(probe: Probe, schema: InputSchema): Sequence<Probe> = sequence {
        for ((i, value) in probe.values.withIndex()) {
            val n = lengthOf(value) ?: continue
            for (block in alignedBlocks(n)) yield(probe.with(i, without(value, block)))
        }
    }.admissible(probe, schema)

    private fun lengthOf(v: ProbeValue): Int? = when (v) {
        is ProbeValue.IntArrV -> v.values.size
        is ProbeValue.LongArrV -> v.values.size
        is ProbeValue.BoolArrV -> v.values.size
        is ProbeValue.StrV -> v.value.length
        is ProbeValue.IntervalsV -> v.items.size
        else -> null
    }

    private fun <T> List<T>.cut(block: IntRange): List<T> = subList(0, block.first) + subList(block.last + 1, size)

    private fun without(v: ProbeValue, block: IntRange): ProbeValue = when (v) {
        is ProbeValue.IntArrV -> ProbeValue.IntArrV(v.values.cut(block))
        is ProbeValue.LongArrV -> ProbeValue.LongArrV(v.values.cut(block))
        is ProbeValue.BoolArrV -> ProbeValue.BoolArrV(v.values.cut(block))
        is ProbeValue.StrV -> ProbeValue.StrV(v.value.removeRange(block))
        is ProbeValue.IntervalsV -> ProbeValue.IntervalsV(v.items.cut(block))
        else -> v
    }
}

/** Pass 6, `char-to-first`: replace every character with the alphabet's first letter at once, then each one alone. */
object CharToFirst : ShrinkPass {
    override val name = "char-to-first"

    override fun candidates(probe: Probe, schema: InputSchema): Sequence<Probe> = sequence {
        for ((i, value) in probe.values.withIndex()) {
            if (value !is ProbeValue.StrV) continue
            val type = schema.params.getOrNull(i)?.type as? ParamType.StrP ?: continue
            val first = type.fillChar()
            val s = value.value
            if (s.any { it != first }) yield(probe.with(i, ProbeValue.StrV(first.toString().repeat(s.length))))
            for (j in s.indices) {
                if (s[j] == first) continue
                val chars = s.toCharArray()
                chars[j] = first
                yield(probe.with(i, ProbeValue.StrV(chars.concatToString())))
            }
        }
    }.admissible(probe, schema)
}
