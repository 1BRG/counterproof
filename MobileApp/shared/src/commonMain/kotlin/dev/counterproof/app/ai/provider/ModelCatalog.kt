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
 * curated list Settings offers as suggestions, and [resolve], which maps an id to an [LLModel].
 *
 * The cloud lists are the models active in November 2026, built by [cloudModel] rather than taken from Koog 1.3.0's
 * constants: those name `claude-sonnet-4-5` (shut down 30 November 2026) and the `gemini-2.5-*` family (retired or
 * rerouted 1 December 2026). Koog's constants stay only as [legacy] lookups, so ids stored in older settings or
 * recordings still resolve to the model they were made with. Ollama keeps Koog's own constants.
 *
 * Every cloud model built here follows two capability rules, so Koog never sends a parameter the model rejects:
 * Anthropic models omit [LLMCapability.ToolChoice] (Claude 5.5 rejects a forced `tool_choice` with adaptive thinking on),
 * and Anthropic and OpenAI models omit [LLMCapability.Temperature] (adaptive-thinking and reasoning models reject it).
 */
object ModelCatalog {
    /** Context window assumed for a custom cloud model id. */
    const val CUSTOM_CLOUD_CONTEXT: Long = 128_000L

    /** Context window assumed for a custom Ollama model (a conservative local default). */
    const val CUSTOM_OLLAMA_CONTEXT: Long = 32_768L

    const val GOOGLE_CONTEXT: Long = 1_000_000L
    const val ANTHROPIC_CONTEXT: Long = 1_000_000L
    const val OPENAI_CONTEXT: Long = 1_050_000L
    const val OPENROUTER_CONTEXT: Long = 1_000_000L

    /** Used in replay, where the executor ignores the model. Lazy, so the string queries never initialise Koog. */
    val REPLAY_MODEL: LLModel by lazy {
        LLModel(
            provider = LLMProvider.Ollama,
            id = "replay",
            capabilities = listOf(LLMCapability.Completion, LLMCapability.Tools),
        )
    }

    /** Curated cloud ids, the default first (November 2026). */
    private val cloudIds: Map<AiProviderKind, List<String>> = mapOf(
        AiProviderKind.GOOGLE to listOf("gemini-3.8-flash", "gemini-4-hydrogen", "gemini-4-neon", "gemini-3.5-flash-lite"),
        AiProviderKind.ANTHROPIC to listOf("claude-sonnet-5-5", "claude-haiku-5-5", "claude-opus-5-5", "claude-fable-5-2"),
        AiProviderKind.OPENAI to listOf("gpt-6.2-sol", "gpt-6-luna", "gpt-6.1-terra", "gpt-6.2-astra"),
        AiProviderKind.OPENROUTER to listOf(
            "anthropic/claude-sonnet-5.5",
            "google/gemini-3.8-flash",
            "google/gemini-4-argon",
            "openai/gpt-6.2-sol",
            "openai/gpt-6-luna",
        ),
    )

    /**
     * The curated ids of every provider as plain strings: [defaultModelId] and [suggestions] read only this, so Settings
     * never initialises a Koog class (presentation reaches Koog only through `RunAgentUseCase`). The Ollama ids are those
     * of Koog's constants in [curated], in the same order (pinned by `ModelCatalogAndProviderTest`).
     */
    private val curatedIds: Map<AiProviderKind, List<String>> = cloudIds + mapOf(
        AiProviderKind.DEMO to listOf(AiProviderConfig.DemoProxy.DEFAULT_MODEL),
        AiProviderKind.OLLAMA to listOf("llama3.2:latest", "llama3.2:3b", "qwen2.5-coder:32b"),
    )

    private val curated: Map<AiProviderKind, List<LLModel>> by lazy {
        cloudIds.mapValues { (kind, ids) -> ids.map { cloudModel(kind, it, contextOf(kind)) } } + mapOf(
            AiProviderKind.OLLAMA to listOf(
                OllamaModels.Meta.LLAMA_3_2,
                OllamaModels.Meta.LLAMA_3_2_3B,
                OllamaModels.Alibaba.QWEN_CODER_2_5_32B,
            ),
        )
    }

    /** Koog 1.3.0's own constants for ids that older settings or recordings may still name; never suggested. */
    private val legacy: Map<AiProviderKind, List<LLModel>> by lazy {
        mapOf(
            AiProviderKind.OPENAI to listOf(
                OpenAIModels.Chat.GPT4o,
                OpenAIModels.Chat.GPT4_1,
                OpenAIModels.Chat.GPT4_1Mini,
                OpenAIModels.Chat.GPT5Mini,
                OpenAIModels.Chat.GPT5,
            ),
            AiProviderKind.ANTHROPIC to listOf(AnthropicModels.Sonnet_4_5, AnthropicModels.Haiku_4_5, AnthropicModels.Opus_4_5),
            AiProviderKind.GOOGLE to listOf(GoogleModels.Gemini2_5Pro, GoogleModels.Gemini2_5Flash, GoogleModels.Gemini2_5FlashLite),
            AiProviderKind.OPENROUTER to listOf(
                OpenRouterModels.Claude4_5Sonnet,
                OpenRouterModels.GPT4o,
                OpenRouterModels.Gemini2_5Pro,
                OpenRouterModels.DeepSeekV30324,
            ),
        )
    }

