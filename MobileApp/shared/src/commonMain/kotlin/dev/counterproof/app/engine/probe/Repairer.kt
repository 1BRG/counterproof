package dev.counterproof.app.engine.probe

/**
 * Stage 2 of probe validation: turns any probe (mutated, imported, agent-written) into one that [SchemaValidator]
 * accepts, changing as little as possible. `validate(repair(p, s), s)` is always [ValidationResult.Valid] for a
 * well-formed schema (non-empty bound ranges, and a non-empty alphabet when strings may be non-empty).
 */
object Repairer {
    fun repair(probe: Probe, schema: InputSchema): Probe = Probe(
        schema.params.mapIndexed { i, spec ->
            probe.values.getOrNull(i)?.let { repairValue(it, spec.type) } ?: spec.type.defaultValue()
        },
    )

    fun repairValue(value: ProbeValue, type: ParamType): ProbeValue = when (type) {
        is ParamType.IntP -> when (value) {
            is ProbeValue.IntV -> if (value.value in type.min..type.max) value else ProbeValue.IntV(value.value.coerceIn(type.min, type.max))
            is ProbeValue.LongV -> ProbeValue.IntV(value.value.coerceIn(type.min.toLong(), type.max.toLong()).toInt())
            else -> type.defaultValue()
        }

        is ParamType.LongP -> when (value) {
            is ProbeValue.LongV -> if (value.value in type.min..type.max) value else ProbeValue.LongV(value.value.coerceIn(type.min, type.max))
            is ProbeValue.IntV -> ProbeValue.LongV(value.value.toLong().coerceIn(type.min, type.max))
            else -> type.defaultValue()
        }

        ParamType.BoolP -> value as? ProbeValue.BoolV ?: type.defaultValue()

        is ParamType.StrP -> if (value is ProbeValue.StrV) repairString(value, type) else type.defaultValue()

        is ParamType.IntArrP -> when (value) {
            is ProbeValue.IntArrV -> repairInts(value.values, type)
            is ProbeValue.LongArrV -> repairInts(value.values.map { it.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt() }, type)
            else -> type.defaultValue()
        }

        is ParamType.LongArrP -> when (value) {
            is ProbeValue.LongArrV -> repairLongs(value.values, type)
            is ProbeValue.IntArrV -> repairLongs(value.values.map { it.toLong() }, type)
            else -> type.defaultValue()
        }

        is ParamType.IntervalsP -> if (value is ProbeValue.IntervalsV) repairIntervals(value, type) else type.defaultValue()

        is ParamType.TreeP -> if (value is ProbeValue.TreeV) repairTree(value, type) else type.defaultValue()

        is ParamType.GraphP -> if (value is ProbeValue.GraphV) repairGraph(value, type) else type.defaultValue()
    }

    private fun repairString(value: ProbeValue.StrV, type: ParamType.StrP): ProbeValue.StrV {
        val s = value.value
        val fill = type.fillChar()
        val sb = StringBuilder(type.maxLength.coerceAtMost(maxOf(s.length, type.minLength)).coerceAtLeast(0))
        for (c in s) {
            if (sb.length >= type.maxLength) break
            sb.append(if (type.alphabet.indexOf(c) >= 0) c else fill)
        }
        while (sb.length < type.minLength) sb.append(fill)
        val out = sb.toString()
        return if (out == s) value else ProbeValue.StrV(out)
    }

    private fun repairInts(values: List<Int>, type: ParamType.IntArrP): ProbeValue.IntArrV {
        val out = ArrayList<Int>(values.size.coerceIn(type.minLength.coerceAtLeast(0), type.maxLength.coerceAtLeast(0)))
        for (x in values) {
            if (out.size >= type.maxLength) break
            out += x.coerceIn(type.min, type.max)
        }
        val pad = 0.coerceIn(type.min, type.max)
        while (out.size < type.minLength) out += pad
        return ProbeValue.IntArrV(out)
    }

    private fun repairLongs(values: List<Long>, type: ParamType.LongArrP): ProbeValue.LongArrV {
        val out = ArrayList<Long>(values.size.coerceIn(type.minLength.coerceAtLeast(0), type.maxLength.coerceAtLeast(0)))
        for (x in values) {
            if (out.size >= type.maxLength) break
            out += x.coerceIn(type.min, type.max)
        }
        val pad = 0L.coerceIn(type.min, type.max)
        while (out.size < type.minLength) out += pad
        return ProbeValue.LongArrV(out)
    }

    private fun repairIntervals(value: ProbeValue.IntervalsV, type: ParamType.IntervalsP): ProbeValue.IntervalsV {
        val out = ArrayList<IntervalV>()
        for (it in value.items) {
            if (out.size >= type.maxCount) break
            val a = it.start.coerceIn(type.min, type.max)
            val b = it.end.coerceIn(type.min, type.max)
            out += if (a <= b) IntervalV(a, b) else IntervalV(b, a)
        }
        val c = 0.coerceIn(type.min, type.max)
        while (out.size < type.minCount) out += IntervalV(c, c)
        return ProbeValue.IntervalsV(out)
    }

    private fun repairTree(value: ProbeValue.TreeV, type: ParamType.TreeP): ProbeValue.TreeV {
        val n = value.parent.size.coerceIn(type.minNodes.coerceAtLeast(0), type.maxNodes.coerceAtLeast(0))
        val out = ArrayList<Int>(n)
        for (i in 0 until n) {
            out += when {
                i == 0 -> -1
                i < value.parent.size -> value.parent[i].coerceIn(0, i - 1)
                else -> i - 1
            }
        }
        return ProbeValue.TreeV(out)
    }

    private fun repairGraph(value: ProbeValue.GraphV, type: ParamType.GraphP): ProbeValue.GraphV {
        val n = value.n.coerceIn(type.minNodes.coerceAtLeast(0), type.maxNodes.coerceAtLeast(0))
        val seen = if (type.simple) HashSet<Long>() else null
        val out = ArrayList<EdgeV>()
        for (e in value.edges) {
            if (out.size >= type.maxEdges) break
            if (e.u !in 0 until n || e.v !in 0 until n) continue
            if (seen != null && (e.u == e.v || !seen.add(edgeKey(e.u, e.v, type.directed)))) continue
            out += if (e.w in type.weightMin..type.weightMax) e else e.copy(w = e.w.coerceIn(type.weightMin, type.weightMax))
        }
        return ProbeValue.GraphV(n, out, type.directed)
    }
}
