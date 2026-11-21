package dev.counterproof.app.fixtures

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.streaming.StreamFrame
import dev.counterproof.app.ai.provider.AiProviderConfig
import dev.counterproof.app.ai.provider.ExecutorFactory
import dev.counterproof.app.ai.provider.LiveModel
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.data.source.local.dao.AgentRunDao
import dev.counterproof.app.data.source.local.entity.AgentRunEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** `agent_runs` in memory, newest first like the Room DAO. */
class InMemoryAgentRunDao : AgentRunDao {
    val rows = MutableStateFlow<Map<String, AgentRunEntity>>(emptyMap())

    override suspend fun upsert(entity: AgentRunEntity) = rows.update { it + (entity.id to entity) }

    override suspend fun getById(id: String): AgentRunEntity? = rows.value[id]

    override fun observeAll(): Flow<List<AgentRunEntity>> = rows.map { m -> m.values.sortedWith(compareByDescending<AgentRunEntity> { it.startedAt }.thenBy { it.id }) }

    override fun observeByCase(caseId: String): Flow<List<AgentRunEntity>> = observeAll().map { all -> all.filter { it.caseId == caseId } }

    override suspend fun countBundled(): Int = rows.value.values.count { it.bundled }
}

/**
 * A provider stand-in: answers from a script, or fails with [failure]; counts closes. At call [gateAt] (0-based) it
 * completes [gateReached] and waits until cancelled, so a test can act while a live run is mid-flight.
 */
class ScriptedExecutor(private val turns: List<Message.Assistant>, private val failure: Exception? = null, private val gateAt: Int? = null) : PromptExecutor() {
    var calls = 0
        private set
    var closed = 0
        private set
    val gateReached = CompletableDeferred<Unit>()

    override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant {
        failure?.let { throw it }
        if (calls == gateAt) {
            gateReached.complete(Unit)
            awaitCancellation()
        }
        return turns.getOrNull(calls++) ?: error("The script has no turn $calls")
    }

    override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Flow<StreamFrame> = emptyFlow()

    override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult = ModerationResult(false, emptyMap())

    override fun close() {
        closed++
    }
}

/** An [ExecutorFactory] whose live executors play [script] (zero network); ReplayOnly still yields no executor. */
class ScriptedFactory(var script: List<Message.Assistant> = emptyList(), var failure: Exception? = null, var gateAt: Int? = null) : ExecutorFactory() {
    val created = mutableListOf<ScriptedExecutor>()
    val configs = mutableListOf<AiProviderConfig>()

    override fun create(config: AiProviderConfig): LiveModel? {
        if (config is AiProviderConfig.ReplayOnly) return null
        configs += config
        return LiveModel(ScriptedExecutor(script, failure, gateAt).also { created += it }, ModelCatalog.resolve(config))
    }
}
