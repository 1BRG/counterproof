package dev.counterproof.app.engine.probe.brush

import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng

/** `random` is one brush across arrays, strings, intervals and graphs, so every brush id stays unique. */
object RandomBrush : Brush {
    override val id = "random"
    override val label = "Random"

    override fun appliesTo(type: ParamType): Boolean = type is ParamType.IntArrP || type is ParamType.LongArrP ||
        type is ParamType.StrP || type is ParamType.IntervalsP || type is ParamType.GraphP

    override fun apply(current: ProbeValue, type: ParamType, size: Int, rng: Rng): ProbeValue = when (type) {
        is ParamType.IntArrP, is ParamType.LongArrP -> {
            val spec = ArraySpec.of(type)!!
            val ctx = ArrayContext(spec.length(size), spec.minLength, spec.maxLength, spec.lo, spec.hi, rng, null)
            spec.wrap(ArrayBrushes.random(ctx))
        }

        is ParamType.StrP -> ProbeValue.StrV(StringBrushes.random(StringContext(size.coerceIn(type.minLength, type.maxLength), type, rng)))

        is ParamType.IntervalsP -> ProbeValue.IntervalsV(
            IntervalBrushes.random(IntervalContext(size.coerceIn(type.minCount, type.maxCount), type.min.toLong(), type.max.toLong(), rng)),
        )

        is ParamType.GraphP -> GraphBrushes.random(type, size, rng)

        else -> current
    }
}

/**
 * Every brush in a fixed order: scalars, arrays, strings, intervals, `random`, trees, then graphs. New brushes are only
 * ever appended, so the brush order of existing parameter types (and the fuzzer streams and goldens built on it) stays put.
 */
object BrushRegistry {
    val all: List<Brush> = ScalarBrushes.all + ArrayBrushes.all + StringBrushes.all + IntervalBrushes.all + RandomBrush + TreeBrushes.all +
        GraphBrushes.all

    fun byId(id: String): Brush? = all.firstOrNull { it.id == id }

    /** Brushes that apply to [type]: matching [featuredIds] first in their given order, then the rest in registry order. */
    fun forType(type: ParamType, featuredIds: List<String> = emptyList()): List<Brush> {
        val applicable = all.filter { it.appliesTo(type) }
        val featured = featuredIds.distinct().mapNotNull { id -> applicable.firstOrNull { it.id == id } }
        return featured + applicable.filter { it !in featured }
    }
}
