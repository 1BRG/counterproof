package dev.counterproof.app.engine.probe.mutate

import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Repairer
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.defaultValue

/**
 * The fuzzer's and Saboteur's single mutation step: picks a parameter weighted by `max(1, elements)`, applies one
 * uniformly chosen operator for its type, and repairs the result, so the output always passes `SchemaValidator`.
 */
object Mutator {
    fun mutate(probe: Probe, schema: InputSchema, rng: Rng, queue: List<Probe> = emptyList()): Probe {
        val base = Repairer.repair(probe, schema)
        if (schema.params.isEmpty()) return base
        val weights = base.values.map { maxOf(1, ProbeSize.elementsOf(it)).toLong() }
        var r = rng.nextLong(0L, weights.sum() - 1)
        var index = 0
        while (r >= weights[index]) {
            r -= weights[index]
            index++
        }
        val donors = queue.mapNotNull { it.values.getOrNull(index) }
        val mutated = mutateValue(base.values[index], schema.params[index].type, rng, donors)
        return Repairer.repair(Probe(base.values.toMutableList().also { it[index] = mutated }), schema)
    }

    /** One operator on one (already repaired) value. The result may need [Repairer.repairValue]. */
    fun mutateValue(value: ProbeValue, type: ParamType, rng: Rng, donors: List<ProbeValue> = emptyList()): ProbeValue = when {
        type is ParamType.IntP && value is ProbeValue.IntV ->
            ProbeValue.IntV(ScalarMutators.mutate(value.value.toLong(), type.min.toLong(), type.max.toLong(), 32, rng).toInt())

        type is ParamType.LongP && value is ProbeValue.LongV ->
            ProbeValue.LongV(ScalarMutators.mutate(value.value, type.min, type.max, 64, rng))

        type is ParamType.BoolP && value is ProbeValue.BoolV -> ProbeValue.BoolV(!value.value)

        type is ParamType.StrP && value is ProbeValue.StrV -> ProbeValue.StrV(SequenceMutators.mutateString(value.value, type, rng))

        type is ParamType.IntArrP && value is ProbeValue.IntArrV -> ProbeValue.IntArrV(
            SequenceMutators.mutateArray(
                value.values.map { it.toLong() },
                type.min.toLong(),
                type.max.toLong(),
                32,
                rng,
                donors.filterIsInstance<ProbeValue.IntArrV>().map { d -> d.values.map { it.toLong() } },
            ).map { it.toInt() },
        )

        type is ParamType.LongArrP && value is ProbeValue.LongArrV -> ProbeValue.LongArrV(
            SequenceMutators.mutateArray(value.values, type.min, type.max, 64, rng, donors.filterIsInstance<ProbeValue.LongArrV>().map { it.values }),
        )

        type is ParamType.IntervalsP && value is ProbeValue.IntervalsV -> ProbeValue.IntervalsV(SequenceMutators.mutateIntervals(value.items, type, rng))

        type is ParamType.TreeP && value is ProbeValue.TreeV -> ProbeValue.TreeV(TreeMutators.mutate(value.parent, rng))

        type is ParamType.GraphP && value is ProbeValue.GraphV -> GraphMutators.mutate(value, type, rng)

        else -> type.defaultValue()
    }
}
