package dev.counterproof.app.ai.executor

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.streaming.StreamFrame
import dev.counterproof.app.ai.workspace.AgentWorkspace
import kotlinx.coroutines.flow.Flow

/**
 * Wraps a live executor (blueprint Section 6.2): every model call is counted against the workspace budget first
 * ([dev.counterproof.app.ai.workspace.AgentBudgetExceeded] once spent) and its reply recorded as a [RecordedTurn].
 * Streaming and moderation pass straight through; the agents never use them.
 */
class RecordingPromptExecutor(
    private val delegate: PromptExecutor,
    private val workspace: AgentWorkspace,
) : PromptExecutor() {
    override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant {
        workspace.budget.useLlmCall()
        return delegate.execute(prompt, model, tools).also { workspace.recordTurn(it) }
    }

    override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Flow<StreamFrame> = delegate.executeStreaming(prompt, model, tools)

    override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult = delegate.moderate(prompt, model)

    override fun close() = delegate.close()
}
