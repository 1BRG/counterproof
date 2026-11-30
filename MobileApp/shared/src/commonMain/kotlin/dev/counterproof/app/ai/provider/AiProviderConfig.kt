package dev.counterproof.app.ai.provider

import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings

/**
 * What the Lab can run an agent against (blueprint Section 6.2). [ReplayOnly] means no live model is configured:
 * agents replay bundled or stored recordings. A config is built from [AiSettings] with [toProviderConfig] and is the
 * only place an API key travels on its way into [ExecutorFactory]; no [toString] here ever prints one.
 */
sealed interface AiProviderConfig {
    /**
     * The provider id stored with runs and recordings: `openai`, `anthropic`, `google`, `openrouter`, `ollama`, `demo`,
     * `replay`.
     */
    val providerId: String

    /** The model id sent to the provider; empty for [ReplayOnly]. */
    val modelId: String

    data object ReplayOnly : AiProviderConfig {
        override val providerId: String = REPLAY_PROVIDER_ID
        override val modelId: String = ""
    }

    /** A cloud provider ([AiProviderKind.isCloud]) with its API key. */
    class Cloud(val kind: AiProviderKind, val apiKey: String, override val modelId: String) : AiProviderConfig {
        init {
            require(kind.isCloud) { "Not a cloud provider: ${kind.id}" }
        }

        override val providerId: String get() = kind.id

        override fun equals(other: Any?): Boolean = other is Cloud && other.kind == kind && other.apiKey == apiKey && other.modelId == modelId

        override fun hashCode(): Int = (kind.hashCode() * 31 + apiKey.hashCode()) * 31 + modelId.hashCode()

        override fun toString(): String = "Cloud(kind=${kind.id}, model=$modelId, key=${if (apiKey.isBlank()) "none" else "set"})"
    }

    /**
     * The contest demo server: a rate-limited proxy that speaks the Gemini `generateContent` API and relays to Google
     * with a server-held key and a forced model. [clientToken] is a shared demo token sent where a Gemini key would go;
     * it is not secret in the way a user's key is, but it is still kept out of [toString], logs and failure messages.
     */
    data class DemoProxy(
        val baseUrl: String = DEFAULT_URL,
        val clientToken: String = DEFAULT_TOKEN,
        override val modelId: String = DEFAULT_MODEL,
    ) : AiProviderConfig {
        override val providerId: String get() = AiProviderKind.DEMO.id

        override fun toString(): String = "DemoProxy(baseUrl=$baseUrl, model=$modelId, token=${if (clientToken.isBlank()) "none" else "set"})"

        companion object {
            /** No trailing slash: Koog's Ktor client appends one before joining `v1beta/models/...`. */
            const val DEFAULT_URL = "https://counterproof-contest-demo.counterproof-app.workers.dev"
            const val DEFAULT_TOKEN = "counterproof-kmp-contest-2026"

            /** The model the proxy forces upstream, whatever the client asks for. */
            const val DEFAULT_MODEL = "gemini-4-hydrogen"
        }
    }

    /** A local Ollama server (desktop only). */
    data class Ollama(val baseUrl: String, override val modelId: String) : AiProviderConfig {
        override val providerId: String get() = AiProviderKind.OLLAMA.id
    }

    companion object {
        const val REPLAY_PROVIDER_ID = "replay"
    }
}

/**
 * The executor config for these settings. [AiProviderKind.DEMO] always maps to the default [AiProviderConfig.DemoProxy]
 * (the proxy forces its own model, so the model field is ignored). Falls back to [AiProviderConfig.ReplayOnly] when no
 * provider is chosen, when
 * the chosen cloud provider has no key, or when Ollama is chosen on a device that is not a desktop. A blank model id
 * selects the provider's default ([ModelCatalog.defaultModelId]).
 */
fun AiSettings.toProviderConfig(isDesktop: Boolean): AiProviderConfig {
    val model = model.trim()
    return when {
        provider == AiProviderKind.NONE -> AiProviderConfig.ReplayOnly

        provider == AiProviderKind.DEMO -> AiProviderConfig.DemoProxy()

        provider == AiProviderKind.OLLAMA -> if (isDesktop) {
            AiProviderConfig.Ollama(
                baseUrl = normalizeBaseUrl(baseUrl).ifEmpty { AiSettings.DEFAULT_OLLAMA_URL },
                modelId = model.ifEmpty { ModelCatalog.defaultModelId(AiProviderKind.OLLAMA) },
            )
        } else {
            AiProviderConfig.ReplayOnly
        }

        else -> {
            val key = keyFor(provider).trim()
            if (key.isEmpty()) {
                AiProviderConfig.ReplayOnly
            } else {
                AiProviderConfig.Cloud(provider, key, model.ifEmpty { ModelCatalog.defaultModelId(provider) })
            }
        }
    }
}

/** [url] trimmed, without trailing slashes; `http://` is added when no scheme is given. */
fun normalizeBaseUrl(url: String): String {
    val trimmed = url.trim().trimEnd('/')
    if (trimmed.isEmpty()) return ""
    return if (trimmed.contains("://")) trimmed else "http://$trimmed"
}
