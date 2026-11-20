package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.engine.probe.ContractResult
import kotlinx.serialization.Serializable

/**
 * `submit_witness` (blueprint Section 6.2): the Adversary's answer. The probe is checked mechanically (schema,
 * contract, then every lane): `ACCEPTED` sets [AgentWorkspace.acceptedWitness] and its explanation; otherwise
 * `REJECTED: <reason>` (out of contract, or the lanes agree) and nothing is set.
 */
class SubmitWitnessTool(private val workspace: AgentWorkspace) :
    SimpleTool<SubmitWitnessTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Submits the final witness: a valid input on which the lanes split. Answers ACCEPTED, or REJECTED " +
            "with the reason.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("The witness as ProbeJson; submit only a probe that run_probe reported as split.")
        val probe: String,
        @property:LLMDescription("Two sentences: why the lanes split on this input, naming the faulty line.")
        val explanation: String,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        val probe = when (val parsed = ToolJson.parseProbe(args.probe, workspace, checkSchema = false)) {
            is ProbeArg.Error -> return@tool parsed.message
            is ProbeArg.Ok -> parsed.probe
        }
        ToolJson.schemaViolation(probe, workspace)?.let { return@tool "$REJECTED out of contract, schema: $it" }
        val outcome = workspace.engine.run(workspace.case, probe)
        val violation = outcome.contract as? ContractResult.Violation
        when {
            violation != null -> "$REJECTED out of contract, ${ToolJson.rule(violation, workspace)}"

            outcome.split == null -> {
                val outputs = outcome.lanes.joinToString(", ") { "lane ${it.lane} ${ToolJson.result(it, workspace)}" }
                "$REJECTED the lanes agree on this probe ($outputs)"
            }

            else -> {
                workspace.acceptedWitness = probe
                workspace.witnessExplanation = args.explanation.trim()
                workspace.lastSplitOutcome = outcome
                ACCEPTED
            }
        }
    }

    companion object {
        const val NAME = "submit_witness"
        const val ACCEPTED = "ACCEPTED"
        const val REJECTED = "REJECTED:"
    }
}
