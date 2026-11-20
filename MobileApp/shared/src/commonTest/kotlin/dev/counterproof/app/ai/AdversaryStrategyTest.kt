package dev.counterproof.app.ai

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.streaming.StreamFrame
import dev.counterproof.app.ai.agents.AdversaryAgent
import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.executor.AgentRecording
import dev.counterproof.app.ai.executor.AssistantCodec
import dev.counterproof.app.ai.executor.RecordedToolCall
import dev.counterproof.app.ai.executor.RecordingPromptExecutor
import dev.counterproof.app.ai.executor.ReplayPromptExecutor
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.ai.tools.ReadCaseTool
import dev.counterproof.app.ai.tools.ReduceWitnessTool
import dev.counterproof.app.ai.tools.RunProbeTool
import dev.counterproof.app.ai.tools.SubmitWitnessTool
import dev.counterproof.app.ai.tools.ToolJson
import dev.counterproof.app.ai.workspace.AgentBudget
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.ai.workspace.WorkspaceMode
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Blueprint Section 6.2: the real Koog [AdversaryAgent] and its tool-loop strategy, driven end to end. A scripted model
 * is recorded live through [RecordingPromptExecutor], then the recording is replayed through [ReplayPromptExecutor]
 * (no pacing) while every tool runs again against the engine.
 */
class AdversaryStrategyTest {
    /** A model that answers with fixed turns, in order. */
    class ScriptedModel(private val turns: List<Message.Assistant>) : PromptExecutor() {
        var calls = 0
            private set

        override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant = turns.getOrNull(calls++) ?: error("The script has no turn $calls")

        override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Flow<StreamFrame> = emptyFlow()

        override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult = ModerationResult(false, emptyMap())

        override fun close() = Unit
    }

    companion object {
        private var callIds = 0

        fun ints(vararg v: Int): String = ProbeJson.encode(Probe(ProbeValue.IntArrV(v.toList())))

        fun call(tool: String, argsJson: String) = RecordedToolCall("call_${++callIds}", tool, argsJson)

        fun readCase() = call(ReadCaseTool.NAME, ToolJson.json.encodeToString(ReadCaseTool.Args.serializer(), ReadCaseTool.Args()))

        fun runProbe(probe: String) = call(RunProbeTool.NAME, ToolJson.json.encodeToString(RunProbeTool.Args.serializer(), RunProbeTool.Args(probe)))

        fun reduce(probe: String) = call(ReduceWitnessTool.NAME, ToolJson.json.encodeToString(ReduceWitnessTool.Args.serializer(), ReduceWitnessTool.Args(probe)))

        fun submit(probe: String, explanation: String = "Line 5 counts a[i] == a[i - 1] as increasing. The Reference does not.") = call(SubmitWitnessTool.NAME, ToolJson.json.encodeToString(SubmitWitnessTool.Args.serializer(), SubmitWitnessTool.Args(probe, explanation)))

        fun turn(text: String?, vararg calls: RecordedToolCall): Message.Assistant = AssistantCodec.build(text, calls.toList(), inputTokens = 100, outputTokens = 20)

        /** The happy path on `longest-run`: read, a miss, a split, reduce, submit, then a closing message. */
        fun happyScript(): List<Message.Assistant> = listOf(
            turn("Reading the case first.", readCase()),
            turn("Testing ordering: a strictly increasing pair.", runProbe(ints(1, 2))),
            turn("Testing duplicates: two equal elements.", runProbe(ints(0, 0))),
            turn(null, reduce(ints(0, 0))),
            turn(null, submit(ints(0, 0))),
            turn("Submitted [0, 0]: the Suspect treats equal neighbours as increasing."),
        )
    }

    private suspend fun workspace(mode: WorkspaceMode, events: MutableList<AgentEvent>, budget: AgentBudget = AgentBudget()) = AgentWorkspace(CaseFixtures.engine, CaseFixtures.compile(CaseFixtures.loadSpec("longest-run")), budget, null, mode) { events += it }

    /** Runs [script] live through the real agent and returns the workspace, the events and the recording. */
    private suspend fun recordLive(script: List<Message.Assistant>, events: MutableList<AgentEvent> = mutableListOf()): Pair<AgentWorkspace, AgentRecording> {
        val ws = workspace(WorkspaceMode.Live, events)
        val model = ModelCatalog.resolve(dev.counterproof.app.domain.model.AiProviderKind.ANTHROPIC, "")
        val output = AdversaryAgent.build(RecordingPromptExecutor(ScriptedModel(script), ws), model, ws).run(AdversaryAgent.INPUT)
        return ws to ws.buildRecording(AdversaryAgent.NAME, "anthropic", model.id, AdversaryAgent.INPUT, output)
    }

    private fun nodes(events: List<AgentEvent>) = events.filterIsInstance<AgentEvent.NodeEntered>().map { it.node }

