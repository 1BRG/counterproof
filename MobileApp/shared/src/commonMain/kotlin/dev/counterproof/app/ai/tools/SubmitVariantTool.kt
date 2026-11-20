package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.serialization.typeToken
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.Prompts
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.ai.workspace.SubmittedVariant
import dev.counterproof.app.engine.casefile.CaseCompiler
import dev.counterproof.app.engine.casefile.CompileOutcome
import kotlinx.serialization.Serializable

/**
 * `submit_variant` (blueprint Section 6.2): the Foundry's answer, one variant at a time. Checked mechanically: a label
 * and a rationale, a free lane (at most seven), a source that compiles with the contract's `solve` signature and the
 * shared return type, a label no other lane has, and not a variable-renamed copy of an earlier variant. `ACCEPTED as
 * lane n` recompiles the workspace case with the new lane (so `run_probe` shows it beside the earlier ones), clears the
 * staged candidate, records the variant and emits [AgentEvent.VariantSubmitted]; the answer names the next persona
 * while fewer variants than requested are in. Anything else answers `REJECTED: <reason>` and changes nothing.
 */
class SubmitVariantTool(private val workspace: AgentWorkspace) :
    SimpleTool<SubmitVariantTool.Args>(
        argsType = typeToken<Args>(),
        name = NAME,
        description = "Submits one finished variant as a new lane of the case. Answers ACCEPTED as lane n, or REJECTED " +
            "with diagnostics, a signature mismatch or the earlier lane it duplicates.",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("A short label naming the approach, such as Sort + merge.")
        val label: String,
        @property:LLMDescription("The complete Kite source: fun solve plus any helper functions. Compile it with compile_kite first.")
        val source: String,
        @property:LLMDescription("One or two sentences: how this variant differs from the others and which persona it follows.")
        val rationale: String,
    )

    override suspend fun execute(args: Args): String = workspace.tool(name, ToolJson.json.encodeToString(Args.serializer(), args)) {
        val label = args.label.trim()
        val rationale = args.rationale.trim()
        if (label.isEmpty()) return@tool "$REJECTED the label is blank"
        if (rationale.isEmpty()) return@tool "$REJECTED the rationale is blank"
        if (workspace.case.lanes.size >= CaseCompiler.MAX_LANES) return@tool "$REJECTED the case already has ${CaseCompiler.MAX_LANES} lanes, the most a case can hold"
        val candidate = when (val checked = FoundrySupport.candidate(workspace, args.source)) {
            is FoundryCandidate.Error -> return@tool "$REJECTED " + checked.message.removePrefix(AgentWorkspace.ERROR_PREFIX)
            is FoundryCandidate.Ok -> checked
        }
        workspace.case.lanes.firstOrNull { it.label.equals(label, ignoreCase = true) }?.let {
            return@tool "$REJECTED lane ${it.index} is already labelled ${it.label}; choose another label"
        }
        val normalized = FoundrySupport.normalized(args.source)
        workspace.variants.firstOrNull { FoundrySupport.normalized(it.source) == normalized }?.let {
            return@tool "$REJECTED duplicate of lane ${it.lane} (same implementation with renamed variables)"
        }
        val updated = when (val outcome = workspace.engine.compileFoundryDraft(FoundrySupport.specWith(workspace, label, args.source))) {
            is CompileOutcome.Failure -> return@tool "$REJECTED " + outcome.diagnostics.take(FoundrySupport.MAX_DIAGNOSTICS).joinToString("; ")
            is CompileOutcome.Success -> outcome.case
        }
        val lane = updated.lanes.last().index
        workspace.case = updated
        if (workspace.expectedReturnType == null) workspace.expectedReturnType = candidate.returnType
        workspace.stagedVariant = null
        workspace.variants += SubmittedVariant(label, args.source, rationale, lane)
        workspace.emitEvent(AgentEvent.VariantSubmitted(lane, label, rationale, args.source))
        buildString {
            append("$ACCEPTED $lane")
            val submitted = workspace.variants.size
            val requested = workspace.requestedVariants
            if (submitted < requested) {
                val next = submitted + 1
                append("\nNext variant ($next of $requested) persona: ${Prompts.foundryPersona(next)}")
            } else if (requested > 0) {
                append("\nAll $requested requested variants are submitted. Answer with a one-line summary.")
            }
        }
    }

    companion object {
        const val NAME = "submit_variant"
        const val ACCEPTED = "ACCEPTED as lane"
        const val REJECTED = "REJECTED:"
    }
}
