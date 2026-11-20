package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.engine.slice.InputRef
import kotlinx.serialization.Serializable

/**
 * `slice` (blueprint Section 6.2): the causal slice of a visible lane of the recorded witness, from its default
 * criterion (the trap, the first diverging step, else the step that produced the result): how many steps it holds and
 * which, the lines (as `read_case` numbered them) and the input elements it depends on, in agent-facing names.
 */
class SliceTool(private val workspace: AgentWorkspace) :
    SimpleTool<SliceTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "The causal slice of one lane of the witness run: the steps and lines the outcome depends on, and " +
            "the input elements involved. submit_report may cite only these lines.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("The lane index, as read_case lists it.")
        val lane: Int,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        val recorded = when (val arg = TraceToolSupport.lane(workspace, args.lane)) {
            is TraceLaneArg.Error -> return@tool arg.message
            is TraceLaneArg.Ok -> arg.lane
        }
        val slice = recorded.defaultSlice ?: return@tool "${AgentWorkspace.ERROR_PREFIX}lane ${args.lane} has no causal slice"
        val criterionLine = recorded.seek(slice.criterion.toLong())?.line?.let { TraceToolSupport.line(workspace, args.lane, it) }
        val lines = TraceToolSupport.sliceLines(workspace, args.lane, slice)
        val inputs = slice.inputs.sortedWith(compareBy<InputRef> { it.param }.thenBy { it.index }).map { TraceToolSupport.inputLabel(workspace, it) }
        buildString {
            appendLine("lane ${args.lane} causal slice from step ${slice.criterion}" + (criterionLine?.let { " (line $it)" } ?: ""))
            appendLine("steps: ${slice.stepCount} of ${recorded.steps}: ${TraceToolSupport.stepRanges(slice, recorded.steps)}")
            appendLine("lines: ${lines.joinToString(", ").ifEmpty { "none" }}")
            append("inputs: ${inputs.joinToString(", ").ifEmpty { "none" }}")
        }
    }

    companion object {
        const val NAME = "slice"
    }
}
