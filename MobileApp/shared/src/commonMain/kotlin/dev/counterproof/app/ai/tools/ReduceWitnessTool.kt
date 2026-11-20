package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.ProbeSize
import kotlinx.coroutines.flow.last
import kotlinx.serialization.Serializable

/**
 * `reduce_witness` (blueprint Section 6.2): shrinks a splitting probe with the engine's reducer, keeping the same
 * failure, and returns the reduced probe with both element counts. The reduced probe becomes
 * [AgentWorkspace.lastProbe]. A probe that does not split is refused.
 */
class ReduceWitnessTool(private val workspace: AgentWorkspace) :
    SimpleTool<ReduceWitnessTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Shrinks an input on which the lanes split to a smaller one that still splits the same way. " +
            "Returns the reduced probe and the element counts before and after.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("A probe that run_probe reported as split, as ProbeJson.")
        val probe: String,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        val probe = when (val parsed = ToolJson.parseProbe(args.probe, workspace)) {
            is ProbeArg.Error -> return@tool parsed.message
            is ProbeArg.Ok -> parsed.probe
        }
        val case = workspace.case
        val outcome = workspace.engine.run(case, probe)
        val violation = outcome.contract as? ContractResult.Violation
        if (violation != null) return@tool "${AgentWorkspace.ERROR_PREFIX}the probe is out of contract (${ToolJson.rule(violation, workspace)})"
        if (outcome.split == null) return@tool "${AgentWorkspace.ERROR_PREFIX}the lanes agree on this probe; reduce only a probe that run_probe reported as split"
        val frames = workspace.engine.reduce(case, outcome)
            ?: return@tool "${AgentWorkspace.ERROR_PREFIX}this split cannot be reduced"
        val final = frames.last()
        workspace.lastProbe = final.probe
        buildString {
            appendLine("reduced: ${ToolJson.encode(final.probe)}")
            appendLine("values: ${ToolJson.named(final.probe, workspace)}")
            appendLine("elements: ${ProbeSize.of(probe).elements} -> ${ProbeSize.of(final.probe).elements}")
            append("minimal: ${if (final.minimal) "yes" else "no (reduction budget spent)"}")
        }
    }

    companion object {
        const val NAME = "reduce_witness"
    }
}
