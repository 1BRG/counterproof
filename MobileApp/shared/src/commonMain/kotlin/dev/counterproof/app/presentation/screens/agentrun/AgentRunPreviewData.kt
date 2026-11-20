package dev.counterproof.app.presentation.screens.agentrun

import dev.counterproof.app.domain.model.AgentKind
import dev.counterproof.app.domain.model.AgentOutcome
import dev.counterproof.app.presentation.components.agent.StrategyGraphNodes
import dev.counterproof.app.presentation.screens.agentrun.AgentTranscriptItemUi.ModelTurn
import dev.counterproof.app.presentation.screens.agentrun.AgentTranscriptItemUi.ToolCall

/** Agent run fixtures for previews, the `10-agent` store screenshot and headless UI tests. */
object AgentRunPreviewData {
    private fun probeArgs(values: String) = """{"probe":"{\"values\":[$values]}"}"""

    private fun runProbe(values: String, outputs: String, split: Boolean, proximity: String) = "valid: yes · lane 0 (Suspect): $outputs · split: ${if (split) "yes, lanes 0 vs 1 disagree" else "no, the lanes agree"} · proximity: $proximity"

    /** A bundled Adversary run on `longest-run`, replayed with every one of its 12 tool results reproduced. */
    private val transcript: List<AgentTranscriptItemUi> = listOf(
        ModelTurn(1, "Reading the case before probing."),
        ToolCall(1, "read_case", "{}", "case longest-run · fun solve(p1: IntArray): Int · contract: p1.size <= 64", true, pending = false),
        ModelTurn(2, "Strictly increasing and strictly decreasing runs first: the lanes should agree on both."),
        ToolCall(2, "run_probe", probeArgs("[1,2,3]"), runProbe("[1,2,3]", "3", split = false, proximity = "0.33"), true, pending = false),
        ToolCall(3, "run_probe", probeArgs("[3,2,1]"), runProbe("[3,2,1]", "1", split = false, proximity = "0.33"), true, pending = false),
        ModelTurn(3, "Checking the empty array is inside the contract."),
        ToolCall(4, "check_contract", probeArgs("[]"), "valid", true, pending = false),
        ToolCall(5, "run_probe", probeArgs("[]"), runProbe("[]", "0", split = false, proximity = "0.00"), true, pending = false),
        ModelTurn(4, "Gate 2 compares neighbours; equal neighbours are the likely fault. Painting plateaus."),
        ToolCall(6, "apply_brush", """{"param":"p1","brush":"plateaus","size":4,"seed":42}""", """{"values":[[4,4,4,1]]}""", true, pending = false),
        ToolCall(7, "run_probe", probeArgs("[4,4,4,1]"), runProbe("[4,4,4,1]", "3", split = true, proximity = "1.00"), true, pending = false),
        ModelTurn(5, "Split on a plateau. Shrinking towards two equal elements."),
        ToolCall(8, "run_probe", probeArgs("[1,1]"), runProbe("[1,1]", "2", split = true, proximity = "1.00"), true, pending = false),
        ToolCall(9, "reduce_witness", probeArgs("[1,1]"), "reduced: {\"values\":[[0,0]]} · elements: 2 -> 2 · minimal: yes", true, pending = false),
        ToolCall(10, "run_probe", probeArgs("[0,0]"), runProbe("[0,0]", "2", split = true, proximity = "1.00"), true, pending = false),
        ToolCall(11, "check_contract", probeArgs("[0,0]"), "valid", true, pending = false),
        ModelTurn(6, "Submitting [0, 0]: the Suspect counts a[i] == a[i - 1] as increasing; the Reference does not."),
        ToolCall(12, "submit_witness", probeArgs("[0,0]"), "ACCEPTED", true, pending = false),
        ModelTurn(7, "Submitted [0, 0]. Equal neighbours extend the Suspect's run."),
    )

    private val probes: List<AgentProbeUi> = listOf(
        AgentProbeUi(1, "[1, 2, 3]", split = false, proximity = 0.33f),
        AgentProbeUi(2, "[3, 2, 1]", split = false, proximity = 0.33f),
        AgentProbeUi(3, "[]", split = false, proximity = 0f),
        AgentProbeUi(4, "[4, 4, 4, 1]", split = true, proximity = 1f),
        AgentProbeUi(5, "[1, 1]", split = true, proximity = 1f),
        AgentProbeUi(6, "[0, 0]", split = true, proximity = 1f),
    )

    val header = AgentRunHeaderUi(
        runId = "bundled:adversary-longest-run",
        agentKind = AgentKind.ADVERSARY,
        caseId = "longest-run",
        caseTitle = "Longest increasing run",
        provider = "anthropic",
        model = "claude-sonnet-5-5",
        isReplay = true,
        bundled = true,
        deidentified = true,
        llmCalls = 7,
        toolCalls = 12,
        inputTokens = 18_420,
        outputTokens = 2_310,
        durationMs = 48_200L,
    )

    /** The `10-agent` store screenshot: a finished replay, 12 of 12 tool results reproduced. */
    val verifiedReplay = AgentRunUiState(
        loading = false,
        header = header,
        activeNode = StrategyGraphNodes.FINISH,
        visitedNodes = setOf(StrategyGraphNodes.ASK_MODEL, StrategyGraphNodes.RUN_TOOLS, StrategyGraphNodes.RETURN_RESULTS, StrategyGraphNodes.FINISH),
        transcript = transcript,
        probes = probes,
        reproduced = 12,
        replayChecks = 12,
        toolCalls = 12,
        replayVerified = true,
        outcome = AgentOutcome.WITNESS,
        running = false,
        canRunLive = false,
        witnessId = null,
        isDesktop = false,
        reduceMotion = true,
    )

    /** Mid-replay: tool call 8 pending, the graph on Run tools. */
    val replaying = verifiedReplay.copy(
        activeNode = StrategyGraphNodes.RUN_TOOLS,
        visitedNodes = setOf(StrategyGraphNodes.ASK_MODEL, StrategyGraphNodes.RUN_TOOLS, StrategyGraphNodes.RETURN_RESULTS),
        transcript = transcript.take(12) + ToolCall(8, "run_probe", probeArgs("[1,1]"), null, null, pending = true),
        probes = probes.take(4),
        reproduced = 7,
        replayChecks = 7,
        toolCalls = 8,
        replayVerified = null,
        outcome = null,
        running = true,
    )

    /** A stored run of the user's own on desktop, with a witness, a live provider and recording export. */
    val desktopStored = verifiedReplay.copy(
        header = header.copy(runId = "run-1", bundled = false, isReplay = false),
        activeNode = null,
        visitedNodes = emptySet(),
        probes = emptyList(),
        reproduced = 0,
        replayChecks = 0,
        transcript = transcript.map { if (it is ToolCall) it.copy(reproduced = null) else it },
        replayVerified = null,
        canRunLive = true,
        witnessId = "w-1",
        isDesktop = true,
    )
}
