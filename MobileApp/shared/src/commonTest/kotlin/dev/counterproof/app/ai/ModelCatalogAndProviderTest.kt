package dev.counterproof.app.ai

import ai.koog.prompt.executor.clients.anthropic.AnthropicModels
import ai.koog.prompt.executor.clients.google.GoogleModels
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.ollama.client.OllamaModels
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import dev.counterproof.app.ai.provider.AiProviderConfig
import dev.counterproof.app.ai.provider.ExecutorFactory
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.ai.provider.OllamaClientProbe
import dev.counterproof.app.ai.provider.normalizeBaseUrl
import dev.counterproof.app.ai.provider.toProviderConfig
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Provider configs from settings, the model catalog, the executor factory, and the Ollama connection test. */
class ModelCatalogAndProviderTest {
    private val key = "sk-secret-key-1234"

    /** A Ktor client over a [MockEngine] on the test's dispatcher (deterministic, no network), optionally with HttpTimeout. */
    private fun TestScope.mockClient(withTimeout: Boolean = false, handler: MockRequestHandler): HttpClient {
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler(handler)
            },
        )
        return HttpClient(engine) { if (withTimeout) install(HttpTimeout) }
    }

    @Test
    fun `settings without a usable provider fall back to replay`() {
        assertEquals(AiProviderConfig.ReplayOnly, AiSettings(provider = AiProviderKind.NONE).toProviderConfig(isDesktop = true))
        assertEquals(AiProviderConfig.ReplayOnly, AiSettings(provider = AiProviderKind.OPENAI).toProviderConfig(isDesktop = true))
        assertEquals(
            AiProviderConfig.ReplayOnly,
            AiSettings(provider = AiProviderKind.ANTHROPIC, keys = mapOf(AiProviderKind.ANTHROPIC to "   ")).toProviderConfig(isDesktop = false),
        )
        // A key for another provider does not count.
        assertEquals(
            AiProviderConfig.ReplayOnly,
            AiSettings(provider = AiProviderKind.GOOGLE, keys = mapOf(AiProviderKind.OPENAI to key)).toProviderConfig(isDesktop = true),
        )
        assertEquals(AiProviderConfig.ReplayOnly, AiSettings(provider = AiProviderKind.OLLAMA).toProviderConfig(isDesktop = false))
    }

    @Test
    fun `cloud and ollama configs carry the key, model and address`() {
        val cloud = AiSettings(provider = AiProviderKind.OPENAI, keys = mapOf(AiProviderKind.OPENAI to " $key "))
            .toProviderConfig(isDesktop = false)
        assertIs<AiProviderConfig.Cloud>(cloud)
        assertEquals(key, cloud.apiKey)
        assertEquals("gpt-6.2-sol", cloud.modelId)
        assertEquals("openai", cloud.providerId)

        val custom = AiSettings(provider = AiProviderKind.ANTHROPIC, model = "claude-custom", keys = mapOf(AiProviderKind.ANTHROPIC to key))
            .toProviderConfig(isDesktop = true)
        assertEquals(AiProviderConfig.Cloud(AiProviderKind.ANTHROPIC, key, "claude-custom"), custom)

        val ollama = AiSettings(provider = AiProviderKind.OLLAMA, baseUrl = "localhost:11434/").toProviderConfig(isDesktop = true)
        assertEquals(AiProviderConfig.Ollama("http://localhost:11434", OllamaModels.Meta.LLAMA_3_2.id), ollama)
    }

    @Test
    fun `the demo provider maps to the contest proxy, needs no key and never prints its token`() {
        // The stored model and any user keys are ignored: the proxy forces its own model and uses the shared token.
        val settings = AiSettings(provider = AiProviderKind.DEMO, model = "claude-custom", keys = mapOf(AiProviderKind.GOOGLE to key))
        for (isDesktop in listOf(true, false)) {
            val config = settings.toProviderConfig(isDesktop)
            assertIs<AiProviderConfig.DemoProxy>(config)
            assertEquals(AiProviderConfig.DemoProxy(), config)
            assertEquals("demo", config.providerId)
            assertEquals("gemini-4-hydrogen", config.modelId)
            assertEquals("https://counterproof-contest-demo.counterproof-app.workers.dev", config.baseUrl)
            assertEquals("counterproof-kmp-contest-2026", config.clientToken)
        }

        val config = AiProviderConfig.DemoProxy()
        assertFalse(config.clientToken in config.toString(), config.toString())
        assertTrue("token=set" in config.toString(), config.toString())
        assertEquals("DemoProxy(baseUrl=x, model=m, token=none)", AiProviderConfig.DemoProxy("x", "", "m").toString())
        assertFalse(AiProviderKind.DEMO.isCloud)
        assertFalse(AiProviderKind.DEMO in AiProviderKind.cloud)
        assertEquals(AiProviderKind.DEMO, AiProviderKind.fromId("demo"))
    }

    @Test
    fun `the demo proxy resolves to a tool-calling gemini model and builds a live executor`() {
        val model = ModelCatalog.resolve(AiProviderConfig.DemoProxy())
        assertEquals(LLMProvider.Google, model.provider)
        assertEquals("gemini-4-hydrogen", model.id)
        assertTrue(LLMCapability.Tools in model.capabilities.orEmpty())
        assertEquals(model, ModelCatalog.resolve(AiProviderKind.DEMO, ""))
        assertEquals(LLMProvider.Google, ModelCatalog.providerOf(AiProviderKind.DEMO))

        val live = assertNotNull(ExecutorFactory().create(AiProviderConfig.DemoProxy()))
        assertEquals("gemini-4-hydrogen", live.model.id)
        assertFalse(AiProviderConfig.DemoProxy.DEFAULT_TOKEN in live.toString(), live.toString())
        live.executor.close()
    }

    @Test
    fun `no config or settings string ever shows an api key`() {
        val settings = AiSettings(provider = AiProviderKind.OPENROUTER, keys = mapOf(AiProviderKind.OPENROUTER to key))
        val config = settings.toProviderConfig(isDesktop = true)

        assertFalse(key in config.toString(), config.toString())
        assertFalse(key in settings.toString(), settings.toString())
        val live = assertNotNull(ExecutorFactory().create(config))
        assertFalse(key in live.toString(), live.toString())
    }

    @Test
    fun `the catalog offers the models active in november 2026, default first`() {
        assertEquals(listOf("gemini-3.8-flash", "gemini-4-hydrogen", "gemini-4-neon", "gemini-3.5-flash-lite"), ModelCatalog.suggestions(AiProviderKind.GOOGLE))
        assertEquals(listOf("claude-sonnet-5-5", "claude-haiku-5-5", "claude-opus-5-5", "claude-fable-5-2"), ModelCatalog.suggestions(AiProviderKind.ANTHROPIC))
        assertEquals(listOf("gpt-6.2-sol", "gpt-6-luna", "gpt-6.1-terra", "gpt-6.2-astra"), ModelCatalog.suggestions(AiProviderKind.OPENAI))
        assertEquals(
            listOf("anthropic/claude-sonnet-5.5", "google/gemini-3.8-flash", "google/gemini-4-argon", "openai/gpt-6.2-sol", "openai/gpt-6-luna"),
            ModelCatalog.suggestions(AiProviderKind.OPENROUTER),
        )
        // Ollama keeps Koog's own local models.
        assertEquals(
            listOf(OllamaModels.Meta.LLAMA_3_2.id, OllamaModels.Meta.LLAMA_3_2_3B.id, OllamaModels.Alibaba.QWEN_CODER_2_5_32B.id),
            ModelCatalog.suggestions(AiProviderKind.OLLAMA),
        )

        assertEquals(1_000_000L, ModelCatalog.resolve(AiProviderKind.GOOGLE, "").contextLength)
        assertEquals(1_000_000L, ModelCatalog.resolve(AiProviderKind.ANTHROPIC, "claude-opus-5-5").contextLength)
        assertEquals(1_050_000L, ModelCatalog.resolve(AiProviderKind.OPENAI, "gpt-6-luna").contextLength)
        assertEquals(1_000_000L, ModelCatalog.resolve(AiProviderKind.OPENROUTER, "").contextLength)
        for (kind in AiProviderKind.cloud) {
            assertEquals(ModelCatalog.providerOf(kind), ModelCatalog.resolve(kind, "").provider, "$kind")
        }
    }

    @Test
    fun `anthropic omits tool choice and temperature, openai omits temperature, curated and custom alike`() {
        val anthropic = listOf(ModelCatalog.resolve(AiProviderKind.ANTHROPIC, ""), ModelCatalog.resolve(AiProviderKind.ANTHROPIC, "claude-custom-9"))
        for (model in anthropic) {
            val caps = model.capabilities.orEmpty()
            assertFalse(LLMCapability.ToolChoice in caps, model.id)
            assertFalse(LLMCapability.Temperature in caps, model.id)
            assertTrue(LLMCapability.Tools in caps && LLMCapability.Completion in caps, model.id)
        }
        val openai = listOf(ModelCatalog.resolve(AiProviderKind.OPENAI, ""), ModelCatalog.resolve(AiProviderKind.OPENAI, "gpt-custom"))
        for (model in openai) {
            val caps = model.capabilities.orEmpty()
            assertFalse(LLMCapability.Temperature in caps, model.id)
            assertTrue(LLMCapability.ToolChoice in caps, model.id)
            assertTrue(LLMCapability.OpenAIEndpoint.Completions in caps, "Koog's OpenAI client needs an endpoint: ${model.id}")
        }
        val google = ModelCatalog.resolve(AiProviderKind.GOOGLE, "").capabilities.orEmpty()
        assertTrue(LLMCapability.Temperature in google && LLMCapability.ToolChoice in google)
        val routed = ModelCatalog.resolve(AiProviderKind.OPENROUTER, "").capabilities.orEmpty()
        assertTrue(LLMCapability.Temperature in routed && LLMCapability.OpenAIEndpoint.Completions in routed)
    }

    @Test
    fun `known model ids resolve to catalog models, legacy ids to koog constants, others to tool-calling custom models`() {
        assertEquals("claude-sonnet-5-5", ModelCatalog.resolve(AiProviderKind.ANTHROPIC, "").id)
        assertEquals(ModelCatalog.cloudModel(AiProviderKind.OPENAI, "gpt-6.2-sol", ModelCatalog.OPENAI_CONTEXT), ModelCatalog.resolve(AiProviderConfig.Cloud(AiProviderKind.OPENAI, key, "gpt-6.2-sol")))
        // Ids stored before the November 2026 refresh still resolve to the model they were made with.
        assertEquals(OpenAIModels.Chat.GPT4o, ModelCatalog.resolve(AiProviderConfig.Cloud(AiProviderKind.OPENAI, key, "gpt-4o")))
        assertEquals(AnthropicModels.Sonnet_4_5, ModelCatalog.resolve(AiProviderKind.ANTHROPIC, AnthropicModels.Sonnet_4_5.id))
        assertEquals(GoogleModels.Gemini2_5Pro, ModelCatalog.resolve(AiProviderKind.GOOGLE, GoogleModels.Gemini2_5Pro.id))
        assertFalse(GoogleModels.Gemini2_5Pro.id in ModelCatalog.suggestions(AiProviderKind.GOOGLE))
        assertEquals(OllamaModels.Meta.LLAMA_3_2, ModelCatalog.resolve(AiProviderConfig.Ollama("http://localhost:11434", OllamaModels.Meta.LLAMA_3_2.id)))
        assertEquals(ModelCatalog.REPLAY_MODEL, ModelCatalog.resolve(AiProviderConfig.ReplayOnly))

        val custom = ModelCatalog.resolve(AiProviderConfig.Ollama("http://localhost:11434", "my-model:7b"))
        assertEquals("my-model:7b", custom.id)
        assertEquals(LLMProvider.Ollama, custom.provider)
        assertTrue(LLMCapability.Tools in custom.capabilities.orEmpty())
        assertTrue(LLMCapability.Completion in custom.capabilities.orEmpty())

        val routed = ModelCatalog.resolve(AiProviderKind.OPENROUTER, "vendor/some-model")
        assertEquals(LLMProvider.OpenRouter, routed.provider)
        assertTrue(LLMCapability.Tools in routed.capabilities.orEmpty())
    }

    @Test
    fun `every provider has a default among its suggestions`() {
        for (kind in AiProviderKind.entries - AiProviderKind.NONE) {
            val default = ModelCatalog.defaultModelId(kind)
            assertTrue(default.isNotEmpty(), "$kind")
            assertEquals(default, ModelCatalog.suggestions(kind).first(), "$kind")
            assertTrue(LLMCapability.Tools in ModelCatalog.resolve(kind, default).capabilities.orEmpty(), "$kind default calls tools")
        }
        assertEquals("", ModelCatalog.defaultModelId(AiProviderKind.NONE))
        assertTrue(ModelCatalog.suggestions(AiProviderKind.NONE).isEmpty())
    }

    @Test
    fun `the executor factory builds one live executor per configured provider`() {
        val factory = ExecutorFactory()
        assertNull(factory.create(AiProviderConfig.ReplayOnly))
        for (kind in AiProviderKind.cloud) {
            val live = assertNotNull(factory.create(AiProviderConfig.Cloud(kind, key, ModelCatalog.defaultModelId(kind))), "$kind")
            assertEquals(ModelCatalog.defaultModelId(kind), live.model.id)
            live.executor.close()
        }
        val ollama = assertNotNull(factory.create(AiProviderConfig.Ollama("http://localhost:11434", "llama3.2")))
        assertEquals("llama3.2", ollama.model.id)
        ollama.executor.close()
    }

    @Test
    fun `base urls are normalised`() {
        assertEquals("http://localhost:11434", normalizeBaseUrl(" localhost:11434// "))
        assertEquals("https://ollama.lan", normalizeBaseUrl("https://ollama.lan/"))
        assertEquals("", normalizeBaseUrl("  "))
    }

    @Test
    fun `the ollama tag list parses model names`() {
        val body = """{"models":[{"name":"llama3.2:latest","model":"llama3.2:latest","size":2019393189},""" +
            """{"name":"","model":"qwen2.5-coder:32b"},{"name":"llama3.2:latest"}],"extra":true}"""
        assertEquals(listOf("llama3.2:latest", "qwen2.5-coder:32b"), OllamaClientProbe.parseTags(body))
        assertEquals(emptyList(), OllamaClientProbe.parseTags("""{"models":[]}"""))
    }

    @Test
    fun `the connection test lists installed models from api tags`() = runTest {
        var requested: String? = null
        val client = mockClient { request ->
            requested = request.url.toString()
            respond("""{"models":[{"name":"llama3.2:latest"}]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }

        val result = OllamaClientProbe.fetchInstalledModels(client, "localhost:11434/")

        assertEquals("http://localhost:11434/api/tags", requested)
        assertEquals(listOf("llama3.2:latest"), result.getOrThrow())
    }

    @Test
    fun `connection failures become readable results instead of exceptions`() = runTest {
        fun client(handler: suspend () -> Unit) = mockClient {
            handler()
            respond("not json", HttpStatusCode.OK)
        }

        val refused = OllamaClientProbe.fetchInstalledModels(client { throw IOException("Connection refused") }, "http://localhost:11434")
        assertTrue(refused.exceptionOrNull()?.message.orEmpty().contains("Connection refused"), "$refused")

        val malformed = OllamaClientProbe.fetchInstalledModels(client {}, "http://localhost:11434")
        assertTrue(malformed.exceptionOrNull()?.message.orEmpty().contains("not an Ollama model list"), "$malformed")

        val notFound = OllamaClientProbe.fetchInstalledModels(mockClient { respond("", HttpStatusCode.NotFound) }, "http://localhost:11434")
        assertTrue(notFound.exceptionOrNull()?.message.orEmpty().contains("HTTP 404"), "$notFound")

        val slow = OllamaClientProbe.fetchInstalledModels(
            mockClient(withTimeout = true) {
                awaitCancellation()
            },
            "http://localhost:11434",
            timeoutMs = 1_000,
        )
        assertTrue(slow.exceptionOrNull()?.message.orEmpty().contains("No answer"), "$slow")

        val blank = OllamaClientProbe.fetchInstalledModels(client {}, "  ")
        assertTrue(blank.isFailure)
    }
}
