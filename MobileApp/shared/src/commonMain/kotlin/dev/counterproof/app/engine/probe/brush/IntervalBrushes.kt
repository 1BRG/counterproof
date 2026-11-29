package dev.counterproof.app.engine.probe.brush

import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng

/** What an interval brush sees: target count [n], schema bounds, and a legible [window]. */
class IntervalContext internal constructor(val n: Int, val lo: Long, val hi: Long, val rng: Rng) {
    internal val window = Window(lo, hi, maxOf(20L, 4L * n))

    /** A start point near zero that leaves room for [needed] units above it, when the bounds allow. */
    fun start(needed: Long): Long = maxOf(lo, minOf(window.centre, hi - needed))

    /** An interval with both ends clamped into the schema bounds (clamping preserves `start <= end`). */
    fun interval(start: Long, end: Long): IntervalV = IntervalV(start.coerceIn(lo, hi).toInt(), end.coerceIn(lo, hi).toInt())

    /** [interval] that keeps a width of at least 1 (`end >= start + 1`) whenever the bounds leave room for it. */
    fun wide(start: Long, end: Long): IntervalV {
        if (hi <= lo) return interval(start, end)
        val s = start.coerceIn(lo, hi - 1)
        return IntervalV(s.toInt(), maxOf(end, s + 1).coerceIn(s + 1, hi).toInt())
    }

    fun draw(): Long = window.draw(rng)
}

class IntervalBrush(
    override val id: String,
    override val label: String,
    private val generate: IntervalContext.() -> List<IntervalV>,
) : Brush {
    override fun appliesTo(type: ParamType): Boolean = type is ParamType.IntervalsP

    override fun apply(current: ProbeValue, type: ParamType, size: Int, rng: Rng): ProbeValue {
        if (type !is ParamType.IntervalsP) return current
        val ctx = IntervalContext(size.coerceIn(type.minCount, type.maxCount), type.min.toLong(), type.max.toLong(), rng)
        return ProbeValue.IntervalsV(ctx.generate())
    }
}

object IntervalBrushes {
    val all: List<Brush> = listOf(
        // [a, b], [b, c], [c, d], ...
        IntervalBrush("touching", "Touching") {
            var p = start(3L * n)
            List(n) {
                val q = p + rng.nextLong(1L, 3L)
                interval(p, q).also { p = q }
            }
        },
        // items[0] contains items[1] contains ...
        IntervalBrush("nested", "Nested") {
            val s = start(2L * n + 3)
            val e = s + 2L * maxOf(n - 1, 0) + 1 + rng.nextLong(0L, 2L)
            List(n) { i -> interval(s + i, e - i) }
        },
        IntervalBrush("identical", "Identical") {
            val a = draw()
            val b = a + rng.nextLong(1L, 5L)
            List(n) { interval(a, b) }
        },
        // end_i < start_{i+1}
        IntervalBrush("disjoint", "Disjoint") { disjoint(this) },
        // start_{i+1} < end_i < end_{i+1}
        IntervalBrush("chain-overlap", "Chain overlap") {
            val s = start(2L * n + 3)
            List(n) { i -> interval(s + 2L * i, s + 2L * i + 3) }
        },
        IntervalBrush("point", "Points") {
            List(n) {
                val a = draw()
                interval(a, a)
            }
        },
        IntervalBrush("reverse-order", "Reverse order") { disjoint(this).asReversed().toList() },
    )

    /** Disjoint intervals of width at least 1 (`end >= start + 1`), so none collapses to a point. */
    private fun disjoint(ctx: IntervalContext): List<IntervalV> {
        var p = ctx.start(7L * ctx.n)
        return List(ctx.n) {
            val len = maxOf(1L, ctx.rng.nextLong(0L, 3L))
            ctx.wide(p, p + len).also { p += len + ctx.rng.nextLong(1L, 3L) }
        }
    }

    internal fun random(ctx: IntervalContext): List<IntervalV> = List(ctx.n) {
        val a = ctx.draw()
        val b = ctx.draw()
        ctx.interval(minOf(a, b), maxOf(a, b))
    }
}
