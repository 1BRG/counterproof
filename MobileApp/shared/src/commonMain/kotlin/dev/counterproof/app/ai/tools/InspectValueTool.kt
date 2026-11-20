package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import kotlinx.serialization.Serializable

/**
 * `inspect_value` (blueprint Section 6.2): the value of a variable or element (`best`, `a[3]`, `a[i]`, `xs.size`) of a
 * visible lane at the end of one step, and its last five writes up to that step. The expression is read in agent-facing
 * names and translated to the original ones before the recording is read.
 */
class InspectValueTool(private val workspace: AgentWorkspace) :
    SimpleTool<InspectValueTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Reads a variable or element such as a[3] or a[i] in one lane at the end of a step, with its last " +
            "five writes up to that step.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("The lane index, as read_case lists it.")
        val lane: Int,
        @property:LLMDescription("The step, from 0 to the lane's step count.")
        val step: Long,
        @property:LLMDescription("A local, an element such as a[3] or a[i], or a member such as a.size, as named in the source read_case showed.")
        val name: String,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        val recorded = when (val arg = TraceToolSupport.lane(workspace, args.lane)) {
            is TraceLaneArg.Error -> return@tool arg.message
            is TraceLaneArg.Ok -> arg.lane
        }
        TraceToolSupport.stepError(args.step, recorded)?.let { return@tool it }
        val expression = args.name.trim()
        if (expression.isEmpty()) return@tool "${AgentWorkspace.ERROR_PREFIX}name is empty"
        val snapshot = recorded.seek(args.step) ?: return@tool "${AgentWorkspace.ERROR_PREFIX}lane ${args.lane} cannot be stepped through"
        val notInScope = "${AgentWorkspace.ERROR_PREFIX}$expression is not in scope at step ${args.step} of lane ${args.lane}, or its index is out of bounds"
        val original = TraceToolSupport.originalExpression(workspace, expression) ?: return@tool notInScope
        val value = snapshot.inspect(original) ?: return@tool notInScope
        val writes = recorded.recentWrites(original, args.step, limit = RECENT_WRITES)
        buildString {
            appendLine("lane ${args.lane}, step ${args.step}: $expression = ${workspace.agentText(value)}")
            if (writes.isEmpty()) {
                append("no writes up to step ${args.step} (set from the input or never written)")
            } else {
                append("last writes up to step ${args.step}: ")
                append(
                    writes.joinToString(", ") { (step, written) ->
                        val line = recorded.seek(step)?.line?.let { TraceToolSupport.line(workspace, args.lane, it) }
                        "step $step" + (line?.let { " (line $it)" } ?: "") + " = ${workspace.agentText(written)}"
                    },
                )
            }
        }
    }

    companion object {
        const val NAME = "inspect_value"
        const val RECENT_WRITES = 5
    }
}
