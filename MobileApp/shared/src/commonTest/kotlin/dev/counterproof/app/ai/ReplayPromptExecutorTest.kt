@file:OptIn(ExperimentalTime::class)

package dev.counterproof.app.ai

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.ResponseMetaInfo
import ai.koog.prompt.streaming.StreamFrame
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.executor.AgentRecording
import dev.counterproof.app.ai.executor.AgentRecordingJson
import dev.counterproof.app.ai.executor.AssistantCodec
import dev.counterproof.app.ai.executor.RecordedToolCall
import dev.counterproof.app.ai.executor.RecordingPromptExecutor
import dev.counterproof.app.ai.executor.ReplayPromptExecutor
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.ai.workspace.AgentBudget
import dev.counterproof.app.ai.workspace.AgentBudgetExceeded
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.ai.workspace.WorkspaceMode
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Blueprint Section 6.2: the two-level assistant codec, the recording and replay executors, and the workspace's tool
 * gate (budget, truncation, recording and the reproduction check). Replaces the Epic 0 Koog spike's executor checks.
 */
class ReplayPromptExecutorTest {
    private val meta = ResponseMetaInfo(Instant.fromEpochMilliseconds(1_763_337_600_000), 42, 30, 12)
    private val model = ModelCatalog.REPLAY_MODEL
    private val prompt = prompt("test") { user("Find a witness for this case.") }

    private val toolTurn = Message.Assistant(
        listOf(
            MessagePart.Text("Testing a boundary: two equal elements."),
            MessagePart.Tool.Call("call_1", "run_probe", """{"probe":"{\"a\":[0,0]}"}"""),
            MessagePart.Tool.Call("call_2", "check_contract", """{"probe":"{\"a\":[]}"}"""),
        ),
        meta,
        "tool_calls",
    )
    private val finalTurn = Message.Assistant("Submitted [0, 0].", meta, "stop")

    private class ScriptedExecutor(private val replies: List<Message.Assistant>) : PromptExecutor() {
        var calls = 0
            private set

        override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant = replies[calls++]

        override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Flow<StreamFrame> = emptyFlow()

        override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult = ModerationResult(false, emptyMap())

        override fun close() = Unit
    }

    private fun workspace(
        mode: WorkspaceMode = WorkspaceMode.Live,
        budget: AgentBudget = AgentBudget(),
        events: MutableList<AgentEvent> = mutableListOf(),
    ) = AgentWorkspace(CaseFixtures.engine, CaseFixtures.longestRun(), budget, deidentifier = null, mode = mode, emit = { events += it })

    // ── AssistantCodec ─────────────────────────────────────────────────────────────────────

    @Test
    fun `level 1 round-trips text, several tool calls and token counts and fills the fallback fields`() {
        val turn = AssistantCodec.encode(toolTurn)

        assertNotNull(turn.assistantJson)
        assertEquals("Testing a boundary: two equal elements.", turn.text)
        assertEquals(
            listOf(
                RecordedToolCall("call_1", "run_probe", """{"probe":"{\"a\":[0,0]}"}"""),
                RecordedToolCall("call_2", "check_contract", """{"probe":"{\"a\":[]}"}"""),
            ),
            turn.toolCalls,
        )
        assertEquals(30, turn.inputTokens)
        assertEquals(12, turn.outputTokens)
        assertEquals(toolTurn, AssistantCodec.decode(turn))

        // The whole recording survives its JSON form.
        val recording = recordingOf(listOf(turn))
        assertEquals(recording, AgentRecordingJson.decode(AgentRecordingJson.encode(recording)))
    }

    @Test
    fun `level 2 rebuilds the message when the primary form is missing or unreadable`() {
        val turn = AssistantCodec.encode(toolTurn)

        for (fallback in listOf(turn.copy(assistantJson = null), turn.copy(assistantJson = """{"not":"a message"""))) {
            val decoded = AssistantCodec.decode(fallback)
            assertEquals(toolTurn.parts, decoded.parts)
            assertEquals(30, decoded.metaInfo.inputTokensCount)
            assertEquals(12, decoded.metaInfo.outputTokensCount)
            assertEquals(42, decoded.metaInfo.totalTokensCount)
            assertEquals(AssistantCodec.FIXED_TIMESTAMP, decoded.metaInfo.timestamp)
        }

        val plain = AssistantCodec.decode(AssistantCodec.encode(finalTurn).copy(assistantJson = null))
        assertEquals("Submitted [0, 0].", plain.textContent())
        assertTrue(plain.parts.none { it is MessagePart.Tool.Call })
    }

