package dev.counterproof.app.ai.tools

import dev.counterproof.app.ai.workspace.AgentSource
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.engine.casefile.CaseCompiler
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.kite.parse.Parser
import dev.counterproof.app.engine.kite.sema.Purity
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.probe.ValidationResult
import dev.counterproof.app.engine.probe.defaultValue
import dev.counterproof.app.engine.run.LaneRun
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.run.Split
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/** A probe argument read by [ToolJson.parseProbe]: the probe, or an `ERROR:` message for the model. */
sealed interface ProbeArg {
    data class Ok(val probe: Probe) : ProbeArg

    data class Error(val message: String) : ProbeArg
}

/**
 * The text the Adversary's tools exchange with the model (blueprint Section 6.2): the ProbeJson parser, the case and
 * schema description `read_case` shows, and the printer of a committed probe's [RunOutcome].
 *
 * Everything shown is what a person on the Bench sees: per-lane outputs (sealed lanes included), the split, the
 * proximity and the gate, with a sealed lane's source and gate text hidden and every `//@target` directive stripped.
 * Names and line numbers go through the workspace's agent-facing view ([AgentWorkspace.agentName],
 * [AgentWorkspace.agentText], [AgentWorkspace.contractSource], [AgentWorkspace.laneSource]), so a de-identified run
 * never sees an original identifier.
 */
object ToolJson {
    /** Tool arguments as recorded (stable field order, defaults written). */
    val json: Json = Json { encodeDefaults = true }

    private const val MAX_REASON = 160

    /**
     * Reads [text] as ProbeJson (`{"values":[...]}`, the shape `read_case` shows) for the workspace case. Malformed
     * JSON, a wrong number of values and (when [checkSchema]) any schema violation become an `ERROR:` naming the
     * agent-facing parameter.
     */
    fun parseProbe(text: String, ws: AgentWorkspace, checkSchema: Boolean = true): ProbeArg {
        val schema = ws.case.schema
        val probe = try {
            ProbeJson.decode(text.trim())
        } catch (e: IllegalArgumentException) {
            // SerializationException is an IllegalArgumentException.
            return ProbeArg.Error("${AgentWorkspace.ERROR_PREFIX}the probe is not ProbeJson (${reason(e)}). Use exactly this shape: ${example(ws)}")
        }
        if (probe.values.size != schema.params.size) {
            val names = schema.params.joinToString(", ") { ws.agentName(it.name) }
            return ProbeArg.Error("${AgentWorkspace.ERROR_PREFIX}the probe has ${probe.values.size} values but the case takes ${schema.params.size} ($names, in that order)")
        }
        if (checkSchema) schemaViolation(probe, ws)?.let { return ProbeArg.Error(AgentWorkspace.ERROR_PREFIX + it) }
        return ProbeArg.Ok(probe)
    }

    /** `<param>: <reason>` for the first schema rule [probe] breaks, with the agent-facing name; null when valid. */
    fun schemaViolation(probe: Probe, ws: AgentWorkspace): String? {
        val result = SchemaValidator.validate(probe, ws.case.schema) as? ValidationResult.Invalid ?: return null
        val spec = ws.case.schema.params.getOrNull(result.paramIndex)
        val name = spec?.let { ws.agentName(it.name) } ?: "probe"
        val expected = spec?.let { " (expected ${describeType(it.type)})" }.orEmpty()
        return "$name: ${result.reason}$expected"
    }

    /** The probe every parameter's default makes, as ProbeJson: the canonical example of the input shape. */
    fun example(ws: AgentWorkspace): String = ProbeJson.encode(ws.engine.initialProbe(ws.case))

    /**
     * `fun solve(p1: IntArray): Int`: the lanes' shared entry signature in agent-facing names. A case with no lanes yet
     * (a Foundry draft) shows the signature its variants must have: the contract's parameters and the expected return
     * type, or `<return type>` while none is fixed.
     */
    fun signature(ws: AgentWorkspace): String {
        if (ws.case.spec.laneSources.isEmpty()) return expectedSignature(ws)
        val solve = ws.case.spec.laneSources.firstNotNullOfOrNull { source ->
            Parser.parse(source).program?.functions?.firstOrNull { it.name == CaseCompiler.SOLVE }
        }
        if (solve == null) {
            return ws.laneSource(0).lines.firstOrNull { it.trimStart().startsWith("fun ${CaseCompiler.SOLVE}(") }?.trim()?.removeSuffix("{")?.trim().orEmpty()
        }
        val params = solve.params.joinToString(", ") { "${ws.agentName(it.name)}: ${it.type}" }
        return "fun ${CaseCompiler.SOLVE}($params): ${solve.returnType}"
    }

