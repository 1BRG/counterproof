package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.engine.probe.Rng
import kotlinx.serialization.Serializable

/**
 * `apply_brush` (blueprint Section 6.2): paints one parameter with a brush, keeping the other parameters of the last
 * probe (or the case's initial probe). [Args.param] is the agent-facing name (`p1` when de-identified; the original
 * name is accepted too). The result becomes [AgentWorkspace.lastProbe] and is returned as ProbeJson.
 */
class ApplyBrushTool(private val workspace: AgentWorkspace) :
    SimpleTool<ApplyBrushTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Builds a structured input: applies a brush (see read_case) to one parameter of the last probe and " +
            "returns the new probe as ProbeJson. Other parameters keep their values.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("The parameter to paint, by the name read_case showed.")
        val param: String,
        @property:LLMDescription("A brush id that read_case lists for this parameter.")
        val brush: String,
        @property:LLMDescription("How many elements to generate (ignored by transforms such as sorted-up).")
        val size: Int = DEFAULT_SIZE,
        @property:LLMDescription("Seed for the brush's random choices; the same seed gives the same probe.")
        val seed: Long = DEFAULT_SEED,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        val case = workspace.case
        val names = case.schema.params.map { workspace.agentName(it.name) }
        val requested = args.param.trim()
        val index = case.paramIndex(workspace.originalName(requested)).takeIf { it >= 0 }
            ?: case.paramIndex(requested).takeIf { it >= 0 }
            ?: return@tool "${AgentWorkspace.ERROR_PREFIX}unknown parameter \"$requested\"; the parameters are ${names.joinToString(", ")}"
        val offered = workspace.engine.brushes(case, index).map { it.id }
        val brushId = args.brush.trim()
        if (brushId !in offered) {
            return@tool "${AgentWorkspace.ERROR_PREFIX}brush \"$brushId\" does not apply to ${names[index]}; use one of ${offered.joinToString(", ")}"
        }
        val base = workspace.lastProbe ?: workspace.engine.initialProbe(case)
        val painted = workspace.engine.applyBrush(case, base, index, brushId, args.size.coerceIn(0, MAX_SIZE), Rng(args.seed))
            ?: return@tool "${AgentWorkspace.ERROR_PREFIX}brush \"$brushId\" does not apply to ${names[index]}"
        workspace.lastProbe = painted
        ToolJson.encode(painted)
    }

    companion object {
        const val NAME = "apply_brush"
        const val DEFAULT_SIZE = 8
        const val DEFAULT_SEED = 42L

        /** Brushes repair to the schema anyway; this only keeps a wild size from allocating a huge list first. */
        const val MAX_SIZE = 4_096
    }
}
