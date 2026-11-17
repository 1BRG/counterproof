package dev.counterproof.app.engine.probe.brush

import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.util.LongMath

/** Boundary values of an `Int` / `Long` parameter, always clamped into the schema range. */
class ScalarBrush(
    override val id: String,
    override val label: String,
    private val pick: (lo: Long, hi: Long) -> Long,
) : Brush {
    override fun appliesTo(type: ParamType): Boolean = type is ParamType.IntP || type is ParamType.LongP

    override fun apply(current: ProbeValue, type: ParamType, size: Int, rng: Rng): ProbeValue = when (type) {
        is ParamType.IntP -> ProbeValue.IntV(pick(type.min.toLong(), type.max.toLong()).coerceIn(type.min.toLong(), type.max.toLong()).toInt())
        is ParamType.LongP -> ProbeValue.LongV(pick(type.min, type.max).coerceIn(type.min, type.max))
        else -> current
    }
}

object ScalarBrushes {
    val all: List<Brush> = listOf(
        ScalarBrush("min", "Min") { lo, _ -> lo },
        ScalarBrush("max", "Max") { _, hi -> hi },
        ScalarBrush("zero", "Zero") { _, _ -> 0L },
        ScalarBrush("one", "One") { _, _ -> 1L },
        ScalarBrush("minus-one", "Minus one") { _, _ -> -1L },
        ScalarBrush("max-minus-one", "Max − 1") { _, hi -> LongMath.satSub(hi, 1L) },
    )
}
