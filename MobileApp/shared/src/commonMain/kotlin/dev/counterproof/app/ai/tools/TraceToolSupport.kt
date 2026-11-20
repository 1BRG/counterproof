package dev.counterproof.app.ai.tools

import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.run.RecordedLane
import dev.counterproof.app.engine.run.RecordedRun
import dev.counterproof.app.engine.slice.InputRef
import dev.counterproof.app.engine.slice.Slice
import dev.counterproof.app.engine.vm.trace.StepSnapshot

/** A lane argument of a Detective tool, checked against the workspace's forensic recording. */
internal sealed interface TraceLaneArg {
    data class Ok(val run: RecordedRun, val lane: RecordedLane) : TraceLaneArg

    data class Error(val message: String) : TraceLaneArg
}

/**
 * What the Detective's trace tools share (blueprint Section 6.2): the lane checks (a sealed lane answers
 * `ERROR: lane <n> is sealed`, exactly what a person is refused), and the printers that show steps, locals, slices
 * and divergences through the workspace's agent-facing view. Every line number is a line of the source `read_case`
 * showed ([AgentWorkspace.laneSource]), and every name goes through [AgentWorkspace.agentName] /
 * [AgentWorkspace.agentText], so a de-identified run never sees an original identifier.
 */
internal object TraceToolSupport {
    const val NO_TRACE = "${AgentWorkspace.ERROR_PREFIX}no witness is recorded for this run"
    private const val MAX_STEP_RANGES = 24

    /** [lane] when it is a recorded, visible lane (and scrubbable when [scrubbable]); else an `ERROR:` message. */
    fun lane(ws: AgentWorkspace, lane: Int, scrubbable: Boolean = true): TraceLaneArg {
        val run = ws.forensic ?: return TraceLaneArg.Error(NO_TRACE)
        val lanes = ws.case.lanes
        if (lane !in lanes.indices) return TraceLaneArg.Error("${AgentWorkspace.ERROR_PREFIX}lane $lane does not exist (lanes 0..${lanes.size - 1})")
        if (lanes[lane].sealed) return TraceLaneArg.Error(sealed(lane))
        val recorded = run.lane(lane) ?: return TraceLaneArg.Error("${AgentWorkspace.ERROR_PREFIX}lane $lane was not recorded")
        if (scrubbable && !recorded.scrubbable) {
            return TraceLaneArg.Error("${AgentWorkspace.ERROR_PREFIX}lane $lane ran ${recorded.steps} steps, too many to step through")
        }
        return TraceLaneArg.Ok(run, recorded)
    }

    fun sealed(lane: Int): String = "${AgentWorkspace.ERROR_PREFIX}lane $lane is sealed"

    /** `ERROR:` when [step] is outside `0..steps` of [lane], else null. */
    fun stepError(step: Long, lane: RecordedLane): String? = if (step in 0..lane.steps) null else "${AgentWorkspace.ERROR_PREFIX}step $step is outside 0..${lane.steps} of lane ${lane.lane}"

    private val IDENTIFIER = Regex("""[A-Za-z_][A-Za-z0-9_]*""")

    /**
     * The original form of agent-facing expression [expression] (`p1[v4]` to `a[i]`), or null when it names an original
     * identifier the agent was never shown (a de-identified run accepts only the names `read_case` showed).
     */
    fun originalExpression(ws: AgentWorkspace, expression: String): String? {
        val deidentifier = ws.deidentifier ?: return expression
        val mapping = deidentifier.mapping
        val shown = mapping.values.toSet()
        for (m in IDENTIFIER.findAll(expression)) {
            val afterDot = expression.substring(0, m.range.first).trimEnd().endsWith('.')
            if (!afterDot && m.value in mapping && m.value !in shown) return null
        }
        return deidentifier.translateExpressionToOriginal(expression)
    }

    /** The agent-facing display line of engine line [line] of [lane]. */
    fun line(ws: AgentWorkspace, lane: Int, line: Int): Int? = ws.laneSource(lane).displayLine(line)

    /** The agent-facing lines of [slice], ascending and distinct. */
    fun sliceLines(ws: AgentWorkspace, lane: Int, slice: Slice): List<Int> = slice.lines.mapNotNull { line(ws, lane, it) }.distinct().sorted()

    /**
     * The lines a `submit_report` may cite in [lane]: its causal slice when the run is scrubbable and the slice names any
     * line, else every line `read_case` showed.
     */
    fun citableLines(ws: AgentWorkspace, lane: RecordedLane): List<Int> {
        val slice = lane.defaultSlice?.takeIf { lane.scrubbable }?.let { sliceLines(ws, lane.lane, it) }.orEmpty()
        return slice.ifEmpty { (1..ws.laneSource(lane.lane).lines.size).toList() }
    }