    // ── RecordingPromptExecutor ───────────────────────────────────────────────────────────

    @Test
    fun `the recording executor records each turn and stops when the model budget is spent`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val ws = workspace(budget = AgentBudget(maxLlmCalls = 2), events = events)
        val delegate = ScriptedExecutor(listOf(toolTurn, finalTurn, finalTurn))
        val executor = RecordingPromptExecutor(delegate, ws)

        assertEquals(toolTurn, executor.execute(prompt, model, emptyList()))
        assertEquals(finalTurn, executor.execute(prompt, model, emptyList()))
        val spent = assertFailsWith<AgentBudgetExceeded> { executor.execute(prompt, model, emptyList()) }

        assertEquals(AgentBudget.REASON_MODEL_CALLS, spent.reason)
        assertEquals(2, delegate.calls, "the over-budget call never reaches the model")
        assertEquals(listOf(toolTurn, finalTurn), ws.recordedTurns.map { AssistantCodec.decode(it) })
        assertEquals(
            listOf<AgentEvent>(AgentEvent.ModelTurn(1, "Testing a boundary: two equal elements."), AgentEvent.ModelTurn(2, "Submitted [0, 0].")),
            events,
        )
        val recording = ws.buildRecording("adversary", "openai", "gpt-4o", "Find a witness for this case.", "Submitted [0, 0].")
        assertEquals(2, recording.turns.size)
        assertEquals(Kite.VM_VERSION, recording.vmVersion)
        assertEquals("longest-run", recording.caseId)
        assertEquals(30 * 2, recording.inputTokens)
    }

    // ── ReplayPromptExecutor ──────────────────────────────────────────────────────────────

    @Test
    fun `the replay executor returns the recorded turns in order and fails cleanly when exhausted`() = runTest {
        val recording = recordingOf(listOf(AssistantCodec.encode(toolTurn), AssistantCodec.encode(finalTurn)))
        val events = mutableListOf<AgentEvent>()
        val ws = workspace(mode = WorkspaceMode.Replay(recording), events = events)
        val executor = ReplayPromptExecutor(recording, ws, paceMs = 0)

        assertEquals(toolTurn, executor.execute(prompt, model, emptyList()))
        assertEquals(finalTurn, executor.execute(prompt, model, emptyList()))
        assertEquals(2, executor.turnsServed)
        val exhausted = assertFailsWith<IllegalStateException> { executor.execute(prompt, model, emptyList()) }
        assertTrue("exhausted" in exhausted.message.orEmpty())

        assertEquals(
            listOf<AgentEvent>(AgentEvent.ModelTurn(1, "Testing a boundary: two equal elements."), AgentEvent.ModelTurn(2, "Submitted [0, 0].")),
            events,
        )
        assertFailsWith<UnsupportedOperationException> { executor.executeStreaming(prompt, model, emptyList()).toList() }
        assertFailsWith<UnsupportedOperationException> { executor.moderate(prompt, model) }
        executor.close()
    }

    @Test
    fun `replay pacing waits between turns`() = runTest {
        val recording = recordingOf(listOf(AssistantCodec.encode(finalTurn)))
        val executor = ReplayPromptExecutor(recording, workspace(mode = WorkspaceMode.Replay(recording)))

        val before = testScheduler.currentTime
        executor.execute(prompt, model, emptyList())

        assertEquals(ReplayPromptExecutor.DEFAULT_PACE_MS, testScheduler.currentTime - before)
    }

    // ── AgentWorkspace.tool ───────────────────────────────────────────────────────────────

    @Test
    fun `live tool calls are recorded with hashes and reported`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val ws = workspace(events = events)

        assertEquals("split: true", ws.tool("run_probe", """{"probe":"[0,0]"}""") { "split: true" })
        assertEquals("ERROR: boom", ws.tool("check_contract", """{"probe":"[]"}""") { error("boom") })

        val results = ws.recordedToolResults
        assertEquals(listOf("run_probe", "check_contract"), results.map { it.tool })
        assertEquals(16, results[0].argsHash.length)
        assertEquals(16, results[0].resultHash.length)
        assertEquals("split: true", results[0].preview)
        assertEquals(
            listOf(
                AgentEvent.ToolCalled(1, "run_probe", """{"probe":"[0,0]"}"""),
                AgentEvent.ToolReturned(1, "run_probe", "split: true", reproduced = null),
                AgentEvent.ToolCalled(2, "check_contract", """{"probe":"[]"}"""),
                AgentEvent.ToolReturned(2, "check_contract", "ERROR: boom", reproduced = null),
            ),
            events,
        )
        assertFalse(ws.allReproduced, "a live run is not a replay")
    }

    @Test
    fun `a replay reports each tool result as reproduced or not and keeps going on a mismatch`() = runTest {
        val live = workspace()
        live.tool("read_case", "{}") { "case longest-run" }
        live.tool("run_probe", """{"probe":"[0,0]"}""") { "split: true" }
        live.tool("submit_witness", """{"probe":"[0,0]"}""") { "ACCEPTED" }
        val recording = live.buildRecording("adversary", "openai", "gpt-4o", "Find a witness for this case.", "done")

        val same = workspace(mode = WorkspaceMode.Replay(recording))
        same.tool("read_case", "{}") { "case longest-run" }
        same.tool("run_probe", """{"probe":"[0,0]"}""") { "split: true" }
        same.tool("submit_witness", """{"probe":"[0,0]"}""") { "ACCEPTED" }
        assertTrue(same.allReproduced)
        assertEquals(3, same.reproducedCount)
        assertFalse(same.stale)

        val events = mutableListOf<AgentEvent>()
        val changed = workspace(mode = WorkspaceMode.Replay(recording), events = events)
        changed.tool("read_case", "{}") { "case longest-run" }
        changed.tool("run_probe", """{"probe":"[0,0]"}""") { "split: false" }
        changed.tool("submit_witness", """{"probe":"[0,0]"}""") { "ACCEPTED" }
        assertEquals(2, changed.reproducedCount)
        assertEquals(3, changed.totalReplayChecks)
        assertTrue(changed.stale)
        assertFalse(changed.allReproduced)
        assertEquals(
            listOf(true, false, true),
            events.filterIsInstance<AgentEvent.ToolReturned>().map { it.reproduced },
        )

        val short = workspace(mode = WorkspaceMode.Replay(recording))
        short.tool("read_case", "{}") { "case longest-run" }
        assertFalse(short.allReproduced, "a replay that stops early has not reproduced every result")
    }

    @Test
    fun `tool output is capped at 1500 characters`() = runTest {
        val ws = workspace()

        val result = ws.tool("read_case", "{}") { "x".repeat(5_000) }

        assertEquals(AgentWorkspace.MAX_TOOL_OUTPUT, result.length)
        assertTrue(result.endsWith("…"))
        assertEquals(AgentWorkspace.MAX_TOOL_OUTPUT, AgentWorkspace.truncate("y".repeat(AgentWorkspace.MAX_TOOL_OUTPUT)).length)
        assertTrue(ws.recordedToolResults.single().preview.length <= AgentWorkspace.PREVIEW_LENGTH)
    }

    @Test
    fun `calls past the tool budget answer with an error and never run`() = runTest {
        val ws = workspace(budget = AgentBudget(maxToolCalls = 1))
        var ran = 0

        assertEquals(
            "ok",
            ws.tool("read_case", "{}") {
                ran++
                "ok"
            },
        )
        assertEquals(
            AgentWorkspace.BUDGET_SPENT,
            ws.tool("run_probe", "{}") {
                ran++
                "never"
            },
        )

        assertEquals(1, ran)
        assertEquals(2, ws.toolOrdinal)
        assertEquals(0, ws.budget.toolCallsLeft)
        assertEquals(listOf("ok", AgentWorkspace.BUDGET_SPENT).map { it.length }, ws.recordedToolResults.map { it.preview.length })
    }

    @Test
    fun `nudges never go below zero`() {
        val budget = AgentBudget(maxNudges = 1)
        budget.useNudge()
        budget.useNudge()
        assertEquals(0, budget.nudgesLeft)
    }

    private fun recordingOf(turns: List<dev.counterproof.app.ai.executor.RecordedTurn>) = AgentRecording(
        agent = "adversary",
        caseId = "longest-run",
        provider = "openai",
        model = "gpt-4o",
        vmVersion = Kite.VM_VERSION,
        input = "Find a witness for this case.",
        turns = turns,
        toolResults = emptyList(),
        finalOutput = "Submitted [0, 0].",
    )
}
