package dev.counterproof.app.fixtures

import ai.koog.prompt.message.Message
import dev.counterproof.app.ai.agents.AgentRequest
import dev.counterproof.app.ai.agents.FoundryAgent
import dev.counterproof.app.ai.executor.AssistantCodec
import dev.counterproof.app.ai.executor.RecordedToolCall
import dev.counterproof.app.ai.tools.CompileKiteTool
import dev.counterproof.app.ai.tools.ReadCaseTool
import dev.counterproof.app.ai.tools.RunProbeTool
import dev.counterproof.app.ai.tools.SubmitVariantTool
import dev.counterproof.app.ai.tools.ToolJson
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamSpec
import dev.counterproof.app.engine.probe.ParamType

/**
 * Scripted Foundry model turns on the merge-intervals statement (zero network): three distinct variants (sort + merge,
 * in-place stack, strict overlap), each compiled, the first two probed while staged, then submitted. Strict overlap
 * splits from the others on touching intervals such as `[[0, 1], [1, 2]]`.
 */
object FoundryScripts {
    const val TITLE = "Merge intervals"
    const val STATEMENT = "Merge every pair of overlapping closed intervals [start, end] and return the merged intervals in ascending order of start."
    val SCHEMA = InputSchema(listOf(ParamSpec("intervals", ParamType.IntervalsP(0, 32, -100, 100))), magnitude = 100)
    val RETURN_TYPE: KiteType = KiteType.ListOf(KiteType.Interval)
    val CONTRACT = """
        fun contract(intervals: List<Interval>) {
            require(intervals.size in 0..32) { "at most 32 intervals" }
            for (iv in intervals) require(iv.start in -100..100) { "starts must be within -100..100" }
            for (iv in intervals) require(iv.end in -100..100) { "ends must be within -100..100" }
            for (iv in intervals) require(iv.start <= iv.end) { "each interval must have start <= end" }
        }
    """.trimIndent()

    val SORT_MERGE = """
        fun solve(intervals: List<Interval>): List<Interval> {
            val out = mutableListOf<Interval>()
            if (intervals.isEmpty()) {
                return out
            }
            val sorted = sortedByStart(intervals)
            var curStart = sorted[0].start
            var curEnd = sorted[0].end
            for (iv in sorted) {
                if (iv.start <= curEnd) {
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

    /** [SORT_MERGE] with every local renamed: the same implementation. */
    val SORT_MERGE_RENAMED = SORT_MERGE
        .replace("curStart", "lo")
        .replace("curEnd", "hi")
        .replace("sorted", "ordered")
        .replace("orderedByStart", "sortedByStart")
        .replace("val out", "val merged")
        .replace("return out", "return merged")
        .replace("out.add", "merged.add")

    val STACK = """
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

    val STRICT = """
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

    /** A distinct variant number [k]: [STACK] with one extra constant, so no two normalise alike. */
    fun padded(k: Int): String = STACK.replace("    val sorted = sortedByStart(intervals)", "    val pad = $k\n    val sorted = sortedByStart(intervals)")

    const val OVERLAPPING = """{"values":[{"type":"intervals","items":[{"start":1,"end":3},{"start":2,"end":4}]}]}"""
    const val TOUCHING = """{"values":[{"type":"intervals","items":[{"start":0,"end":1},{"start":1,"end":2}]}]}"""
    const val EMPTY = """{"values":[{"type":"intervals","items":[]}]}"""

    fun request(count: Int = 3, statement: String = STATEMENT): AgentRequest.Foundry = AgentRequest.Foundry(statement, SCHEMA, CONTRACT, count, TITLE, RETURN_TYPE)

    /** The 0-lane draft the agent starts from. */
    fun draft(): CompiledCase = when (val r = CaseFixtures.engine.compileFoundryDraft(FoundryAgent.draftSpec(TITLE, STATEMENT, SCHEMA, CONTRACT))) {
        is CompileOutcome.Success -> r.case
        is CompileOutcome.Failure -> error("The Foundry draft does not compile: ${r.diagnostics}")
    }

    private var callIds = 0

    private fun call(tool: String, argsJson: String) = RecordedToolCall("foundry_${++callIds}", tool, argsJson)

    fun turn(text: String?, vararg calls: RecordedToolCall): Message.Assistant = AssistantCodec.build(text, calls.toList(), inputTokens = 200, outputTokens = 60)

    fun readCase() = call(ReadCaseTool.NAME, ToolJson.json.encodeToString(ReadCaseTool.Args.serializer(), ReadCaseTool.Args()))

    fun compile(source: String) = call(CompileKiteTool.NAME, ToolJson.json.encodeToString(CompileKiteTool.Args.serializer(), CompileKiteTool.Args(source)))

    fun probe(json: String) = call(RunProbeTool.NAME, ToolJson.json.encodeToString(RunProbeTool.Args.serializer(), RunProbeTool.Args(json)))

    fun submit(label: String, source: String, rationale: String = "A different approach: $label.") = call(
        SubmitVariantTool.NAME,
        ToolJson.json.encodeToString(SubmitVariantTool.Args.serializer(), SubmitVariantTool.Args(label, source, rationale)),
    )

    /** Ten tool calls in eleven turns: read, then each variant compiled (two probed while staged) and submitted. */
    fun happy(): List<Message.Assistant> = listOf(
        turn("Reading the contract first.", readCase()),
        turn("Variant 1, plain and readable.", compile(SORT_MERGE)),
        turn(null, probe(OVERLAPPING)),
        turn(null, probe(EMPTY)),
        turn(null, submit("Sort + merge", SORT_MERGE)),
        turn("Variant 2, optimised for speed.", compile(STACK)),
        turn(null, probe(TOUCHING)),
        turn(null, submit("In-place stack", STACK)),
        turn("Variant 3, defensive.", compile(STRICT)),
        turn(null, submit("Strict overlap", STRICT)),
        turn("Submitted three variants."),
    )

    /** Like [happy], but the model answers in text after two variants and is nudged into the third. */
    fun earlyAnswer(): List<Message.Assistant> = listOf(
        turn(null, readCase()),
        turn(null, compile(SORT_MERGE)),
        turn(null, submit("Sort + merge", SORT_MERGE)),
        turn(null, compile(STACK)),
        turn(null, submit("In-place stack", STACK)),
        turn("Two variants should be enough."),
        turn(null, compile(STRICT)),
        turn(null, submit("Strict overlap", STRICT)),
        turn("Done."),
    )
}
