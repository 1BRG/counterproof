package dev.counterproof.app.engine.probe

sealed interface ValidationResult {
    data object Valid : ValidationResult

    /** [paramIndex] is `-1` when the parameter count itself is wrong. */
    data class Invalid(val paramIndex: Int, val paramName: String, val reason: String) : ValidationResult
}

/** Stage 1 of probe validation: types, bounds and the structural invariants of Section 4.2. */
object SchemaValidator {
    fun validate(probe: Probe, schema: InputSchema): ValidationResult {
        if (probe.values.size != schema.params.size) {
            return ValidationResult.Invalid(-1, "", "expected ${schema.params.size} values but got ${probe.values.size}")
        }
        for ((i, spec) in schema.params.withIndex()) {
            val r = validateValue(probe.values[i], spec.type, i, spec.name)
            if (r is ValidationResult.Invalid) return r
        }
        return ValidationResult.Valid
    }

    fun validateValue(value: ProbeValue, type: ParamType, paramIndex: Int = 0, paramName: String = ""): ValidationResult {
        val reason = check(value, type) ?: return ValidationResult.Valid
        return ValidationResult.Invalid(paramIndex, paramName, reason)
    }

    fun isValid(probe: Probe, schema: InputSchema): Boolean = validate(probe, schema) == ValidationResult.Valid

    /** Returns the first violation, or `null` when [value] conforms to [type]. */
    private fun check(value: ProbeValue, type: ParamType): String? = when (type) {
        is ParamType.IntP -> when {
            value !is ProbeValue.IntV -> typeMismatch(value, "Int")
            value.value !in type.min..type.max -> "value ${value.value} is outside ${type.min}..${type.max}"
            else -> null
        }

        is ParamType.LongP -> when {
            value !is ProbeValue.LongV -> typeMismatch(value, "Long")
            value.value !in type.min..type.max -> "value ${value.value} is outside ${type.min}..${type.max}"
            else -> null
        }

        ParamType.BoolP -> if (value !is ProbeValue.BoolV) typeMismatch(value, "Boolean") else null

        is ParamType.StrP -> when {
            value !is ProbeValue.StrV -> typeMismatch(value, "String")

            value.value.length !in type.minLength..type.maxLength ->
                "length ${value.value.length} is outside ${type.minLength}..${type.maxLength}"

            else ->
                value.value.withIndex().firstOrNull { type.alphabet.indexOf(it.value) < 0 }
                    ?.let { "character '${it.value}' at ${it.index} is not in the alphabet" }
        }

        is ParamType.IntArrP -> when {
            value !is ProbeValue.IntArrV -> typeMismatch(value, "IntArray")

            value.values.size !in type.minLength..type.maxLength ->
                "length ${value.values.size} is outside ${type.minLength}..${type.maxLength}"

            else -> value.values.withIndex().firstOrNull { it.value !in type.min..type.max }
                ?.let { "element ${it.value} at ${it.index} is outside ${type.min}..${type.max}" }
        }

        is ParamType.LongArrP -> when {
            value !is ProbeValue.LongArrV -> typeMismatch(value, "LongArray")

            value.values.size !in type.minLength..type.maxLength ->
                "length ${value.values.size} is outside ${type.minLength}..${type.maxLength}"

            else -> value.values.withIndex().firstOrNull { it.value !in type.min..type.max }
                ?.let { "element ${it.value} at ${it.index} is outside ${type.min}..${type.max}" }
        }

        is ParamType.IntervalsP -> when {
            value !is ProbeValue.IntervalsV -> typeMismatch(value, "List<Interval>")

            value.items.size !in type.minCount..type.maxCount ->
                "count ${value.items.size} is outside ${type.minCount}..${type.maxCount}"

            else -> checkIntervals(value.items, type)
        }

        is ParamType.TreeP -> when {
            value !is ProbeValue.TreeV -> typeMismatch(value, "Tree")

            value.parent.size !in type.minNodes..type.maxNodes ->
                "node count ${value.parent.size} is outside ${type.minNodes}..${type.maxNodes}"

            else -> checkTree(value.parent)
        }

        is ParamType.GraphP -> when {
            value !is ProbeValue.GraphV -> typeMismatch(value, "Graph")
            else -> checkGraph(value, type)
        }
    }

    private fun checkIntervals(items: List<IntervalV>, type: ParamType.IntervalsP): String? {
        for ((i, it) in items.withIndex()) {
            if (it.start !in type.min..type.max) return "interval $i start ${it.start} is outside ${type.min}..${type.max}"
            if (it.end !in type.min..type.max) return "interval $i end ${it.end} is outside ${type.min}..${type.max}"
            if (it.start > it.end) return "interval $i is reversed: start ${it.start} > end ${it.end}"
        }
        return null
    }

    private fun checkTree(parent: List<Int>): String? {
        if (parent.isEmpty()) return null
        if (parent[0] != -1) return "root parent must be -1 but is ${parent[0]}"
        for (i in 1 until parent.size) {
            if (parent[i] !in 0 until i) return "parent[$i] = ${parent[i]} must be in 0 until $i"
        }
        return null
    }

    private fun checkGraph(g: ProbeValue.GraphV, type: ParamType.GraphP): String? {
        if (g.n !in type.minNodes..type.maxNodes) return "node count ${g.n} is outside ${type.minNodes}..${type.maxNodes}"
        if (g.directed != type.directed) return if (type.directed) "graph must be directed" else "graph must be undirected"
        if (g.edges.size > type.maxEdges) return "edge count ${g.edges.size} exceeds ${type.maxEdges}"
        val seen = if (type.simple) HashSet<Long>() else null
        for ((i, e) in g.edges.withIndex()) {
            if (e.u !in 0 until g.n || e.v !in 0 until g.n) return "edge $i (${e.u}, ${e.v}) has an endpoint outside 0 until ${g.n}"
            if (e.w !in type.weightMin..type.weightMax) return "edge $i weight ${e.w} is outside ${type.weightMin}..${type.weightMax}"
            if (seen != null) {
                if (e.u == e.v) return "edge $i is a self-loop on ${e.u}"
                if (!seen.add(edgeKey(e.u, e.v, type.directed))) return "edge $i (${e.u}, ${e.v}) is a duplicate"
            }
        }
        return null
    }

    private fun typeMismatch(value: ProbeValue, expected: String): String = "expected $expected but got ${value::class.simpleName}"
}

/** Identity of an edge for duplicate detection: ordered when directed, `(min, max)` otherwise. */
internal fun edgeKey(u: Int, v: Int, directed: Boolean): Long {
    val a = if (directed) u else minOf(u, v)
    val b = if (directed) v else maxOf(u, v)
    return (a.toLong() shl 32) or (b.toLong() and 0xFFFFFFFFL)
}
