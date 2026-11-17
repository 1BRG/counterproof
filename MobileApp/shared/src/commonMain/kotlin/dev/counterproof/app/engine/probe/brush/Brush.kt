package dev.counterproof.app.engine.probe.brush

import dev.counterproof.app.engine.probe.HashHint
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Repairer
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.defaultValue
import dev.counterproof.app.engine.util.LongMath

/** A one-tap generator or transform for one probe parameter. Pure: all randomness comes from [Rng]. */
interface Brush {
    val id: String
    val label: String

    fun appliesTo(type: ParamType): Boolean

    /** Returns a new value for the same parameter. Transforms ignore [size]. */
    fun apply(current: ProbeValue, type: ParamType, size: Int, rng: Rng): ProbeValue

    /**
     * Applies the brush to parameter [paramIndex] of [probe]. The default replaces that value with the repaired
     * result of [apply]; anti-hash brushes override it to fill two string parameters at once.
     */
    fun applyToProbe(
        probe: Probe,
        paramIndex: Int,
        schema: InputSchema,
        size: Int,
        rng: Rng,
        hashHint: HashHint? = null,
    ): Probe {
        val type = schema.params[paramIndex].type
        val current = probe.values.getOrNull(paramIndex) ?: type.defaultValue()
        val next = Repairer.repairValue(apply(current, type, size, rng), type)
        return probe.withValue(paramIndex, next, schema)
    }
}

/** [this] with value [index] replaced; missing earlier values are filled with schema defaults. */
internal fun Probe.withValue(index: Int, value: ProbeValue, schema: InputSchema): Probe {
    val out = values.toMutableList()
    while (out.size <= index) out += schema.params[out.size].type.defaultValue()
    out[index] = value
    return Probe(out)
}

/** A readable sub-range of `lo..hi` around `0.coerceIn(lo, hi)`, so brush output stays legible on screen. */
internal class Window(lo: Long, hi: Long, span: Long) {
    val centre: Long = 0L.coerceIn(lo, hi)
    val low: Long = maxOf(lo, LongMath.satSub(centre, span))
    val high: Long = minOf(hi, LongMath.satAdd(centre, span))

    fun draw(rng: Rng): Long = rng.nextLong(low, high)
}