    /** The model used when Settings leaves the model blank; empty for [AiProviderKind.NONE]. */
    fun defaultModelId(kind: AiProviderKind): String = curatedIds[kind]?.firstOrNull().orEmpty()

    /** Suggested model ids for [kind], the default first; empty for [AiProviderKind.NONE]. Never touches Koog. */
    fun suggestions(kind: AiProviderKind): List<String> = curatedIds[kind].orEmpty()

    /**
     * The Koog provider behind [kind]; null for [AiProviderKind.NONE]. Always reached through `LLMProvider.<Name>`:
     * touching a provider object such as `OllamaLLMProvider` before `LLMProvider` itself is initialised leaves Koog's
     * `LLMProvider.Ollama` null and breaks its own model constants (a class-initialisation cycle in Koog 1.3.0).
     */
    fun providerOf(kind: AiProviderKind): LLMProvider? = when (kind) {
        AiProviderKind.NONE -> null
        AiProviderKind.DEMO -> LLMProvider.Google
        AiProviderKind.OPENAI -> LLMProvider.OpenAI
        AiProviderKind.ANTHROPIC -> LLMProvider.Anthropic
        AiProviderKind.GOOGLE -> LLMProvider.Google
        AiProviderKind.OPENROUTER -> LLMProvider.OpenRouter
        AiProviderKind.OLLAMA -> LLMProvider.Ollama
    }

    /**
     * The [LLModel] for [config]: a curated model, else Koog's legacy constant for that id, else a custom model with
     * completion and tool-calling capability (agents only work through tools). [AiProviderConfig.ReplayOnly] gets
     * [REPLAY_MODEL].
     */
    fun resolve(config: AiProviderConfig): LLModel = when (config) {
        AiProviderConfig.ReplayOnly -> REPLAY_MODEL
        is AiProviderConfig.Cloud -> resolve(config.kind, config.modelId)
        is AiProviderConfig.Ollama -> resolve(AiProviderKind.OLLAMA, config.modelId)
        is AiProviderConfig.DemoProxy -> resolve(AiProviderKind.GOOGLE, config.modelId)
    }

    /** [modelId] for [kind]; a blank id resolves to the provider default. The demo proxy speaks Gemini: Google models. */
    fun resolve(kind: AiProviderKind, modelId: String): LLModel {
        if (kind == AiProviderKind.NONE) return REPLAY_MODEL
        if (kind == AiProviderKind.DEMO) return resolve(AiProviderKind.GOOGLE, modelId.trim().ifEmpty { defaultModelId(AiProviderKind.DEMO) })
        val id = modelId.trim().ifEmpty { defaultModelId(kind) }
        return curated[kind].orEmpty().firstOrNull { it.id == id }
            ?: legacy[kind].orEmpty().firstOrNull { it.id == id }
            ?: custom(kind, id)
    }

    /**
     * A tool-calling cloud model for [kind] under the capability rules above: completion and tools always; tool choice
     * except for Anthropic; temperature except for Anthropic and OpenAI; the chat-completions endpoint for the
     * OpenAI-compatible clients (OpenAI, OpenRouter), which Koog's OpenAI client requires.
     */
    fun cloudModel(kind: AiProviderKind, id: String, contextLength: Long = CUSTOM_CLOUD_CONTEXT): LLModel {
        require(kind.isCloud) { "Not a cloud provider: ${kind.id}" }
        val capabilities = buildList {
            add(LLMCapability.Completion)
            add(LLMCapability.Tools)
            if (kind != AiProviderKind.ANTHROPIC) add(LLMCapability.ToolChoice)
            if (kind != AiProviderKind.ANTHROPIC && kind != AiProviderKind.OPENAI) add(LLMCapability.Temperature)
            if (kind == AiProviderKind.OPENAI || kind == AiProviderKind.OPENROUTER) add(LLMCapability.OpenAIEndpoint.Completions)
        }
        return LLModel(provider = requireNotNull(providerOf(kind)), id = id, capabilities = capabilities, contextLength = contextLength)
    }

    private fun contextOf(kind: AiProviderKind): Long = when (kind) {
        AiProviderKind.GOOGLE -> GOOGLE_CONTEXT
        AiProviderKind.ANTHROPIC -> ANTHROPIC_CONTEXT
        AiProviderKind.OPENAI -> OPENAI_CONTEXT
        AiProviderKind.OPENROUTER -> OPENROUTER_CONTEXT
        else -> CUSTOM_CLOUD_CONTEXT
    }

    private fun custom(kind: AiProviderKind, id: String): LLModel = if (kind == AiProviderKind.OLLAMA) {
        LLModel(
            provider = LLMProvider.Ollama,
            id = id,
            capabilities = listOf(LLMCapability.Completion, LLMCapability.Tools, LLMCapability.ToolChoice, LLMCapability.Temperature),
            contextLength = CUSTOM_OLLAMA_CONTEXT,
        )
    } else {
        cloudModel(kind, id)
    }
}
