package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import kotlinx.serialization.Serializable

/**
 * `seek_step` (blueprint Section 6.2): the state of a visible lane of the recorded witness at the end of one step: the
 * line (as `read_case` numbered it) and its text, the function and call depth, what the step wrote, a return or a trap,
 * and every local with its value. Step 0 is the state before the first statement.
 */
class SeekStepTool(private val workspace: AgentWorkspace) :
    SimpleTool<SeekStepTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Shows one lane of the witness run at the end of a step: the line and its source, the function and " +
            "call depth, what the step wrote, and every local with its value.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("The lane index, as read_case lists it.")
        val lane: Int,
        @property:LLMDescription("The step, from 0 (before the first statement) to the lane's step count.")
        val step: Long,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        val recorded = when (val arg = TraceToolSupport.lane(workspace, args.lane)) {
            is TraceLaneArg.Error -> return@tool arg.message
            is TraceLaneArg.Ok -> arg.lane
        }
        TraceToolSupport.stepError(args.step, recorded)?.let { return@tool it }
        val snapshot = recorded.seek(args.step) ?: return@tool "${AgentWorkspace.ERROR_PREFIX}lane ${args.lane} cannot be stepped through"
        buildString {
            if (args.step == 0L) {
                appendLine("lane ${args.lane}, step 0 of ${recorded.steps}: before the first statement")
            } else {
                val line = TraceToolSupport.line(workspace, args.lane, snapshot.line)
                val function = workspace.agentName(snapshot.functionName)
                appendLine("lane ${args.lane}, step ${args.step} of ${recorded.steps}: line ${line ?: "?"}, in $function (call depth ${snapshot.depth})")
                val text = TraceToolSupport.sourceLine(workspace, args.lane, line)
                if (text.isNotEmpty()) appendLine("  $line| $text")
                if (snapshot.callStack.size > 1) appendLine("call stack: " + snapshot.callStack.joinToString(" > ") { workspace.agentName(it) })
                val writes = TraceToolSupport.writes(workspace, snapshot)
                appendLine("wrote: ${writes.ifEmpty { "nothing" }}")
            }
            snapshot.returnValue?.let { appendLine("returns: ${workspace.agentText(it)}") }
            snapshot.trap?.let { trap -> appendLine("trap ${trap.kind}" + trap.message?.let { ": " + workspace.agentText(it) }.orEmpty()) }
            append("locals: ${TraceToolSupport.locals(workspace, snapshot)}")
        }
    }

    companion object {
        const val NAME = "seek_step"
    }
}
