package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.slice.ForkRequest
import dev.counterproof.app.engine.slice.WatchRef
import kotlinx.serialization.Serializable

/**
 * `fork` (blueprint Section 6.2, P1): a what-if run of a visible lane: seek to the end of a step, overwrite one local or
 * array / list / map cell with a number, and run to the end. Reports whether the lane's outcome changed and both
 * outcomes. A fork is never hashed, sealed or rated.
 */
class ForkTool(private val workspace: AgentWorkspace) :
    SimpleTool<ForkTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "What-if: sets one local or element such as a[3] to a value at the end of a step, runs the lane to " +
            "the end, and reports whether its outcome changed.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("The lane index, as read_case lists it.")
        val lane: Int,
        @property:LLMDescription("The step whose end state is changed, from 0 to the lane's step count.")
        val step: Long,
        @property:LLMDescription("A numeric, boolean or char local, or an element such as a[3] or a[i], as named in the source read_case showed.")
        val name: String,
        @property:LLMDescription("The new value (booleans: 1 or 0; chars: the code).")
        val value: Long,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        val (run, recorded) = when (val arg = TraceToolSupport.lane(workspace, args.lane)) {
            is TraceLaneArg.Error -> return@tool arg.message
            is TraceLaneArg.Ok -> arg.run to arg.lane
        }
        TraceToolSupport.stepError(args.step, recorded)?.let { return@tool it }
        val expression = args.name.trim()
        if (expression.isEmpty()) return@tool "${AgentWorkspace.ERROR_PREFIX}name is empty"
        val snapshot = recorded.seek(args.step) ?: return@tool "${AgentWorkspace.ERROR_PREFIX}lane ${args.lane} cannot be stepped through"
        val ref = TraceToolSupport.originalExpression(workspace, expression)?.let { snapshot.resolve(it) }
            ?: return@tool "${AgentWorkspace.ERROR_PREFIX}$expression is not a local or an element in bounds at step ${args.step} of lane ${args.lane}"
        if (ref is WatchRef.Local) {
            val type = snapshot.local(ref.name)?.type
            if (type !in FORKABLE) return@tool "${AgentWorkspace.ERROR_PREFIX}$expression holds a $type; fork writes numbers, booleans and chars only"
        }
        if (snapshot.trap != null) return@tool "${AgentWorkspace.ERROR_PREFIX}lane ${args.lane} trapped at step ${args.step}; fork an earlier step"
        val result = workspace.engine.fork(run, ForkRequest(args.lane, args.step, ref, args.value))
        buildString {
            appendLine("fork of lane ${args.lane} at step ${args.step}: $expression = ${args.value}")
            appendLine("outcome changed: ${if (result.outcomeChanged) "yes" else "no"}")
            appendLine("original: ${ToolJson.result(recorded.run, workspace)}, steps ${recorded.run.steps}")
            append("forked: ${ToolJson.result(result.run, workspace)}, steps ${result.run.steps}")
        }
    }

    companion object {
        const val NAME = "fork"
        private val FORKABLE = setOf(KiteType.Int, KiteType.Long, KiteType.Boolean, KiteType.Char)
    }
}
