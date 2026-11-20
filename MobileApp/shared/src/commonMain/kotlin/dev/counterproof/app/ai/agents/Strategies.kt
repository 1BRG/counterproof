package dev.counterproof.app.ai.agents

import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.entity.AIAgentGraphStrategy
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResults
import ai.koog.agents.core.dsl.extension.onTextMessage
import ai.koog.agents.core.dsl.extension.onToolCalls
import ai.koog.agents.features.eventHandler.feature.handleEvents
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import dev.counterproof.app.ai.workspace.AgentWorkspace

/** The five-node graph the run screen draws: the four strategy nodes in drawing order (start and finish implicit). */
val STRATEGY_NODES: List<String> = listOf(
    AgentEvent.NODE_ASK_MODEL,
    AgentEvent.NODE_RUN_TOOLS,
    AgentEvent.NODE_RETURN_RESULTS,
    AgentEvent.NODE_NUDGE,
)

/**
 * The one graph all three agents share (blueprint Section 6.2): ask the model, run its tool calls, return the results,
 * repeat. A plain-text answer ends the run only once [isDone] (the agent has an accepted submission) or the nudges are
 * spent; otherwise the [nudge] text is sent and the model is asked again, at most `budget.maxNudges` times.
 *
 * Koog 1.3.0 detail: `onTextMessage { condition }` only filters which text parts are joined; it never blocks the edge.
 * The finish / nudge choice is therefore an explicit `onCondition` after `onTextMessage { true }`. Edges resolve in
 * declaration order, so a reply with tool calls always runs them first. A reply with neither text nor tool calls (only
 * reasoning parts) takes the same finish / nudge choice through the last two edges, so the graph never stalls.
 */
fun toolLoopStrategy(name: String, ws: AgentWorkspace, isDone: () -> Boolean, nudge: String): AIAgentGraphStrategy<String, String> = strategy(name) {
    val askModel by nodeLLMRequest()
    val runTools by nodeExecuteTools()
    val returnResults by nodeLLMSendToolResults()
    val nudgeModel by node<String, String>(AgentEvent.NODE_NUDGE) { _ ->
        ws.budget.useNudge()
        nudge
    }

    fun finished(): Boolean = isDone() || ws.budget.nudgesLeft == 0

    edge(nodeStart forwardTo askModel)
    edge(askModel forwardTo runTools onToolCalls { true })
    edge(runTools forwardTo returnResults)
    edge(returnResults forwardTo runTools onToolCalls { true })

    edge(askModel forwardTo nodeFinish onTextMessage { true } onCondition { finished() })
    edge(askModel forwardTo nudgeModel onTextMessage { true } onCondition { !finished() })
    edge(returnResults forwardTo nodeFinish onTextMessage { true } onCondition { finished() })
    edge(returnResults forwardTo nudgeModel onTextMessage { true } onCondition { !finished() })
    edge(nudgeModel forwardTo askModel)

    edge(askModel forwardTo nodeFinish onCondition { finished() } transformed { it.textOrEmpty() })
    edge(askModel forwardTo nudgeModel transformed { it.textOrEmpty() })
    edge(returnResults forwardTo nodeFinish onCondition { finished() } transformed { it.textOrEmpty() })
    edge(returnResults forwardTo nudgeModel transformed { it.textOrEmpty() })
}

/**
 * Installs Koog's event handler so every strategy node the agent enters is reported to [ws] as
 * [AgentEvent.NodeEntered], in execution order. Koog's own start and finish nodes are not reported.
 */
fun nodeEvents(ws: AgentWorkspace): GraphAIAgent.FeatureContext.() -> Unit = {
    handleEvents {
        onNodeExecutionStarting { context ->
            val node = context.node.name
            if (node in STRATEGY_NODES) ws.emitEvent(AgentEvent.NodeEntered(node))
        }
    }
}

private fun Message.Assistant.textOrEmpty(): String = parts.filterIsInstance<MessagePart.Text>().joinToString("\n") { it.text }
