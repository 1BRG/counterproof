package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import kotlinx.serialization.Serializable

/**
 * `first_divergence` (blueprint Section 6.2): where the claim's aligned pair of lanes first wrote different values or
 * took different branches on the recorded witness: both lanes' steps and lines (as `read_case` numbered them) and what
 * differed, in agent-facing names. Without an aligned divergence it says so; the agent then reads the slice instead.
 */
class FirstDivergenceTool(private val workspace: AgentWorkspace) :
    SimpleTool<FirstDivergenceTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Where the two compared lanes of the witness run first differ: the step and line in each lane and " +
            "what differed. Says when the lanes are not aligned.",
    ) {
    /** No arguments. */
    @Serializable
    class Args

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        val run = workspace.forensic ?: return@tool TraceToolSupport.NO_TRACE
        val d = run.firstDivergence ?: return@tool NOT_ALIGNED
        fun where(lane: Int, step: Long): String {
            val label = workspace.case.lanes.getOrNull(lane)?.label ?: "lane $lane"
            val engineLine = run.lane(lane)?.seek(step)?.line
            val line = engineLine?.let { TraceToolSupport.line(workspace, lane, it) }
            return "lane $lane ($label): step $step" + (line?.let { ", line $it" } ?: "")
        }
        buildString {
            appendLine("first divergence of lanes ${d.laneA} and ${d.laneB}")
            appendLine(where(d.laneA, d.stepA))
            appendLine(where(d.laneB, d.stepB))
            append("what: ${TraceToolSupport.divergenceText(workspace, d.what, d.laneA, d.laneB)}")
        }
    }

    companion object {
        const val NAME = "first_divergence"
        const val NOT_ALIGNED = "lanes are not aligned (no aligned state divergence)"
    }
}
