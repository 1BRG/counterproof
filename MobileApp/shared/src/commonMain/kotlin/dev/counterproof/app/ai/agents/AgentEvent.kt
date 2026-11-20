package dev.counterproof.app.ai.agents

import dev.counterproof.app.domain.model.AgentDetectiveReport
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.Probe

/** What the Lab asks the agent runner to do (blueprint Section 6.2). */
sealed interface AgentRequest {
    data class Adversary(val caseId: String) : AgentRequest

    data class Detective(val caseId: String, val witnessId: String) : AgentRequest

    /**
     * The Foundry: write [count] (2 to 7) distinct `solve` variants for [statement] over [schema] and [contractSource].
     * [returnType] fixes the variants' return type when set (otherwise the first accepted variant fixes it); [title]
     * names the draft.
     */
    data class Foundry(
        val statement: String,
        val schema: InputSchema,
        val contractSource: String,
        val count: Int,
        val title: String = DEFAULT_TITLE,
        val returnType: KiteType? = null,
    ) : AgentRequest {
        companion object {
            const val DEFAULT_TITLE = "Foundry case"
        }
    }

    /** Replays the stored run [runId] (bundled or the user's own). */
    data class Replay(val runId: String) : AgentRequest
}

/** The run screen's feed: one event per strategy node, model turn and tool call (blueprint Section 6.2). */
sealed interface AgentEvent {
    data class Started(val agent: String, val provider: String, val model: String, val replay: Boolean) : AgentEvent

    /** [node] is one of [NODE_ASK_MODEL], [NODE_RUN_TOOLS], [NODE_RETURN_RESULTS], [NODE_NUDGE]. */
    data class NodeEntered(val node: String) : AgentEvent

    /** Model turn [index] (1-based) and its text, if any. */
    data class ModelTurn(val index: Int, val text: String?) : AgentEvent

    /** Tool call [ordinal] (1-based) began. */
    data class ToolCalled(val ordinal: Int, val tool: String, val argsPreview: String) : AgentEvent

    /** Tool call [ordinal] returned. [reproduced] is null in a live run, else whether replay matched the recording. */
    data class ToolReturned(val ordinal: Int, val tool: String, val preview: String, val reproduced: Boolean?) : AgentEvent

    data class ProbeTried(val probe: Probe, val split: Boolean, val proximity: Float) : AgentEvent

    /** `submit_report` accepted [report] (lines as the Bench shows them), live or in replay. */
    data class ReportSubmitted(val report: AgentDetectiveReport) : AgentEvent

    /** `submit_variant` accepted a Foundry variant as lane [lane], live or in replay. */
    data class VariantSubmitted(val lane: Int, val label: String, val rationale: String, val source: String) : AgentEvent

    data class Finished(val outcome: String, val runId: String, val reproduced: Int, val toolCalls: Int) : AgentEvent

    data class Failed(val message: String) : AgentEvent

    companion object {
        const val NODE_ASK_MODEL = "askModel"
        const val NODE_RUN_TOOLS = "runTools"
        const val NODE_RETURN_RESULTS = "returnResults"
        const val NODE_NUDGE = "nudge"
    }
}
