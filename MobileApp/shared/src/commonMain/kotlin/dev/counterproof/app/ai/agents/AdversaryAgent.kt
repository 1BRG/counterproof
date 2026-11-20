package dev.counterproof.app.ai.agents

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import dev.counterproof.app.ai.tools.adversaryTools
import dev.counterproof.app.ai.workspace.AgentBudget
import dev.counterproof.app.ai.workspace.AgentWorkspace

/**
 * The Adversary (blueprint Section 6.2): a real Koog [GraphAIAgent] whose only abilities are the six tools of
 * [adversaryTools], driven by [toolLoopStrategy] and done once `submit_witness` accepted a witness. The same agent runs
 * live (over a recording executor) and in replay (over the recorded turns).
 *
 * Koog's own iteration cap is set generously ([maxIterations]) so the [AgentBudget] always ends a run first.
 */
object AdversaryAgent {
    const val NAME = "adversary"
    const val INPUT = "Find a witness for this case."

    fun build(executor: PromptExecutor, model: LLModel, ws: AgentWorkspace): GraphAIAgent<String, String> = AIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt(NAME) { system(Prompts.adversary(ws.budget.maxToolCalls)) },
            model = model,
            maxAgentIterations = maxIterations(ws.budget),
        ),
        strategy = toolLoopStrategy(NAME, ws, isDone = { ws.acceptedWitness != null }, nudge = Prompts.ADVERSARY_NUDGE),
        toolRegistry = adversaryTools(ws),
        installFeatures = nodeEvents(ws),
    )

    /** Koog's node-iteration cap: about four nodes per model call, plus slack for the nudges and the finish. */
    fun maxIterations(budget: AgentBudget): Int = budget.maxLlmCalls * 4 + 20
}
