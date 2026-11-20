package dev.counterproof.app.ai.provider

import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.coroutines.cancellation.CancellationException

/** Why the Ollama connection test failed; [message] is shown in Settings as is. */
class OllamaProbeException(message: String) : Exception(message)

/**
 * Settings' "Test connection" (blueprint Section 6.2): `GET <baseUrl>/api/tags` with the app's Ktor client, listing the
 * installed model names. Every failure (bad URL, refused connection, timeout, HTTP error, malformed reply) becomes a
 * [Result.failure] carrying an [OllamaProbeException]; only cancellation propagates.
 *
 * The time limit is the client's own [HttpTimeout] (narrowed to [DEFAULT_TIMEOUT_MS] for this request when the plugin
 * is installed, as it is in the app's client), so it runs on the engine's clock rather than the caller's.
 */
object OllamaClientProbe {
    const val TAGS_PATH = "/api/tags"
    const val DEFAULT_TIMEOUT_MS = 5_000L

    @Serializable
    private data class TagsResponse(val models: List<TagModel> = emptyList())

    @Serializable
    private data class TagModel(val name: String = "", val model: String = "")

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchInstalledModels(
        httpClient: HttpClient,
        baseUrl: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result<List<String>> {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isEmpty()) return Result.failure(OllamaProbeException("Enter the Ollama address first."))
        val url = base + TAGS_PATH
        return try {
            val response = httpClient.get(url) {
                if (httpClient.pluginOrNull(HttpTimeout) != null) {
                    timeout {
                        requestTimeoutMillis = timeoutMs
                        connectTimeoutMillis = timeoutMs
                        socketTimeoutMillis = timeoutMs
                    }
                }
            }
            val status = response.status
            val body = response.bodyAsText()
            if (!status.isSuccess()) {
                Result.failure(OllamaProbeException("Ollama answered HTTP ${status.value} at $url."))
            } else {
                Result.success(parseTags(body))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpRequestTimeoutException) {
            Result.failure(OllamaProbeException("No answer from $base within ${timeoutMs / 1000} s."))
        } catch (e: ConnectTimeoutException) {
            Result.failure(OllamaProbeException("No answer from $base within ${timeoutMs / 1000} s."))
        } catch (e: SerializationException) {
            Result.failure(OllamaProbeException("The reply from $url is not an Ollama model list."))
        } catch (e: Exception) {
            Result.failure(OllamaProbeException("Could not reach Ollama at $base: ${e.message ?: e::class.simpleName}"))
        }
    }

    /** The model names of an `/api/tags` reply (`models[].name`, falling back to `model`), distinct, in reply order. */
    fun parseTags(body: String): List<String> = json.decodeFromString(TagsResponse.serializer(), body).models
        .map { it.name.ifBlank { it.model }.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
}