    /** The `solve` signature variants must have: the contract's parameters, then the expected return type if fixed. */
    fun expectedSignature(ws: AgentWorkspace): String {
        val contract = Parser.parse(ws.case.spec.contractSource).program?.functions?.firstOrNull { it.name == Purity.CONTRACT }
        val params = contract?.params?.joinToString(", ") { "${ws.agentName(it.name)}: ${it.type}" }
            ?: ws.case.schema.params.joinToString(", ") { ws.agentName(it.name) }
        return "fun ${CaseCompiler.SOLVE}($params): ${ws.expectedReturnType?.toString() ?: RETURN_TYPE_PLACEHOLDER}"
    }

    /** Shown in place of a return type no variant has fixed yet. */
    const val RETURN_TYPE_PLACEHOLDER = "<return type>"

    /** The schema, one parameter per line, in agent-facing names. */
    fun schema(ws: AgentWorkspace): String = ws.case.schema.params.joinToString("\n") { "  ${ws.agentName(it.name)}: ${describeType(it.type)}" }

    /** A parameter type in words, with its bounds and its ProbeJson `type` tag. */
    fun describeType(type: ParamType): String = when (type) {
        is ParamType.IntP -> "\"int\", ${type.min}..${type.max}"

        is ParamType.LongP -> "\"long\", ${type.min}..${type.max}"

        ParamType.BoolP -> "\"bool\""

        is ParamType.StrP -> "\"str\", length ${type.minLength}..${type.maxLength}, alphabet \"${type.alphabet}\""

        is ParamType.IntArrP -> "\"ints\", length ${type.minLength}..${type.maxLength}, each ${type.min}..${type.max}"

        is ParamType.LongArrP -> "\"longs\", length ${type.minLength}..${type.maxLength}, each ${type.min}..${type.max}"

        is ParamType.IntervalsP -> "\"intervals\", ${type.minCount}..${type.maxCount} items {start, end}, ends ${type.min}..${type.max}"

        is ParamType.TreeP -> "\"tree\", parent array (root -1, parent[i] < i), ${type.minNodes}..${type.maxNodes} nodes"

        is ParamType.GraphP -> buildString {
            append("\"graph\", n ${type.minNodes}..${type.maxNodes}, at most ${type.maxEdges} edges {u, v, w}, ")
            append(if (type.directed) "directed" else "undirected")
            append(", weights ${type.weightMin}..${type.weightMax}")
            if (type.simple) append(", no loops or duplicate edges")
        }
    }

    /** The ProbeJson of one default value of [type] (its exact JSON shape). */
    fun exampleValue(type: ParamType): String = ProbeJson.encodeValue(type.defaultValue())

    /** A probe as compact ProbeJson. */
    fun encode(probe: Probe): String = ProbeJson.encode(probe)

    /** The `check_contract` answer: `valid`, or the first schema or contract rule [probe] breaks. */
    fun contractVerdict(probe: Probe, ws: AgentWorkspace): String {
        schemaViolation(probe, ws)?.let { return "invalid: schema: $it" }
        return when (val result = ws.engine.checkContract(ws.case, probe)) {
            is ContractResult.Ok -> "valid"
            is ContractResult.Violation -> "invalid: ${rule(result, ws)}"
        }
    }

    /** `contract line 3: hi must be at least lo`, in agent-facing names and lines. */
    fun rule(violation: ContractResult.Violation, ws: AgentWorkspace): String {
        val line = violation.line?.let { ws.contractSource.displayLine(it) }
        val where = if (line != null) "contract line $line" else "contract"
        return "$where: ${ws.agentText(violation.message)}"
    }

