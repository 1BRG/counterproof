package dev.counterproof.app.domain.model

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.InputSchema

/**
 * A stored [AgentRun] with a plain read model of its recording, for the run screen. Built by `RunAgentUseCase`, so
 * `presentation/` never decodes the `ai/` layer's recording format itself.
 */
data class AgentRunDetail(
    val run: AgentRun,
    /** Every recorded model turn, in order. */
    val turns: List<AgentTurnSummary>,
    /** Every recorded tool result, in call order. */
    val toolResults: List<AgentToolResultSummary>,
    /** The agent's closing message (may be empty). */
    val finalOutput: String,
    /** Whether the agent saw de-identified sources. */
    val deidentified: Boolean,
    /**
     * The witness this run stored (live Adversary runs that found one) or examined (Detective runs, when a stored
     * witness of the case has the same probe), or null.
     */
    val witnessId: String?,
    /** A Detective run's accepted report, or null. */
    val report: AgentDetectiveReport? = null,
    /** A Foundry run's accepted variants, in lane order (empty for other agents). */
    val variants: List<AgentSubmittedVariant> = emptyList(),
    /** What a Foundry run was asked to build (null for other agents and recordings without it). */
    val foundrySeed: AgentFoundrySeed? = null,
)

/** A Foundry request as a run recorded it: the title, statement, schema, contract, variant count and return type. */
data class AgentFoundrySeed(
    val title: String,
    val statement: String,
    val schema: InputSchema,
    val contractSource: String,
    val count: Int,
    val returnType: KiteType?,
)

/** One Foundry variant `submit_variant` accepted as lane [lane]: its label, Kite source and the agent's rationale. */
data class AgentSubmittedVariant(
    val lane: Int,
    val label: String,
    val source: String,
    val rationale: String,
)

/** One verified fact of a Detective report: a VM [step], a source [line] (as the Bench shows it) and what was observed. */
data class AgentEvidenceItem(val step: Long, val line: Int, val claim: String)

/**
 * A Detective's accepted report: the faulty [lane], its [rootCauseLine], a [summary], the [evidence] and the
 * [suggestedFix]. Every line is numbered as the Bench and Replay show the lane's source (directives removed).
 */
data class AgentDetectiveReport(
    val lane: Int,
    val rootCauseLine: Int,
    val summary: String,
    val evidence: List<AgentEvidenceItem>,
    val suggestedFix: String,
)

/** Model turn [index] (1-based): its text, if any, and the tools it called. */
data class AgentTurnSummary(
    val index: Int,
    val text: String?,
    val toolCalls: List<AgentToolCallSummary>,
)

/** One tool call a model turn asked for, with a short preview of its arguments. */
data class AgentToolCallSummary(
    val tool: String,
    val argsPreview: String,
)

/** Tool call [ordinal] (1-based) and a short preview of what it returned. */
data class AgentToolResultSummary(
    val ordinal: Int,
    val tool: String,
    val preview: String,
)
