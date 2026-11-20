package dev.counterproof.app.ai.agents

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import dev.counterproof.app.ai.tools.detectiveTools
import dev.counterproof.app.ai.workspace.AgentWorkspace

/**
 * The Detective (blueprint Section 6.2): a real Koog [GraphAIAgent] that explains a witness split from the forensic
 * recording in [AgentWorkspace.forensic], with the seven tools of [detectiveTools], driven by [toolLoopStrategy] and done
 * once `submit_report` accepted a mechanically verified report. Runs live and in replay like the Adversary.
 */
object DetectiveAgent {
    const val NAME = "detective"
    const val INPUT = "Explain the root cause of this witness split with verified trace evidence."

    fun build(executor: PromptExecutor, model: LLModel, ws: AgentWorkspace): GraphAIAgent<String, String> = AIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt(NAME) { system(Prompts.detective()) },
            model = model,
            maxAgentIterations = AdversaryAgent.maxIterations(ws.budget),
        ),
        strategy = toolLoopStrategy(NAME, ws, isDone = { ws.report != null }, nudge = Prompts.DETECTIVE_NUDGE),
        toolRegistry = detectiveTools(ws),
        installFeatures = nodeEvents(ws),
    )
}
