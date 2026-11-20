package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.ai.workspace.StagedVariant
import kotlinx.serialization.Serializable

/**
 * `compile_kite` (blueprint Section 6.2): compiles one candidate through the engine and checks its `solve` against the
 * contract and the shared return type. `OK: fun solve(...): T` stages the candidate on
 * [AgentWorkspace.stagedVariant], so `run_probe` runs it beside the submitted variants before it is submitted; any
 * problem answers `ERROR:` with up to ten `line:col message` diagnostics and clears the staged candidate.
 */
class CompileKiteTool(private val workspace: AgentWorkspace) :
    SimpleTool<CompileKiteTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Compiles one Kite source defining fun solve. Answers OK with the signature (and stages the " +
            "candidate so run_probe runs it beside the submitted variants), or up to ten line:col diagnostics.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("The complete Kite source of one variant: fun solve plus any helper functions.")
        val source: String,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        when (val candidate = FoundrySupport.candidate(workspace, args.source)) {
            is FoundryCandidate.Error -> {
                workspace.stagedVariant = null
                candidate.message
            }

            is FoundryCandidate.Ok -> {
                val draft = FoundrySupport.draftWith(workspace, StagedVariant.DRAFT_LABEL, args.source)
                workspace.stagedVariant = StagedVariant(args.source, candidate.signature, candidate.returnType, draft)
                buildString {
                    append("$OK ${candidate.signature}")
                    if (draft != null) {
                        val lane = draft.lanes.last().index
                        append("\nstaged: run_probe now runs this candidate as lane $lane (${StagedVariant.DRAFT_LABEL}) beside ")
                        append("${workspace.variants.size} submitted variant(s)")
                    }
                }
            }
        }
    }

    companion object {
        const val NAME = "compile_kite"
        const val OK = "OK:"
    }
}
