package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.workspace.AgentSource
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.ai.workspace.DetectiveReport
import dev.counterproof.app.ai.workspace.EvidenceItem
import dev.counterproof.app.ai.workspace.toAgentReport
import kotlinx.serialization.Serializable

/**
 * `submit_report` (blueprint Section 6.2): the Detective's answer, checked mechanically. It is `REJECTED: <reason>`
 * (and [AgentWorkspace.report] stays unset) when the lane does not exist, is sealed or has no forensic trace; when the
 * summary, the fix or the evidence is missing; when the root-cause line is outside the lane's causal slice; or when an
 * evidence item cites a step outside `1..steps` or a line outside the slice (the reason names the item, its step and its
 * line). Lines are those `read_case` showed; without a scrubbable slice any shown line may be cited.
 *
 * On `ACCEPTED` every line is stored as the line a person sees on the Bench and in Replay (the source with `//@target`
 * directives removed, original identifiers), so a de-identified report reads correctly next to the real source.
 */
class SubmitReportTool(private val workspace: AgentWorkspace) :
    SimpleTool<SubmitReportTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Submits the root-cause report. Each evidence item cites a real step, a line in the causal slice and " +
            "one observed value. Answers ACCEPTED, or REJECTED naming what failed checking.",
    ) {
    @Serializable
    data class EvidenceArg(
        @property:LLMDescription("A step of the lane's run that you inspected (1 to the lane's step count).")
        val step: Long,
        @property:LLMDescription("A line of the lane's causal slice, numbered as read_case showed it.")
        val line: Int,
        @property:LLMDescription("One observed value at that step, e.g. \"run = 2 after a[1] == a[0]\".")
        val claim: String,
    )

    @Serializable
    data class Args(
        @property:LLMDescription("The faulty lane's index.")
        val lane: Int,
        @property:LLMDescription("The single wrong line, numbered as read_case showed it; it must lie in the causal slice.")
        val rootCauseLine: Int,
        @property:LLMDescription("Under 80 words: what goes wrong and under which condition.")
        val summary: String,
        @property:LLMDescription("The steps, lines and values that prove it.")
        val evidence: List<EvidenceArg>,
        @property:LLMDescription("The smallest change that fixes the line.")
        val suggestedFix: String,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        verify(args)?.let { return@tool "$REJECTED $it" }
        val raw = workspace.case.spec.laneSources[args.lane]
        val agentSource = workspace.laneSource(args.lane)
        val visible = AgentSource.plain(raw)
        fun human(line: Int): Int = agentSource.originalLine(line)?.let { visible.displayLine(it) } ?: line
        val report = DetectiveReport(
            lane = args.lane,
            rootCauseLine = human(args.rootCauseLine),
            summary = args.summary.trim(),
            evidence = args.evidence.map { EvidenceItem(it.step, human(it.line), it.claim.trim()) },
            suggestedFix = args.suggestedFix.trim(),
        )
        workspace.report = report
        workspace.emitEvent(AgentEvent.ReportSubmitted(report.toAgentReport()))
        ACCEPTED
    }

    /** Why [args] fails mechanical checking, or null when it passes. */
    private fun verify(args: Args): String? {
        val lanes = workspace.case.lanes
        if (args.lane !in lanes.indices) return "lane ${args.lane} does not exist (lanes 0..${lanes.size - 1})"
        if (lanes[args.lane].sealed) return "lane ${args.lane} is sealed"
        val recorded = workspace.forensic?.lane(args.lane) ?: return "no forensic trace exists for lane ${args.lane}"
        if (args.summary.isBlank()) return "the summary is empty"
        if (args.suggestedFix.isBlank()) return "the suggested fix is empty"
        if (args.evidence.isEmpty()) return "the report cites no evidence"
        val citable = TraceToolSupport.citableLines(workspace, recorded)
        val citableText = citable.joinToString(", ")
        val inSlice = recorded.scrubbable && recorded.defaultSlice?.lines?.isNotEmpty() == true
        val where = if (inSlice) "the causal slice of lane ${args.lane} (lines $citableText)" else "lane ${args.lane} (lines 1..${citable.size})"
        if (args.rootCauseLine !in citable) return "root cause line ${args.rootCauseLine} is not in $where"
        for ((i, item) in args.evidence.withIndex()) {
            val label = "evidence[$i] (step ${item.step}, line ${item.line})"
            if (item.step !in 1..recorded.steps) return "$label: step ${item.step} does not exist (lane ${args.lane} ran steps 1..${recorded.steps})"
            if (item.line !in citable) return "$label: line ${item.line} is not in $where"
            if (item.claim.isBlank()) return "$label: the claim is empty"
        }
        return null
    }

    companion object {
        const val NAME = "submit_report"
        const val ACCEPTED = "ACCEPTED"
        const val REJECTED = "REJECTED:"
    }
}
