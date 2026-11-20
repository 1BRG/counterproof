package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.ToolRegistry
import dev.counterproof.app.ai.workspace.AgentWorkspace

/** The Adversary's six tools over one workspace (blueprint Section 6.2), in the order the prompt introduces them. */
fun adversaryTools(ws: AgentWorkspace): ToolRegistry = ToolRegistry {
    tool(ReadCaseTool(ws))
    tool(CheckContractTool(ws))
    tool(RunProbeTool(ws))
    tool(ApplyBrushTool(ws))
    tool(ReduceWitnessTool(ws))
    tool(SubmitWitnessTool(ws))
}
