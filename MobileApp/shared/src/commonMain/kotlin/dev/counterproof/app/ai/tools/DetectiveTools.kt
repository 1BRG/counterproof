package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.ToolRegistry
import dev.counterproof.app.ai.workspace.AgentWorkspace

/** The Detective's seven tools over one workspace (blueprint Section 6.2), in the order the prompt introduces them. */
fun detectiveTools(ws: AgentWorkspace): ToolRegistry = ToolRegistry {
    tool(ReadCaseTool(ws))
    tool(FirstDivergenceTool(ws))
    tool(SliceTool(ws))
    tool(SeekStepTool(ws))
    tool(InspectValueTool(ws))
    tool(ForkTool(ws))
    tool(SubmitReportTool(ws))
}