    /** The 1-based steps of [slice] as ranges (`1-3, 5, 7`), at most [MAX_STEP_RANGES] of them. */
    fun stepRanges(slice: Slice, steps: Long): String {
        val ranges = ArrayList<String>()
        var start = -1L
        var prev = -1L
        var more = false
        fun close() {
            if (start < 0) return
            if (ranges.size == MAX_STEP_RANGES) {
                more = true
            } else {
                ranges += if (start == prev) "$start" else "$start-$prev"
            }
        }
        for (k in 1..steps) {
            if (!slice.containsStep(k.toInt())) continue
            if (start >= 0 && k == prev + 1) {
                prev = k
                continue
            }
            close()
            if (more) break
            start = k
            prev = k
        }
        if (!more) close()
        return if (ranges.isEmpty()) "none" else ranges.joinToString(", ") + if (more) ", …" else ""
    }

    /** `p1[0]`, `lo`, `a.size`: an input element of the slice in agent-facing names. */
    fun inputLabel(ws: AgentWorkspace, ref: InputRef): String {
        val spec = ws.case.schema.params.getOrNull(ref.param)
        val name = spec?.let { ws.agentName(it.name) } ?: "p${ref.param + 1}"
        val type = spec?.type
        return when {
            !ref.isWhole -> "$name[${ref.index}]"
            type is ParamType.IntP || type is ParamType.LongP || type is ParamType.BoolP || type == null -> name
            type is ParamType.StrP -> "$name.length"
            else -> "$name.size"
        }
    }

    /** `best = 1, run = 2*` (an asterisk marks a local this step wrote), in agent-facing names. */
    fun locals(ws: AgentWorkspace, snapshot: StepSnapshot): String = snapshot.locals.joinToString(", ") { local ->
        "${ws.agentName(local.name)} = ${ws.agentText(local.formatted)}" + if (local.written) "*" else ""
    }.ifEmpty { "none" }

    /** What [snapshot]'s statement wrote: `run = 2, a[3] = 5`, in agent-facing names. */
    fun writes(ws: AgentWorkspace, snapshot: StepSnapshot): String = snapshot.writes.joinToString(", ") { w -> "${ws.agentText(w.label)} = ${ws.agentText(w.formatted)}" }

    /** The source text of agent-facing line [line] of [lane], or empty. */
    fun sourceLine(ws: AgentWorkspace, lane: Int, line: Int?): String = line?.let { ws.laneSource(lane).lines.getOrNull(it - 1)?.trim() }.orEmpty()

    private val QUOTED = Regex("`[^`]*`")
    private const val SEALED_TEXT = "sealed"

    private val DIVERGENCE_LINE = Regex("""lane (\d+) continued at line (\d+)|\(line (\d+)\)|line (\d+)""")

    /**
     * A first-divergence sentence (`FirstDivergence`) as the agent sees it: every source line renumbered through the
     * lane it belongs to (`(line N)` names [laneA] then [laneB], `lane X continued at line N` lane X, any other `line N`
     * lane [laneA], the rule the Replay screen uses) and every other word through [AgentWorkspace.agentText]. A sealed
     * lane's quoted statement (`ran different statements: ...`) is replaced by `sealed`, as `read_case` hides its source.
     */
    fun divergenceText(ws: AgentWorkspace, raw: String, laneA: Int, laneB: Int): String {
        // `ran different statements: `<A>` (line X) vs `<B>` (line Y)` quotes both lanes: a sealed lane's quote is hidden.
        var quoted = 0
        val text = QUOTED.replace(raw) { m ->
            val lane = if (quoted++ == 0) laneA else laneB
            if (ws.case.lanes.getOrNull(lane)?.sealed == true) "`$SEALED_TEXT`" else m.value
        }
        fun map(lane: Int, digits: String): String {
            val n = digits.toIntOrNull() ?: return digits
            if (lane !in ws.case.lanes.indices) return digits
            return (line(ws, lane, n) ?: n).toString()
        }
        var parenthesised = 0
        val out = StringBuilder()
        var at = 0
        for (m in DIVERGENCE_LINE.findAll(text)) {
            out.append(ws.agentText(text.substring(at, m.range.first)))
            val g = m.groupValues
            out.append(
                when {
                    g[1].isNotEmpty() -> "lane ${g[1]} continued at line ${g[1].toIntOrNull()?.let { map(it, g[2]) } ?: g[2]}"
                    g[3].isNotEmpty() -> "(line ${map(if (parenthesised++ == 0) laneA else laneB, g[3])})"
                    else -> "line ${map(laneA, g[4])}"
                },
            )
            at = m.range.last + 1
        }
        out.append(ws.agentText(text.substring(at)))
        return out.toString()
    }
}
