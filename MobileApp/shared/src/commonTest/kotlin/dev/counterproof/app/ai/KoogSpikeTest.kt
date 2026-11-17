@file:OptIn(ExperimentalTime::class)

package dev.counterproof.app.ai

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.OllamaLLMProvider
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.ResponseMetaInfo
import ai.koog.prompt.streaming.StreamFrame
import ai.koog.serialization.typeToken
import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.window.core.layout.WindowSizeClass
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Section 0.4 spike: the three questions Epic 0 must answer before Epic 1. Runs on both targets
 * (`:shared:jvmTest` and `:shared:testAndroidHostTest`), so compiling it at all answers (a) and
 * (c) for Android and JVM. Answers are recorded in `PROGRESS_FEATURES.md` and `API_SURFACE.md`.
 * Kept until Epic 11 replaces it with `ReplayPromptExecutorTest` and `ToolContractTest`.
 */
class KoogSpikeTest {

    // A fixed timestamp: recordings must never depend on the wall clock.
    private val fixedMeta = ResponseMetaInfo(Instant.fromEpochMilliseconds(1_763_337_600_000), 42, 30, 12)

    private val json = Json { encodeDefaults = true }

    // ── (a) koog-agents 1.3.0 resolves and links; the SimpleTool contract ────────────────────

    @Serializable
    data class EchoArgs(val text: String, val times: Int = 1)

    /** Reflection-free tool: `@Serializable` args + `typeToken<Args>()`, no `@Tool` annotations. */
    class EchoTool : SimpleTool<EchoArgs>(typeToken<EchoArgs>(), "echo", "Repeats the text.") {
        override suspend fun execute(args: EchoArgs): String = args.text.repeat(args.times)
    }

    @Test
    fun `simple tool builds its descriptor from the serializable args and executes`() = runTest {
        val tool = EchoTool()

        assertEquals("echo", tool.name)
        assertEquals("echo", tool.descriptor.name)
        assertEquals(listOf("text"), tool.descriptor.requiredParameters.map { it.name })
        assertEquals(listOf("times"), tool.descriptor.optionalParameters.map { it.name })
        assertEquals("abab", tool.execute(EchoArgs(text = "ab", times = 2)))
    }

    /** Section 6.2's executors subclass `PromptExecutor`; in 1.3.0 it is an abstract class. */
    private class FixedPromptExecutor(private val reply: Message.Assistant) : PromptExecutor() {
        override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant = reply

        override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Flow<StreamFrame> = emptyFlow()

        override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult = ModerationResult(false, emptyMap())

        override fun close() = Unit
    }

    @Test
    fun `a custom prompt executor returns the recorded assistant message`() = runTest {
        val reply = Message.Assistant("ok", fixedMeta)
        val executor = FixedPromptExecutor(reply)
        val model = LLModel(OllamaLLMProvider, "spike-model", listOf(LLMCapability.Completion, LLMCapability.Tools))

        val result = executor.execute(prompt("spike") { user("probe the lane") }, model, emptyList())

        assertEquals(reply, result)
    }

    // ── (b) Message.Assistant round-trips through kotlinx.serialization ─────────────────────

    @Test
    fun `plain text assistant message round-trips through its own serializer`() {
        val original = Message.Assistant("The lanes split at n = 3.", fixedMeta, "stop")

        val encoded = json.encodeToString(Message.Assistant.serializer(), original)
        val decoded = json.decodeFromString(Message.Assistant.serializer(), encoded)

        assertEquals(original, decoded)
        assertEquals(original.textContent(), decoded.textContent())
    }

    @Test
    fun `assistant message with a tool call round-trips through its own serializer`() {
        val original = Message.Assistant(
            listOf(
                MessagePart.Text("Trying a boundary probe."),
                MessagePart.Tool.Call("call_1", "run_probe", """{"probe":"[0,0,1]"}"""),
            ),
            fixedMeta,
            "tool_calls",
        )

        val encoded = json.encodeToString(Message.Assistant.serializer(), original)
        val decoded = json.decodeFromString(Message.Assistant.serializer(), encoded)

        assertEquals(original, decoded)
        val call = decoded.parts.filterIsInstance<MessagePart.Tool.Call>().single()
        assertEquals("call_1", call.id)
        assertEquals("run_probe", call.tool)
        assertEquals("""{"probe":"[0,0,1]"}""", call.args)
    }

    @Test
    fun `assistant message round-trips polymorphically as a Message`() {
        val original: Message = Message.Assistant("polymorphic", fixedMeta)

        val encoded = json.encodeToString(Message.serializer(), original)
        val decoded = json.decodeFromString(Message.serializer(), encoded)

        assertIs<Message.Assistant>(decoded)
        assertEquals(original, decoded)
    }

    // ── (c) material3-adaptive 1.2.0 resolves and WindowSizeClass is reachable ──────────────

    @Test
    fun `window size class breakpoints are reachable from common code`() {
        // The property reference proves the adaptive artifact itself is on the common classpath.
        val sizeClassOf: (WindowAdaptiveInfo) -> WindowSizeClass = WindowAdaptiveInfo::windowSizeClass
        assertTrue(sizeClassOf.toString().isNotEmpty())

        val phone = WindowSizeClass(minWidthDp = 0, minHeightDp = 0)
        val tablet = WindowSizeClass(minWidthDp = WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND, minHeightDp = 480)

        assertFalse(phone.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND))
        assertTrue(tablet.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND))
    }
}
