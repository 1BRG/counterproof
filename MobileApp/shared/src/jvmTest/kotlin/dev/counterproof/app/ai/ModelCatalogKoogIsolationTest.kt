package dev.counterproof.app.ai

import java.io.File
import java.net.URLClassLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Audit 11 (AGENTS.md: presentation reaches Koog only through `RunAgentUseCase`): Settings asks `ModelCatalog` for the
 * default model and the suggestions, plain strings. Those queries must not build a Koog model. The catalog is loaded in
 * a fresh class loader over the test classpath, so the check does not depend on which tests ran before.
 */
class ModelCatalogKoogIsolationTest {
    private class IsolatedLoader(urls: Array<java.net.URL>) : URLClassLoader(urls, ClassLoader.getPlatformClassLoader()) {
        fun isLoaded(name: String): Boolean = findLoadedClass(name) != null
    }

    @Test
    fun `the settings queries of the model catalog never load koog`() {
        val urls = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }.map { File(it).toURI().toURL() }
        IsolatedLoader(urls.toTypedArray()).use { loader ->
            val kindClass = Class.forName("dev.counterproof.app.domain.model.AiProviderKind", true, loader)
            val catalogClass = Class.forName("dev.counterproof.app.ai.provider.ModelCatalog", true, loader)
            val catalog = catalogClass.getField("INSTANCE").get(null)
            val suggestions = catalogClass.getMethod("suggestions", kindClass)
            val defaultModelId = catalogClass.getMethod("defaultModelId", kindClass)

            for (kind in kindClass.enumConstants) {
                suggestions.invoke(catalog, kind)
                defaultModelId.invoke(catalog, kind)
            }
            val ollama = kindClass.enumConstants.first { (it as Enum<*>).name == "OLLAMA" }
            assertEquals(listOf("llama3.2:latest", "llama3.2:3b", "qwen2.5-coder:32b"), suggestions.invoke(catalog, ollama))

            // The verifier may load `LLMProvider` / `LLModel` for the catalog's method signatures; building a model needs
            // its capabilities, and Koog's Ollama constants need `OllamaModels.Meta`. None of those may be touched.
            val built = listOf(
                "ai.koog.prompt.llm.LLMCapability",
                "ai.koog.prompt.llm.LLMCapability\$Completion",
                "ai.koog.prompt.llm.LLMCapability\$Tools",
                "ai.koog.prompt.llm.LLMProvider\$Ollama",
                "ai.koog.prompt.executor.ollama.client.OllamaModels",
                "ai.koog.prompt.executor.ollama.client.OllamaModels\$Meta",
            ).filter { loader.isLoaded(it) }
            assertTrue(built.isEmpty(), "a Settings query built Koog models: $built")
        }
    }
}
