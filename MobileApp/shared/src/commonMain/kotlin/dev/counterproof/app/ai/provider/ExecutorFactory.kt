package dev.counterproof.app.ai.provider

import ai.koog.http.client.KoogHttpClient
import ai.koog.http.client.ktor.KtorKoogHttpClient
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.executor.clients.anthropic.AnthropicLLMClient
import ai.koog.prompt.executor.clients.google.GoogleClientSettings
import ai.koog.prompt.executor.clients.google.GoogleLLMClient
import ai.koog.prompt.executor.clients.openai.OpenAILLMClient
import ai.koog.prompt.executor.clients.openrouter.OpenRouterLLMClient
import ai.koog.prompt.executor.llms.MultiLLMPromptExecutor
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.ollama.client.OllamaClient
import ai.koog.prompt.llm.LLModel
import dev.counterproof.app.domain.model.AiProviderKind

/** A live executor and the model to ask. Never printed with its key: Koog's clients do not expose it. */
class LiveModel(val executor: PromptExecutor, val model: LLModel) {
    override fun toString(): String = "LiveModel(provider=${model.provider.id}, model=${model.id})"
}

/**
 * Builds Koog executors for a provider config (blueprint Section 6.2). Koog 1.3.0's `koog-agents` has no
 * `simple*Executor` helpers (they live in `prompt-executor-llms-all`), so each executor is a [MultiLLMPromptExecutor]
 * over one client. Ollama gets its base URL through [OllamaClient]'s `baseUrl` parameter.
 *
 * Every client gets Koog's Ktor HTTP factory explicitly: Koog otherwise finds it through service loading, and the
 * Android artifact of `http-client-ktor` ships no service registration, so the lookup fails on Android.
 *
 * This is the only class an API key reaches after [dev.counterproof.app.data.repository.SettingsRepository]. [create] is
 * open so tests can hand the agent runner a scripted executor without touching the network.
 */
open class ExecutorFactory {
    /** Null means no live provider is configured; the caller falls back to replay. */
    open fun create(config: AiProviderConfig): LiveModel? {
        val client: LLMClient = when (config) {
            AiProviderConfig.ReplayOnly -> return null

            is AiProviderConfig.Ollama -> OllamaClient(httpClientFactory = httpFactory(), baseUrl = config.baseUrl)

            // The proxy speaks the Gemini API; the demo token rides where a Gemini key would (`?key=`).
            is AiProviderConfig.DemoProxy -> GoogleLLMClient(
                apiKey = config.clientToken,
                settings = GoogleClientSettings(baseUrl = config.baseUrl),
                httpClientFactory = httpFactory(),
            )

            is AiProviderConfig.Cloud -> when (config.kind) {
                AiProviderKind.OPENAI -> OpenAILLMClient(apiKey = config.apiKey, httpClientFactory = httpFactory())
                AiProviderKind.ANTHROPIC -> AnthropicLLMClient(apiKey = config.apiKey, httpClientFactory = httpFactory())
                AiProviderKind.GOOGLE -> GoogleLLMClient(apiKey = config.apiKey, httpClientFactory = httpFactory())
                AiProviderKind.OPENROUTER -> OpenRouterLLMClient(apiKey = config.apiKey, httpClientFactory = httpFactory())
                AiProviderKind.NONE, AiProviderKind.DEMO, AiProviderKind.OLLAMA -> return null
            }
        }
        return LiveModel(MultiLLMPromptExecutor(client), ModelCatalog.resolve(config))
    }

    /** A fresh Ktor-backed factory per client, so closing one executor closes only its own HTTP client. */
    private fun httpFactory(): KoogHttpClient.Factory = KtorKoogHttpClient.Factory()
}
