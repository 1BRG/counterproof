package dev.counterproof.app.engine.probe.brush

import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.util.LongMath

/** The bounds of an `IntArray` / `LongArray` parameter, seen as `Long`s. */
internal class ArraySpec(val minLength: Int, val maxLength: Int, val lo: Long, val hi: Long, val isInt: Boolean) {
    fun length(size: Int): Int = size.coerceIn(minLength, maxLength)

    fun wrap(values: List<Long>): ProbeValue = if (isInt) ProbeValue.IntArrV(values.map { it.toInt() }) else ProbeValue.LongArrV(values)

    companion object {
        fun of(type: ParamType): ArraySpec? = when (type) {
            is ParamType.IntArrP -> ArraySpec(type.minLength, type.maxLength, type.min.toLong(), type.max.toLong(), isInt = true)
            is ParamType.LongArrP -> ArraySpec(type.minLength, type.maxLength, type.min, type.max, isInt = false)
            else -> null
        }

        fun valuesOf(value: ProbeValue): List<Long>? = when (value) {
            is ProbeValue.IntArrV -> value.values.map { it.toLong() }
            is ProbeValue.LongArrV -> value.values
            else -> null
        }
    }
}

/** What an array brush sees: target length [n], schema bounds, a legible [window], and the current values. */
class ArrayContext internal constructor(
    val n: Int,
    val minLength: Int,
    val maxLength: Int,
    val lo: Long,
    val hi: Long,
    val rng: Rng,
    val current: List<Long>?,
) {
    internal val window = Window(lo, hi, maxOf(9L, 2L * n))

    fun draw(): Long = window.draw(rng)
}

class ArrayBrush(
    override val id: String,
    override val label: String,
    private val generate: ArrayContext.() -> List<Long>,
) : Brush {
    override fun appliesTo(type: ParamType): Boolean = ArraySpec.of(type) != null

    override fun apply(current: ProbeValue, type: ParamType, size: Int, rng: Rng): ProbeValue {
        val spec = ArraySpec.of(type) ?: return current
        val ctx = ArrayContext(spec.length(size), spec.minLength, spec.maxLength, spec.lo, spec.hi, rng, ArraySpec.valuesOf(current))
        return spec.wrap(ctx.generate().map { it.coerceIn(spec.lo, spec.hi) })
    }
}

object ArrayBrushes {
    val all: List<Brush> = listOf(
        // Transforms when there is something to sort; otherwise generators.
        ArrayBrush("sorted-up", "Sorted ↑") { (current?.takeIf { it.size >= 2 } ?: List(n) { draw() }).sorted() },
        ArrayBrush("sorted-down", "Sorted ↓") { (current?.takeIf { it.size >= 2 } ?: List(n) { draw() }).sortedDescending() },
        ArrayBrush("all-equal", "All equal") {
            val x = draw()
            List(n) { x }
        },
        ArrayBrush("two-values", "Two values") {
            val a = draw()
            var b = draw()
            var tries = 0
            while (b == a && window.high > window.low && tries++ < 16) b = draw()
            val out = MutableList(n) { if (rng.nextBoolean()) a else b }
            if (n >= 2) {
                out[0] = a
                out[1] = b
                rng.shuffle(out)
            }
            out
        },
        ArrayBrush("extremes", "Extremes") { List(n) { if (it % 2 == 0) lo else hi } },
        ArrayBrush("organ-pipe", "Organ pipe") {
            val step = rng.nextLong(1L, 3L)
            List(n) { i -> LongMath.satAdd(window.low, minOf(i, n - 1 - i).toLong() * step).coerceAtMost(window.high) }
        },
        ArrayBrush("sawtooth", "Sawtooth") {
            val ramp = rng.nextInt(3, 5)
            List(n) { i -> LongMath.satAdd(window.low, (i % ramp).toLong()).coerceAtMost(window.high) }
        },
        ArrayBrush("dup-pairs", "Duplicate pairs") {
            val xs = List((n + 1) / 2) { draw() }
            List(n) { xs[it / 2] }
        },
        ArrayBrush("distinct", "Distinct") {
            val start = maxOf(lo, minOf(window.low, LongMath.satSub(hi, (n - 1).toLong())))
            val out = MutableList(n) { i -> LongMath.satAdd(start, i.toLong()).coerceAtMost(hi) }
            rng.shuffle(out)
            out
        },
        ArrayBrush("single", "Single") { List(1.coerceIn(minLength, maxLength)) { draw() } },
        ArrayBrush("empty", "Empty") { List(minLength.coerceAtLeast(0)) { window.centre } },
    )

    internal fun random(ctx: ArrayContext): List<Long> {
        val wide = Window(ctx.lo, ctx.hi, maxOf(100L, 4L * ctx.n))
        return List(ctx.n) { wide.draw(ctx.rng) }
    }
}
