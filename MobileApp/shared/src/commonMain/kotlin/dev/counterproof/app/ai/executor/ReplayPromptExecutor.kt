package dev.counterproof.app.ai.executor

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.streaming.StreamFrame
import dev.counterproof.app.ai.workspace.AgentWorkspace
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Feeds a [recording]'s model turns back, in order, through the same Koog strategy (blueprint Section 6.2) while every
 * tool runs live. The model argument is ignored. Each turn waits [paceMs] so the run is watchable (0 in tests).
 */
class ReplayPromptExecutor(
    private val recording: AgentRecording,
    private val workspace: AgentWorkspace,
    private val paceMs: Long = DEFAULT_PACE_MS,
) : PromptExecutor() {
    private var cursor = 0

    /** Turns handed out so far. */
    val turnsServed: Int get() = cursor

    override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant {
        val turn = recording.turns.getOrNull(cursor)
            ?: throw IllegalStateException("Recording exhausted after ${recording.turns.size} turns")
        cursor++
        if (paceMs > 0) delay(paceMs)
        workspace.emitTurn(cursor, turn.text)
        return AssistantCodec.decode(turn)
    }

    override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Flow<StreamFrame> = flow { throw UnsupportedOperationException("Streaming is not recorded") }

    override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult = throw UnsupportedOperationException("Moderation is not used")

    override fun close() = Unit

    companion object {
        const val DEFAULT_PACE_MS = 350L
    }
}
