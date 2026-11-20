package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.workspace.AgentWorkspace
import kotlinx.serialization.Serializable

/**
 * `run_probe` (blueprint Section 6.2): commits one probe exactly like the Bench does. The run joins the workspace's
 * [AgentWorkspace.gaugeSession] (so its coverage frontier grows across probes), counts towards the attempt counters,
 * becomes [AgentWorkspace.lastProbe] and is reported as [AgentEvent.ProbeTried].
 *
 * In a Foundry run with a staged candidate ([AgentWorkspace.stagedVariant], set by `compile_kite`), the probe runs on
 * the draft case instead: every submitted variant plus the candidate as the last lane, labelled `draft`, so the model
 * sees the candidate's output beside the earlier variants before it submits.
 */
class RunProbeTool(private val workspace: AgentWorkspace) :
    SimpleTool<RunProbeTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Runs every lane of the case on one input. Reports each lane's output, whether the lanes split, " +
            "and how close the input is to the next gate.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("The input as ProbeJson, in exactly the shape read_case showed.")
        val probe: String,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        when (val parsed = ToolJson.parseProbe(args.probe, workspace)) {
            is ProbeArg.Error -> parsed.message

            is ProbeArg.Ok -> {
                val probe = parsed.probe
                workspace.lastProbe = probe
                val draft = workspace.stagedVariant?.compiled
                val outcome = if (draft != null) {
                    workspace.engine.run(draft, probe)
                } else {
                    workspace.engine.run(workspace.case, probe, session = workspace.gaugeSession)
                }
                workspace.recordProbe(outcome)
                workspace.emitEvent(AgentEvent.ProbeTried(probe, outcome.split != null, outcome.reading.proximity))
                ToolJson.describe(outcome, workspace, draft ?: workspace.case)
            }
        }
    }

    companion object {
        const val NAME = "run_probe"
    }
}
