package dev.counterproof.app.presentation.screens.foundry

import dev.counterproof.app.presentation.components.agent.StrategyGraphNodes
import dev.counterproof.app.presentation.screens.agentrun.AgentTranscriptItemUi

/** Foundry fixtures for previews and headless UI tests: the merge-intervals preset and three generated variants. */
object FoundryPreviewData {
    val SORT_MERGE = """
        fun solve(intervals: List<Interval>): List<Interval> {
            val sorted = sortedByStart(intervals)
            val out = mutableListOf<Interval>()
            for (iv in sorted) {
                if (out.isNotEmpty() && iv.start <= out.last().end) {
                    val top = out.last()
                    out[out.size - 1] = Interval(top.start, maxOf(top.end, iv.end))
                } else {
                    out.add(iv)
                }
            }
            return out
        }
    """.trimIndent()

    val STRICT_OVERLAP = """
        fun solve(intervals: List<Interval>): List<Interval> {
            val out = mutableListOf<Interval>()
            if (intervals.isEmpty()) {
                return out
            }
            val sorted = sortedByStart(intervals)
            var curStart = sorted[0].start
            var curEnd = sorted[0].end
            for (i in 1 until sorted.size) {
                val iv = sorted[i]
                if (iv.start < curEnd) {
                    curEnd = maxOf(curEnd, iv.end)
                } else {
                    out.add(Interval(curStart, curEnd))
                    curStart = iv.start
                    curEnd = iv.end
                }
            }
            out.add(Interval(curStart, curEnd))
            return out
        }
    """.trimIndent()

    val NO_SORT = """
        fun solve(intervals: List<Interval>): List<Interval> {
            val out = mutableListOf<Interval>()
            for (iv in intervals) {
                if (out.isNotEmpty() && iv.start <= out.last().end) {
                    val top = out.last()
                    out[out.size - 1] = Interval(top.start, maxOf(top.end, iv.end))
                } else {
                    out.add(iv)
                }
            }
            return out
        }
    """.trimIndent()

    val variants: List<FoundryVariantUi> = listOf(
        FoundryVariantUi(0, "Sort + merge", "Plain and readable: sort by start, then extend the last interval.", SORT_MERGE),
        FoundryVariantUi(1, "Strict overlap", "Optimised for speed: one pass with running bounds; touching intervals stay apart.", STRICT_OVERLAP),
        FoundryVariantUi(2, "Trust the order", "Defensive about overlaps but assumes the input is already sorted.", NO_SORT),
    )

    /** The opening form: merge intervals, four variants, replay only. */
    val idle: FoundryUiState = FoundryPresets.initial

    /** A live run on its third variant, graph on Run tools. */
    val running: FoundryUiState = idle.copy(
        canRunLive = true,
        providerLabel = "Anthropic · claude-sonnet-5-5",
        model = "claude-sonnet-5-5",
        running = true,
        activeNode = StrategyGraphNodes.RUN_TOOLS,
        visitedNodes = setOf(StrategyGraphNodes.ASK_MODEL, StrategyGraphNodes.RUN_TOOLS, StrategyGraphNodes.RETURN_RESULTS),
        transcript = listOf(
            AgentTranscriptItemUi.ModelTurn(1, "Reading the contract first."),
            AgentTranscriptItemUi.ToolCall(1, "read_case", "{}", "case: Merge intervals (ARBITRATE)", null, pending = false),
            AgentTranscriptItemUi.ToolCall(2, "compile_kite", "{\"source\":\"fun solve(…\"}", "OK: fun solve(intervals: List<Interval>): List<Interval>", null, pending = false),
            AgentTranscriptItemUi.ToolCall(3, "submit_variant", "{\"label\":\"Sort + merge\"}", "ACCEPTED as lane 0", null, pending = false),
        ),
        variants = variants.take(2),
        reduceMotion = true,
    )

    /** A finished run with three variants, ready to save. */
    val finished: FoundryUiState = running.copy(
        running = false,
        activeNode = StrategyGraphNodes.FINISH,
        visitedNodes = running.visitedNodes + StrategyGraphNodes.FINISH,
        variants = variants.mapIndexed { i, v -> if (i == 0) v.copy(expanded = true) else v },
        runId = "run-f1",
        count = 3,
    )

    /** The contract failed to compile on Start. */
    val contractError: FoundryUiState = idle.copy(
        contractSource = "fun contract(xs: List<Interval>) {\n}",
        contractError = "contract.kite:1:14: Parameter 1 is 'xs' but the schema calls it 'intervals'",
    )
}
