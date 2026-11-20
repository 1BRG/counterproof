package dev.counterproof.app.ai.agents

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import dev.counterproof.app.ai.tools.ToolJson
import dev.counterproof.app.ai.tools.foundryTools
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.engine.casefile.CaseManifest
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneManifest
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.probe.InputSchema

/**
 * The Foundry (blueprint Section 6.2): a real Koog [GraphAIAgent] that writes [AgentWorkspace.requestedVariants]
 * distinct `solve` implementations for a statement and contract, starting from a draft with no lanes. Its five tools
 * are [foundryTools]; each accepted `submit_variant` adds a lane, and the run is done once enough are in. Runs live and
 * in replay like the other agents.
 */
object FoundryAgent {
    const val NAME = "foundry"

    /** The id of every Foundry draft (and of the runs that build one). */
    const val DRAFT_CASE_ID = "foundry-draft"

    /** The family of Foundry cases: variants of one under-specified statement. */
    const val FAMILY = "spec-ambiguity"

    /** The string passed to `agent.run`. */
    fun input(count: Int): String = "Write $count distinct Kite implementations of solve and submit each with submit_variant."

    /**
     * The system prompt: blueprint 6.2's Foundry prompt verbatim for variant 1, followed by the persona of every requested
     * variant so the model knows the whole schedule up front.
     */
    fun systemPrompt(statement: String, signature: String, count: Int): String = buildString {
        append(Prompts.foundry(statement, signature, count, k = 1, persona = Prompts.foundryPersona(1)))
        append("\nPersonas, in order:")
        for (k in 1..count) append("\nVariant $k: ${Prompts.foundryPersona(k)}")
    }

    fun build(executor: PromptExecutor, model: LLModel, ws: AgentWorkspace): GraphAIAgent<String, String> {
        val count = ws.requestedVariants
        return AIAgent(
            promptExecutor = executor,
            agentConfig = AIAgentConfig(
                prompt = prompt(NAME) { system(systemPrompt(ws.case.manifest.statement, ToolJson.expectedSignature(ws), count)) },
                model = model,
                maxAgentIterations = AdversaryAgent.maxIterations(ws.budget),
            ),
            strategy = toolLoopStrategy(NAME, ws, isDone = { ws.variants.size >= count }, nudge = Prompts.FOUNDRY_NUDGE),
            toolRegistry = foundryTools(ws),
            installFeatures = nodeEvents(ws),
        )
    }

    /**
     * A Foundry Arbitrate spec: [lanes] as `(label, source)` `VARIANT` lanes (`lane_<i>.kite`, unsealed) over [schema]
     * and [contractSource]. With no lanes it is the draft the agent starts from (compile it with
     * `BenchEngine.compileFoundryDraft`); with two or more it is a case `BenchEngine.compile` admits.
     */
    fun draftSpec(
        title: String,
        statement: String,
        schema: InputSchema,
        contractSource: String,
        lanes: List<Pair<String, String>> = emptyList(),
        id: String = DRAFT_CASE_ID,
        resilience: Double = DEFAULT_RESILIENCE,
    ): CaseSpec = CaseSpec(
        manifest = CaseManifest(
            id = id,
            title = title,
            claim = ClaimKind.ARBITRATE,
            family = FAMILY,
            tags = listOf(NAME),
            statement = statement,
            schema = schema,
            lanes = lanes.mapIndexed { i, (label, _) -> LaneManifest(file = "lane_$i.kite", label = label, role = LaneRole.VARIANT, sealed = false) },
            resilience = resilience,
        ),
        contractSource = contractSource,
        laneSources = lanes.map { it.second },
    )

    const val DEFAULT_RESILIENCE = 1500.0
}
