package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue

/** One number inside a probe: parameter, element index, field (interval start 0 / end 1), current value and bounds. */
internal class NumberSlot(val param: Int, val index: Int, val field: Int, val value: Long, val lo: Long, val hi: Long) {
    /** The probe with this number replaced by [v]. */
    fun set(probe: Probe, v: Long): Probe {
        val n = v.toInt()
        val replaced: ProbeValue = when (val old = probe.values[param]) {
            is ProbeValue.IntV -> ProbeValue.IntV(n)

            is ProbeValue.LongV -> ProbeValue.LongV(v)

            is ProbeValue.BoolV -> ProbeValue.BoolV(v != 0L)

            is ProbeValue.IntArrV -> ProbeValue.IntArrV(old.values.toMutableList().also { it[index] = n })

            is ProbeValue.LongArrV -> ProbeValue.LongArrV(old.values.toMutableList().also { it[index] = v })

            is ProbeValue.BoolArrV -> ProbeValue.BoolArrV(old.values.toMutableList().also { it[index] = v != 0L })

            is ProbeValue.IntervalsV -> ProbeValue.IntervalsV(
                old.items.toMutableList().also { items ->
                    val it0 = items[index]
                    items[index] = if (field == 0) IntervalV(n, it0.end) else IntervalV(it0.start, n)
                },
            )

            is ProbeValue.GraphV -> old.copy(edges = old.edges.toMutableList().also { it[index] = EdgeV(it[index].u, it[index].v, n) })

            else -> old
        }
        return probe.with(param, replaced)
    }
}

/**
 * Tries each slot's candidate values level by level: first every slot's most aggressive value, then every slot's
 * second, and so on. Breadth-first order lets a cheap simplification of a later number win over a long walk of an
 * earlier one (`[2147483647, 10]` reaches `[2147483647, 1]`, not `[2147483638, 10]`).
 */
internal fun breadthFirst(probe: Probe, slots: List<NumberSlot>, values: (NumberSlot) -> List<Long>): Sequence<Probe> = sequence {
    val lists = slots.map { s -> values(s).filter { it != s.value && it in s.lo..s.hi }.distinct() }
    val depth = lists.maxOfOrNull { it.size } ?: 0
    for (level in 0 until depth) {
        for ((k, slot) in slots.withIndex()) {
            val v = lists[k].getOrNull(level) ?: continue
            yield(slot.set(probe, v))
        }
    }
}

/** Pass 4, `scalar-to-target`: each scalar parameter tries the in-range value nearest zero, then binary-searches toward it. */
object ScalarToTarget : ShrinkPass {
    override val name = "scalar-to-target"

    override fun candidates(probe: Probe, schema: InputSchema): Sequence<Probe> {
        val slots = ArrayList<NumberSlot>()
        for ((i, value) in probe.values.withIndex()) {
            val type = schema.params.getOrNull(i)?.type
            when (value) {
                is ProbeValue.IntV -> {
                    val (lo, hi) = (type as? ParamType.IntP)?.let { it.min.toLong() to it.max.toLong() } ?: (Int.MIN_VALUE.toLong() to Int.MAX_VALUE.toLong())
                    slots += NumberSlot(i, 0, 0, value.value.toLong(), lo, hi)
                }

                is ProbeValue.LongV -> {
                    val (lo, hi) = (type as? ParamType.LongP)?.let { it.min to it.max } ?: (Long.MIN_VALUE to Long.MAX_VALUE)
                    slots += NumberSlot(i, 0, 0, value.value, lo, hi)
                }

                is ProbeValue.BoolV -> slots += NumberSlot(i, 0, 0, if (value.value) 1L else 0L, 0L, 1L)

                else -> Unit
            }
        }
        return breadthFirst(probe, slots) { s ->
            val t = nearZero(s.lo, s.hi)
            listOf(t) + halvingSteps(s.value, t)
        }.admissible(probe, schema)
    }
}

/**
 * Pass 5, `element-to-simple`: each array element, interval end and edge weight tries 0, 1 and -1 where legal (the
 * value nearest zero first), then halves toward zero.
 */
object ElementToSimple : ShrinkPass {
    override val name = "element-to-simple"

    override fun candidates(probe: Probe, schema: InputSchema): Sequence<Probe> {
        val slots = ArrayList<NumberSlot>()
        for ((i, value) in probe.values.withIndex()) {
            val type = schema.params.getOrNull(i)?.type
            when (value) {
                is ProbeValue.IntArrV -> {
                    val t = type as? ParamType.IntArrP
                    val lo = t?.min?.toLong() ?: Int.MIN_VALUE.toLong()
                    val hi = t?.max?.toLong() ?: Int.MAX_VALUE.toLong()
                    value.values.forEachIndexed { j, x -> slots += NumberSlot(i, j, 0, x.toLong(), lo, hi) }
                }

                is ProbeValue.LongArrV -> {
                    val t = type as? ParamType.LongArrP
                    val lo = t?.min ?: Long.MIN_VALUE
                    val hi = t?.max ?: Long.MAX_VALUE
                    value.values.forEachIndexed { j, x -> slots += NumberSlot(i, j, 0, x, lo, hi) }
                }

                is ProbeValue.BoolArrV -> value.values.forEachIndexed { j, b -> slots += NumberSlot(i, j, 0, if (b) 1L else 0L, 0L, 1L) }

                is ProbeValue.IntervalsV -> {
                    val t = type as? ParamType.IntervalsP
                    val lo = t?.min?.toLong() ?: Int.MIN_VALUE.toLong()
                    val hi = t?.max?.toLong() ?: Int.MAX_VALUE.toLong()
                    value.items.forEachIndexed { j, it ->
                        slots += NumberSlot(i, j, 0, it.start.toLong(), lo, hi)
                        slots += NumberSlot(i, j, 1, it.end.toLong(), lo, hi)
                    }
                }

                is ProbeValue.GraphV -> {
                    val t = type as? ParamType.GraphP
                    val lo = t?.weightMin?.toLong() ?: Int.MIN_VALUE.toLong()
                    val hi = t?.weightMax?.toLong() ?: Int.MAX_VALUE.toLong()
                    value.edges.forEachIndexed { j, e -> slots += NumberSlot(i, j, 0, e.w.toLong(), lo, hi) }
                }

                else -> Unit
            }
        }
        return breadthFirst(probe, slots) { s ->
            val t = nearZero(s.lo, s.hi)
            listOf(t, 0L, 1L, -1L) + halvingSteps(s.value, t)
        }.admissible(probe, schema)
    }
}