    /**
     * What a committed probe shows a person: validity, each lane's output or trap with steps and fuel, the split,
     * proximity and the gate. A sealed lane's gate text is hidden. [case] is the case [outcome] ran on: the workspace
     * case, or a Foundry draft that adds the staged candidate as one more lane. A case with no lanes says so.
     */
    fun describe(outcome: RunOutcome, ws: AgentWorkspace, case: CompiledCase = ws.case): String = buildString {
        val reading = outcome.reading
        val violation = outcome.contract as? ContractResult.Violation
        if (violation != null) {
            appendLine("valid: no, ${rule(violation, ws)}")
        } else {
            appendLine("valid: yes")
            if (case.lanes.isEmpty()) appendLine("lanes: none yet, no variants submitted")
            for (run in outcome.lanes) {
                val lane = case.lanes[run.lane]
                val sealed = if (lane.sealed) ", sealed" else ""
                appendLine("lane ${run.lane} (${lane.label}$sealed): ${result(run, ws)}, steps ${run.steps}, fuel ${run.fuel}")
            }
            appendLine("split: ${split(outcome.split, ws, case)}")
        }
        appendLine("proximity: ${fixed2(reading.proximity)}")
        append("gates met: ${reading.gateIndex.coerceAtMost(reading.gateCount)} of ${reading.gateCount}")
        val gate = gate(outcome, ws, case)
        if (gate != null) append("\nnext gate: $gate")
    }

    /** One lane's output, or `trap <Kind>: <message>`. */
    fun result(run: LaneRun, ws: AgentWorkspace): String {
        run.result?.let { return it.text }
        val trap = run.trap ?: return "no result"
        return "trap ${trap.kind}" + trap.message?.let { ": " + ws.agentText(it) }.orEmpty()
    }

    private fun split(split: Split?, ws: AgentWorkspace, case: CompiledCase): String = when (split) {
        null -> "no, the lanes agree"

        is Split.Output -> "yes, lanes " + split.partition.blocks.joinToString(" vs ") { block -> block.joinToString(",") } + " disagree"

        is Split.State -> {
            val line = laneSource(ws, case, split.laneA).displayLine(split.line)
            "yes, lanes ${split.laneA} and ${split.laneB} reach different states" + line?.let { " at line $it" }.orEmpty()
        }

        is Split.Cost -> "yes, lane ${split.lane} used ${split.fuel} fuel, over its budget of ${split.budget}"

        is Split.Guarded -> "yes, lane ${split.violation.lane} broke a guard: ${ws.agentText(split.violation.detail)}"
    }

    private fun gate(outcome: RunOutcome, ws: AgentWorkspace, case: CompiledCase): String? {
        val reading = outcome.reading
        val laneIndex = reading.gateLane
        if (!reading.valid) {
            // The contract's failing rule, already printed above; name its line once more as the gate.
            val line = reading.gateLine?.let { ws.contractSource.displayLine(it) }
            return reading.gateText?.let { ws.agentText(it) + if (line != null) " (contract line $line)" else " (contract)" }
        }
        if (laneIndex == null) return reading.gateText?.let { ws.agentText(it) }
        val lane = case.lanes.getOrNull(laneIndex) ?: return null
        val text = reading.gateText ?: return if (lane.sealed) "hidden (lane $laneIndex is sealed)" else null
        val line = reading.gateLine?.let { laneSource(ws, case, laneIndex).displayLine(it) }
        return ws.agentText(text) + " (lane $laneIndex" + line?.let { ", line $it" }.orEmpty() + ")"
    }

    /** Lane [index] of [case] as the agent sees it (the workspace's cached view when [case] is the workspace case). */
    private fun laneSource(ws: AgentWorkspace, case: CompiledCase, index: Int): AgentSource = if (case === ws.case) ws.laneSource(index) else AgentSource.of(case.spec.laneSources[index], ws.deidentifier)

    /** [x] in 0..1 with two decimals, without platform formatting. */
    fun fixed2(x: Float): String {
        val hundredths = (x.coerceIn(0f, 1f) * 100f).roundToInt()
        return "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}"
    }

    /** The probe's values as agent-facing `name = json` pairs, for the reduce summary. */
    fun named(probe: Probe, ws: AgentWorkspace): String = probe.values.zip(ws.case.schema.params).joinToString(", ") { (value, spec) ->
        "${ws.agentName(spec.name)} = ${valueText(value)}"
    }

    private fun valueText(value: ProbeValue): String = when (value) {
        is ProbeValue.IntV -> value.value.toString()
        is ProbeValue.LongV -> value.value.toString()
        is ProbeValue.BoolV -> value.value.toString()
        is ProbeValue.StrV -> "\"${value.value}\""
        is ProbeValue.IntArrV -> value.values.toString()
        is ProbeValue.LongArrV -> value.values.toString()
        else -> ProbeJson.encodeValue(value)
    }

    private fun reason(e: Exception): String = (e.message ?: e::class.simpleName ?: "unreadable").lineSequence().first().take(MAX_REASON)
}
