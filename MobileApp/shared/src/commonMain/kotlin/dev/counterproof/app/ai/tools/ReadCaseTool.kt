package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import kotlinx.serialization.Serializable

/**
 * `read_case` (blueprint Section 6.2): the statement, the entry signature, the schema with its bounds and an example
 * ProbeJson, the brushes each parameter accepts (featured first), the contract and every visible lane's source with
 * 1-based line numbers. A sealed lane is listed as `<sealed>` with no source; `//@target` lines never appear. A Foundry
 * draft with no lanes yet shows the `solve` signature its variants must have and says no variant is submitted.
 */
class ReadCaseTool(private val workspace: AgentWorkspace) :
    SimpleTool<ReadCaseTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Reads the case: its statement, the solve signature, the input schema with an example probe, the " +
            "brushes per parameter, the contract and the visible lane sources with line numbers. Call it first.",
    ) {
    /** No arguments. */
    @Serializable
    class Args

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        describe(workspace)
    }

    companion object {
        const val NAME = "read_case"
        const val NO_LANES = "lanes: no variants submitted yet"

        /** The full `read_case` text (before the workspace's output cap). */
        fun describe(ws: AgentWorkspace): String = buildString {
            val case = ws.case
            appendLine("case: ${case.manifest.title} (${case.claim.kind})")
            appendLine("statement: ${case.manifest.statement}")
            appendLine("signature: ${ToolJson.signature(ws)}")
            appendLine("schema (probe values in this order):")
            appendLine(ToolJson.schema(ws))
            appendLine("example probe: ${ToolJson.example(ws)}")
            appendLine("brushes:")
            for ((index, spec) in case.schema.params.withIndex()) {
                appendLine("  ${ws.agentName(spec.name)}: " + ws.engine.brushes(case, index).joinToString(", ") { it.id })
            }
            appendLine("contract:")
            appendLine(ws.contractSource.numbered())
            if (ws.isFoundry) appendLine("variants: ${ws.variants.size} of ${ws.requestedVariants} submitted")
            if (case.lanes.isEmpty()) appendLine(NO_LANES)
            for (lane in case.lanes) {
                if (lane.sealed) {
                    appendLine("lane ${lane.index} (${lane.label}): <sealed>")
                } else {
                    appendLine("lane ${lane.index} (${lane.label}):")
                    appendLine(ws.laneSource(lane.index).numbered())
                }
            }
        }.trimEnd()
    }
}
