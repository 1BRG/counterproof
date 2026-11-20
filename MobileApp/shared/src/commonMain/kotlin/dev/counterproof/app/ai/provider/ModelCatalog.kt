package dev.counterproof.app.ai.provider

import ai.koog.prompt.executor.clients.anthropic.AnthropicModels
import ai.koog.prompt.executor.clients.google.GoogleModels
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.clients.openrouter.OpenRouterModels
import ai.koog.prompt.executor.ollama.client.OllamaModels
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import dev.counterproof.app.domain.model.AiProviderKind

/**
 * Model ids per provider (blueprint Section 6.2): the default the Lab uses when Settings leaves the model blank, a short
 * curated list Settings offers as suggestions, and [resolve], which maps an id to Koog's own [LLModel] constant or
 * builds a tool-calling [LLModel] for any other id.
 */
object ModelCatalog {
    /** Context window assumed for a custom cloud model id. */
    const val CUSTOM_CLOUD_CONTEXT: Long = 128_000L

    /** Context window assumed for a custom Ollama model (a conservative local default). */
    const val CUSTOM_OLLAMA_CONTEXT: Long = 32_768L

    /** Used in replay, where the executor ignores the model. */
    val REPLAY_MODEL: LLModel = LLModel(
        provider = LLMProvider.Ollama,
        id = "replay",
        capabilities = listOf(LLMCapability.Completion, LLMCapability.Tools),
    )

    private val defaults: Map<AiProviderKind, LLModel> by lazy {
        mapOf(
            AiProviderKind.OPENAI to OpenAIModels.Chat.GPT4o,
            AiProviderKind.ANTHROPIC to AnthropicModels.Sonnet_4_5,
            AiProviderKind.GOOGLE to GoogleModels.Gemini2_5Pro,
            AiProviderKind.OPENROUTER to OpenRouterModels.Claude4_5Sonnet,
            AiProviderKind.OLLAMA to OllamaModels.Meta.LLAMA_3_2,
        )
    }

    private val curated: Map<AiProviderKind, List<LLModel>> by lazy {
        mapOf(
            AiProviderKind.OPENAI to listOf(
                OpenAIModels.Chat.GPT4o,
                OpenAIModels.Chat.GPT4_1,
                OpenAIModels.Chat.GPT4_1Mini,
                OpenAIModels.Chat.GPT5Mini,
                OpenAIModels.Chat.GPT5,
            ),
            AiProviderKind.ANTHROPIC to listOf(
                AnthropicModels.Sonnet_4_5,
                AnthropicModels.Haiku_4_5,
                AnthropicModels.Opus_4_5,
            ),
            AiProviderKind.GOOGLE to listOf(
                GoogleModels.Gemini2_5Pro,
                GoogleModels.Gemini2_5Flash,
                GoogleModels.Gemini2_5FlashLite,
            ),
            AiProviderKind.OPENROUTER to listOf(
                OpenRouterModels.Claude4_5Sonnet,
                OpenRouterModels.GPT4o,
                OpenRouterModels.Gemini2_5Pro,
                OpenRouterModels.DeepSeekV30324,
            ),
            AiProviderKind.OLLAMA to listOf(
                OllamaModels.Meta.LLAMA_3_2,
                OllamaModels.Meta.LLAMA_3_2_3B,
                OllamaModels.Alibaba.QWEN_CODER_2_5_32B,
            ),
        )
    }

    /** The model used when Settings leaves the model blank; empty for [AiProviderKind.NONE]. */
    fun defaultModelId(kind: AiProviderKind): String = defaults[kind]?.id.orEmpty()

    /** Suggested model ids for [kind], the default first; empty for [AiProviderKind.NONE]. */
    fun suggestions(kind: AiProviderKind): List<String> = curated[kind].orEmpty().map { it.id }

    /**
     * The Koog provider behind [kind]; null for [AiProviderKind.NONE]. Always reached through `LLMProvider.<Name>`:
     * touching a provider object such as `OllamaLLMProvider` before `LLMProvider` itself is initialised leaves Koog's
     * `LLMProvider.Ollama` null and breaks its own model constants (a class-initialisation cycle in Koog 1.3.0).
     */
    fun providerOf(kind: AiProviderKind): LLMProvider? = when (kind) {
        AiProviderKind.NONE -> null
        AiProviderKind.OPENAI -> LLMProvider.OpenAI
        AiProviderKind.ANTHROPIC -> LLMProvider.Anthropic
        AiProviderKind.GOOGLE -> LLMProvider.Google
        AiProviderKind.OPENROUTER -> LLMProvider.OpenRouter
        AiProviderKind.OLLAMA -> LLMProvider.Ollama
    }

    /**
     * The [LLModel] for [config]: Koog's constant when the id is a known one for that provider, otherwise a custom model
     * with completion and tool-calling capability (agents only work through tools). [AiProviderConfig.ReplayOnly] gets
     * [REPLAY_MODEL].
     */
    fun resolve(config: AiProviderConfig): LLModel = when (config) {
        AiProviderConfig.ReplayOnly -> REPLAY_MODEL
        is AiProviderConfig.Cloud -> resolve(config.kind, config.modelId)
        is AiProviderConfig.Ollama -> resolve(AiProviderKind.OLLAMA, config.modelId)
    }

    /** [modelId] for [kind]; a blank id resolves to the provider default. */
    fun resolve(kind: AiProviderKind, modelId: String): LLModel {
        if (kind == AiProviderKind.NONE) return REPLAY_MODEL
        val id = modelId.trim().ifEmpty { defaultModelId(kind) }
        val known = curated[kind].orEmpty() + listOfNotNull(defaults[kind])
        return known.firstOrNull { it.id == id } ?: custom(kind, id)
    }

    private fun custom(kind: AiProviderKind, id: String): LLModel {
        val provider = requireNotNull(providerOf(kind))
        val capabilities = buildList {
            add(LLMCapability.Completion)
            add(LLMCapability.Tools)
            add(LLMCapability.ToolChoice)
            add(LLMCapability.Temperature)
            if (kind == AiProviderKind.OPENAI) add(LLMCapability.OpenAIEndpoint.Completions)
        }
        return LLModel(
            provider = provider,
            id = id,
            capabilities = capabilities,
            contextLength = if (kind == AiProviderKind.OLLAMA) CUSTOM_OLLAMA_CONTEXT else CUSTOM_CLOUD_CONTEXT,
        )
    }
}
