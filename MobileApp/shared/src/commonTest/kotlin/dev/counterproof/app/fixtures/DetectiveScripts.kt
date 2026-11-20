package dev.counterproof.app.fixtures

import ai.koog.prompt.message.Message
import dev.counterproof.app.ai.executor.AssistantCodec
import dev.counterproof.app.ai.executor.RecordedToolCall
import dev.counterproof.app.ai.tools.FirstDivergenceTool
import dev.counterproof.app.ai.tools.InspectValueTool
import dev.counterproof.app.ai.tools.ReadCaseTool
import dev.counterproof.app.ai.tools.SeekStepTool
import dev.counterproof.app.ai.tools.SliceTool
import dev.counterproof.app.ai.tools.SubmitReportTool
import dev.counterproof.app.ai.tools.ToolJson
import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue

/**
 * Scripted Detective model turns on `longest-run`'s witness `[0, 0]` (zero network): the Suspect's lane 0 diverges at
 * step 4 on line 5 (`if (a[i] >= a[i - 1])`), whose causal slice holds lines 4 and 5.
 */
object DetectiveScripts {
    const val CASE = "longest-run"
    val WITNESS_PROBE = Probe(ProbeValue.IntArrV(listOf(0, 0)))

    private var callIds = 0

    private fun call(tool: String, argsJson: String) = RecordedToolCall("detective_${++callIds}", tool, argsJson)

    fun turn(text: String?, vararg calls: RecordedToolCall): Message.Assistant = AssistantCodec.build(text, calls.toList(), inputTokens = 120, outputTokens = 30)

    fun readCase() = call(ReadCaseTool.NAME, ToolJson.json.encodeToString(ReadCaseTool.Args.serializer(), ReadCaseTool.Args()))

    fun firstDivergence() = call(FirstDivergenceTool.NAME, ToolJson.json.encodeToString(FirstDivergenceTool.Args.serializer(), FirstDivergenceTool.Args()))

    fun slice(lane: Int = 0) = call(SliceTool.NAME, ToolJson.json.encodeToString(SliceTool.Args.serializer(), SliceTool.Args(lane)))

    fun seek(step: Long, lane: Int = 0) = call(SeekStepTool.NAME, ToolJson.json.encodeToString(SeekStepTool.Args.serializer(), SeekStepTool.Args(lane, step)))

    fun inspect(step: Long, name: String, lane: Int = 0) = call(InspectValueTool.NAME, ToolJson.json.encodeToString(InspectValueTool.Args.serializer(), InspectValueTool.Args(lane, step, name)))

    /** A report that passes checking: root cause line 5, evidence at steps 3 (line 4) and 4 (line 5). */
    fun submit(rootCauseLine: Int = 5, evidence: List<SubmitReportTool.EvidenceArg> = GOOD_EVIDENCE) = call(
        SubmitReportTool.NAME,
        ToolJson.json.encodeToString(
            SubmitReportTool.Args.serializer(),
            SubmitReportTool.Args(0, rootCauseLine, SUMMARY, evidence, FIX),
        ),
    )

    const val SUMMARY = "The Suspect treats equal neighbours as increasing, so [0, 0] grows the run to 2."
    const val FIX = "Compare strictly: a[i] > a[i - 1]."
    val GOOD_EVIDENCE = listOf(
        SubmitReportTool.EvidenceArg(3, 4, "i = 1"),
        SubmitReportTool.EvidenceArg(4, 5, "a[1] = 0 and a[0] = 0, so the branch is taken"),
    )

    /** read_case, first_divergence, slice, inspect_value, submit_report, then a closing message. */
    fun happy(name: String = "a[i]"): List<Message.Assistant> = listOf(
        turn("Reading the case.", readCase()),
        turn(null, firstDivergence()),
        turn(null, slice()),
        turn(null, inspect(4, name)),
        turn(null, submit()),
        turn("Line 5 compares with >= instead of >."),
    )

    /** A stored witness of [CASE] whose minimal probe is [WITNESS_PROBE]. */
    fun witness(id: String = "w-detective", createdAt: Long = 0L) = Witness(
        id = id,
        caseId = CASE,
        sessionId = null,
        probe = WITNESS_PROBE,
        minimalProbe = WITNESS_PROBE,
        isMinimal = true,
        splitKind = SplitKind.OUTPUT,
        partitionSignature = "0|1",
        reductionEvaluations = 0,
        createdAt = createdAt,
    )
}
