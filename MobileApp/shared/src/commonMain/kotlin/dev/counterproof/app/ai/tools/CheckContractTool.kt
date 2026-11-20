package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import kotlinx.serialization.Serializable

/**
 * `check_contract` (blueprint Section 6.2): `valid`, or the first schema rule (agent-facing parameter name) or contract
 * rule (agent-facing line and message) the probe breaks. Runs no lane and counts as no probe.
 */
class CheckContractTool(private val workspace: AgentWorkspace) :
    SimpleTool<CheckContractTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Checks one input against the schema and the contract without running any lane. Answers valid, " +
            "or the rule it breaks.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("The input as ProbeJson, in exactly the shape read_case showed.")
        val probe: String,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        when (val parsed = ToolJson.parseProbe(args.probe, workspace, checkSchema = false)) {
            is ProbeArg.Error -> parsed.message
            is ProbeArg.Ok -> ToolJson.contractVerdict(parsed.probe, workspace)
        }
    }

    companion object {
        const val NAME = "check_contract"
    }
}