    @Test
    fun `the happy path runs the five-node graph live and reproduces every tool result in replay`() = runTest {
        val liveEvents = mutableListOf<AgentEvent>()
        val (live, recording) = recordLive(happyScript(), liveEvents)

        assertEquals(Probe(ProbeValue.IntArrV(listOf(0, 0))), live.acceptedWitness)
        assertEquals(6, recording.turns.size)
        assertEquals(5, recording.toolResults.size)
        assertEquals(listOf("read_case", "run_probe", "run_probe", "reduce_witness", "submit_witness"), recording.toolResults.map { it.tool })
        assertEquals("Submitted [0, 0]: the Suspect treats equal neighbours as increasing.", recording.finalOutput)
        assertEquals(
            listOf("askModel") + List(5) { listOf("runTools", "returnResults") }.flatten(),
            nodes(liveEvents),
        )

        val replayEvents = mutableListOf<AgentEvent>()
        val ws = workspace(WorkspaceMode.Replay(recording), replayEvents)
        val executor = ReplayPromptExecutor(recording, ws, paceMs = 0)
        val output = AdversaryAgent.build(executor, ModelCatalog.REPLAY_MODEL, ws).run(recording.input)

        assertEquals(recording.finalOutput, output)
        assertEquals(Probe(ProbeValue.IntArrV(listOf(0, 0))), ws.acceptedWitness)
        assertEquals(6, executor.turnsServed)
        assertTrue(ws.allReproduced, "${ws.reproducedCount} of ${ws.totalReplayChecks}")
        assertEquals(5, ws.reproducedCount)
        assertEquals(nodes(liveEvents), nodes(replayEvents), "replay walks the same graph path")
        assertTrue(listOf("askModel", "runTools", "returnResults").all { it in nodes(replayEvents) })
        assertEquals(listOf(false, true), replayEvents.filterIsInstance<AgentEvent.ProbeTried>().map { it.split })
        assertEquals((1..6).toList(), replayEvents.filterIsInstance<AgentEvent.ModelTurn>().map { it.index })
        assertTrue(replayEvents.filterIsInstance<AgentEvent.ToolReturned>().all { it.reproduced == true })
        assertEquals(2, ws.probesTried)
        assertEquals(2, ws.firstWitnessProbe)
    }

    @Test
    fun `a text reply before submitting is nudged and the run continues to the submission`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val script = listOf(
            turn("I believe [0, 0] splits the lanes."),
            turn(null, submit(ints(0, 0))),
            turn("Done."),
        )
        val (ws, recording) = recordLive(script, events)

        assertEquals(Probe(ProbeValue.IntArrV(listOf(0, 0))), ws.acceptedWitness)
        assertEquals(listOf("askModel", "nudge", "askModel", "runTools", "returnResults"), nodes(events))
        assertEquals(1, ws.budget.nudgesLeft)
        assertEquals("Done.", recording.finalOutput)

        val replayEvents = mutableListOf<AgentEvent>()
        val replay = workspace(WorkspaceMode.Replay(recording), replayEvents)
        AdversaryAgent.build(ReplayPromptExecutor(recording, replay, paceMs = 0), ModelCatalog.REPLAY_MODEL, replay).run(recording.input)
        assertTrue(replay.allReproduced)
        assertEquals(nodes(events), nodes(replayEvents))
    }

    @Test
    fun `a model that never submits stops after two nudges`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val model = ScriptedModel(listOf(turn("Maybe [1, 2]?"), turn("Or [3, 4]?"), turn("I give up."), turn("Unreachable.")))
        val ws = workspace(WorkspaceMode.Live, events)
        val output = AdversaryAgent.build(RecordingPromptExecutor(model, ws), ModelCatalog.REPLAY_MODEL, ws).run(AdversaryAgent.INPUT)

        assertEquals("I give up.", output)
        assertNull(ws.acceptedWitness)
        assertEquals(3, model.calls)
        assertEquals(0, ws.budget.nudgesLeft)
        assertEquals(listOf("askModel", "nudge", "askModel", "nudge", "askModel"), nodes(events))
    }

    @Test
    fun `a rejected submission does not end the run`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val script = listOf(
            turn(null, submit(ints(1, 2))),
            turn("Submitted."),
            turn(null, runProbe(ints(4, 4))),
            turn(null, submit(ints(4, 4))),
            turn("Submitted again."),
        )
        val (ws, recording) = recordLive(script, events)
        assertEquals(Probe(ProbeValue.IntArrV(listOf(4, 4))), ws.acceptedWitness)
        assertTrue(recording.toolResults.first().preview.startsWith("REJECTED: the lanes agree"))
        assertEquals("nudge", nodes(events)[3], "the text after a rejection is nudged: ${nodes(events)}")
        assertEquals("Submitted again.", recording.finalOutput)
    }
}
