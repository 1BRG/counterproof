package dev.counterproof.app.ai

import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.tools.FirstDivergenceTool
import dev.counterproof.app.ai.tools.ForkTool
import dev.counterproof.app.ai.tools.InspectValueTool
import dev.counterproof.app.ai.tools.SeekStepTool
import dev.counterproof.app.ai.tools.SliceTool
import dev.counterproof.app.ai.tools.SubmitReportTool
import dev.counterproof.app.ai.tools.SubmitReportTool.EvidenceArg
import dev.counterproof.app.ai.tools.TraceToolSupport
import dev.counterproof.app.ai.tools.detectiveTools
import dev.counterproof.app.ai.workspace.AgentBudget
import dev.counterproof.app.ai.workspace.AgentSource
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.ai.workspace.EvidenceItem
import dev.counterproof.app.ai.workspace.WorkspaceMode
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Blueprint Section 6.2: the Detective's six trace tools on real bundled cases, recorded on each case's reference
 * witness, plain and de-identified. Sealed lanes are refused like a person is; every line is the one `read_case`
 * showed; every name is agent-facing; `submit_report` is checked mechanically and stores human-visible lines.
 */
class DetectiveToolsTest {
    private suspend fun workspace(
        id: String,
        deidentify: Boolean = false,
        probe: Probe? = null,
        events: MutableList<AgentEvent> = mutableListOf(),
    ): AgentWorkspace {
        val spec = CaseFixtures.loadSpec(id)
        val case = CaseFixtures.compile(spec)
        val deidentifier = if (deidentify) AgentRunner.deidentifierFor(spec) else null
        val ws = AgentWorkspace(CaseFixtures.engine, case, AgentBudget(maxToolCalls = 200), deidentifier, WorkspaceMode.Live) { events += it }
        ws.forensic = CaseFixtures.engine.record(case, probe ?: assertNotNull(spec.manifest.referenceWitness))
        return ws
    }

    private suspend fun AgentWorkspace.firstDivergence() = FirstDivergenceTool(this).execute(FirstDivergenceTool.Args())

    private suspend fun AgentWorkspace.slice(lane: Int) = SliceTool(this).execute(SliceTool.Args(lane))

    private suspend fun AgentWorkspace.seek(lane: Int, step: Long) = SeekStepTool(this).execute(SeekStepTool.Args(lane, step))

    private suspend fun AgentWorkspace.inspect(lane: Int, step: Long, name: String) = InspectValueTool(this).execute(InspectValueTool.Args(lane, step, name))

    private suspend fun AgentWorkspace.fork(lane: Int, step: Long, name: String, value: Long) = ForkTool(this).execute(ForkTool.Args(lane, step, name, value))

    private suspend fun AgentWorkspace.submit(
        lane: Int = 0,
        rootCauseLine: Int = 5,
        evidence: List<EvidenceArg> = listOf(EvidenceArg(4, 5, "a[1] = 0 and a[0] = 0, so the comparison holds")),
        summary: String = "Equal neighbours count as increasing.",
        fix: String = "Use a[i] > a[i - 1].",
    ) = SubmitReportTool(this).execute(SubmitReportTool.Args(lane, rootCauseLine, summary, evidence, fix))

    @Test
    fun `the registry holds the seven Detective tools in prompt order with their argument shapes`() = runTest {
        val registry = detectiveTools(workspace("longest-run"))
        assertEquals(
            listOf("read_case", "first_divergence", "slice", "seek_step", "inspect_value", "fork", "submit_report"),
            registry.tools.map { it.name },
        )
        fun required(name: String) = registry.tools.first { it.name == name }.descriptor.requiredParameters.map { it.name }
        assertEquals(emptyList(), required(FirstDivergenceTool.NAME))
        assertEquals(listOf("lane", "step", "name"), required(InspectValueTool.NAME))
        assertEquals(listOf("lane", "step", "name", "value"), required(ForkTool.NAME))
        assertEquals(listOf("lane", "rootCauseLine", "summary", "evidence", "suggestedFix"), required(SubmitReportTool.NAME))
    }

    @Test
    fun `first_divergence reports an aligned split in display lines and says when lanes are not aligned`() = runTest {
        val aligned = workspace("longest-run").firstDivergence()
        assertEquals(
            "first divergence of lanes 0 and 1\nlane 0 (Suspect): step 4, line 5\nlane 1 (Reference): step 4, line 5\nwhat: took different branches at line 5",
            aligned,
        )
        assertEquals(aligned, workspace("longest-run", deidentify = true).firstDivergence())

        // A different statement in a sealed Reference is never quoted; a visible one is, in agent-facing names.
        val sealedQuote = workspace("first-occurrence").firstDivergence()
        assertTrue("ran different statements: `while (lo <= hi)` (line 4) vs `sealed` (line 4)" in sealedQuote, sealedQuote)
        assertFalse("found" in sealedQuote, sealedQuote)
        val deidentified = workspace("first-occurrence", deidentify = true).firstDivergence()
        assertTrue("`while (v3 <= v4)` (line 4) vs `sealed`" in deidentified, deidentified)
        val visible = workspace("min-coins", deidentify = true).firstDivergence()
        assertTrue("what: v2 = [7, 7, 7, 7, 7, 7, 7] vs [20, 20, 20, 20, 20, 20, 20]" in visible, visible)

        assertEquals(FirstDivergenceTool.NOT_ALIGNED, workspace("midpoint-overflow").firstDivergence())
        assertEquals(FirstDivergenceTool.NOT_ALIGNED, workspace("midpoint-overflow", deidentify = true).firstDivergence())
    }

    /**
     * Audit 11: the visible lane's statement may hold a backtick (a `'`'` literal). Splitting quotes on backticks then
     * paired the wrong text with the sealed lane and printed the sealed statement's tail. The whole sentence is parsed.
     */
    @Test
    fun `a backtick in the visible statement never exposes the sealed lane's statement`() = runTest {
        val ws = workspace("first-occurrence")
        assertTrue(ws.case.lanes[1].sealed)
        val raw = "ran different statements: `if (c == '`') {` (line 3) vs `return found` (line 4)"

        val text = TraceToolSupport.divergenceText(ws, raw, laneA = 0, laneB = 1)

        assertEquals("ran different statements: `if (c == '`') {` (line 3) vs `sealed` (line 4)", text)
        assertFalse("found" in text, text)
    }

    @Test
    fun `slice shows steps, display lines and causal inputs in agent names, and refuses a sealed lane`() = runTest {
        val plain = workspace("longest-run")
        assertEquals("lane 0 causal slice from step 4 (line 5)\nsteps: 2 of 7: 3-4\nlines: 4, 5\ninputs: a.size, a[0], a[1]", plain.slice(0))
        assertEquals("ERROR: lane 1 is sealed", plain.slice(1))
        assertTrue(plain.slice(7).startsWith("ERROR: lane 7 does not exist"))
        val deidentified = workspace("longest-run", deidentify = true).slice(0)
        assertTrue(deidentified.endsWith("inputs: p1.size, p1[0], p1[1]"), deidentified)

        val midpoint = workspace("midpoint-overflow", deidentify = true).slice(0)
        assertEquals("lane 0 causal slice from step 1 (line 2)\nsteps: 1 of 1: 1\nlines: 2\ninputs: p1, p2", midpoint)

        // Without a forensic recording no trace tool runs.
        val bare = AgentWorkspace(CaseFixtures.engine, CaseFixtures.longestRun(), AgentBudget(), null, WorkspaceMode.Live) {}
        assertEquals(TraceToolSupport.NO_TRACE, bare.slice(0))
    }

    @Test
    fun `seek_step shows the line, writes and locals, renamed when de-identified, and refuses bad steps`() = runTest {
        val plain = workspace("longest-run")
        assertEquals("lane 0, step 0 of 7: before the first statement\nlocals: a = [0, 0]", plain.seek(0, 0))
        assertEquals(
            "lane 0, step 5 of 7: line 6, in solve (call depth 1)\n  6| run++\nwrote: run = 2\nlocals: a = [0, 0], best = 1, run = 2*, i = 1",
            plain.seek(0, 5),
        )
        val last = plain.seek(0, 7)
        assertTrue("  12| return best" in last && "returns: 2" in last, last)
        assertEquals("ERROR: step 8 is outside 0..7 of lane 0", plain.seek(0, 8))
        assertEquals("ERROR: step -1 is outside 0..7 of lane 0", plain.seek(0, -1))
        assertEquals("ERROR: lane 1 is sealed", plain.seek(1, 3))

        val deidentified = workspace("longest-run", deidentify = true).seek(0, 5)
        assertEquals("lane 0, step 5 of 7: line 6, in solve (call depth 1)\n  6| v3++\nwrote: v3 = 2\nlocals: p1 = [0, 0], v2 = 1, v3 = 2*, v4 = 1", deidentified)
    }

    @Test
    fun `inspect_value reads scalars and elements with their last five writes up to the step`() = runTest {
        val plain = workspace("longest-run")
        assertEquals("lane 0, step 7: run = 2\nlast writes up to step 7: step 2 (line 3) = 1, step 5 (line 6) = 2", plain.inspect(0, 7, "run"))
        assertEquals("lane 0, step 4: run = 1\nlast writes up to step 4: step 2 (line 3) = 1", plain.inspect(0, 4, "run"))
        assertEquals("lane 0, step 4: a[i] = 0\nno writes up to step 4 (set from the input or never written)", plain.inspect(0, 4, "a[i]"))
        assertTrue(plain.inspect(0, 7, "i").startsWith("ERROR: i is not in scope at step 7"), "i is out of scope after the loop")
        assertTrue(plain.inspect(0, 4, "a[9]").startsWith("ERROR: a[9] is not in scope"))
        assertEquals("ERROR: lane 1 is sealed", plain.inspect(1, 4, "run"))

        // De-identified: agent names in and out; an original name the agent was never shown is unknown.
        val deidentified = workspace("longest-run", deidentify = true)
        assertEquals("lane 0, step 4: p1[v4] = 0\nno writes up to step 4 (set from the input or never written)", deidentified.inspect(0, 4, "p1[v4]"))
        assertEquals("lane 0, step 7: v3 = 2\nlast writes up to step 7: step 2 (line 3) = 1, step 5 (line 6) = 2", deidentified.inspect(0, 7, "v3"))
        assertTrue(deidentified.inspect(0, 7, "run").startsWith("ERROR: run is not in scope"))

        // An array cell: a bulk fill, then its own write; a loop variable keeps only its last five writes.
        val coins = workspace("min-coins")
        assertEquals("lane 0, step 30: dp[0] = 0\nlast writes up to step 30: step 2 (line 3) = 7, step 3 (line 4) = 0", coins.inspect(0, 30, "dp[0]"))
        assertEquals(
            "lane 0, step 30: x = 5\nlast writes up to step 30: step 4 (line 5) = 1, step 9 (line 5) = 2, step 14 (line 5) = 3, step 20 (line 5) = 4, step 26 (line 5) = 5",
            coins.inspect(0, 30, "x"),
        )
        assertTrue(workspace("min-coins", deidentify = true).inspect(0, 30, "v2[0]").endsWith("step 2 (line 3) = 7, step 3 (line 4) = 0"))
    }

    @Test
    fun `recentWrites on a recorded lane is read-only and stops at the step`() = runTest {
        val ws = workspace("min-coins")
        val lane = assertNotNull(ws.forensic?.lane(0))
        val hash = lane.run.traceHash
        assertEquals(listOf(2L to "7", 3L to "0"), lane.recentWrites("dp[0]", lane.steps))
        assertEquals(listOf(2L to "7"), lane.recentWrites("dp[0]", 2))
        val six = lane.recentWrites("dp[6]", lane.steps)
        assertEquals(listOf("7", "2"), six.map { it.second })
        assertTrue(six[1].first > 30)
        assertEquals(emptyList(), lane.recentWrites("dp[0]", 0))
        assertEquals(emptyList(), lane.recentWrites("nope", lane.steps))
        assertEquals(1, lane.recentWrites("x", 30, limit = 1).size)
        assertEquals(hash, lane.run.traceHash)
        assertEquals(1, Kite.VM_VERSION)
    }

    @Test
    fun `fork reports whether one value decides the outcome and rejects what it cannot write`() = runTest {
        val plain = workspace("longest-run")
        assertEquals(
            "fork of lane 0 at step 3: run = 0\noutcome changed: yes\noriginal: 2, steps 7\nforked: 1, steps 7",
            plain.fork(0, 3, "run", 0),
        )
        assertTrue("outcome changed: no" in plain.fork(0, 3, "a[1]", 5))
        assertEquals("ERROR: a holds a IntArray; fork writes numbers, booleans and chars only", plain.fork(0, 3, "a", 0))
        assertTrue(plain.fork(0, 3, "zz", 0).startsWith("ERROR: zz is not a local"))
        assertEquals("ERROR: lane 1 is sealed", plain.fork(1, 3, "run", 0))
        assertEquals("ERROR: step 99 is outside 0..7 of lane 0", plain.fork(0, 99, "run", 0))

        val deidentified = workspace("longest-run", deidentify = true)
        assertTrue("outcome changed: yes" in deidentified.fork(0, 3, "v3", 0))
        assertTrue(deidentified.fork(0, 3, "run", 0).startsWith("ERROR:"))
    }

    @Test
    fun `submit_report is rejected unless every cited step exists and every cited line lies in the slice`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val ws = workspace("longest-run", events = events)

        assertEquals("REJECTED: lane 1 is sealed", ws.submit(lane = 1))
        assertEquals("REJECTED: lane 4 does not exist (lanes 0..1)", ws.submit(lane = 4))
        assertEquals("REJECTED: the report cites no evidence", ws.submit(evidence = emptyList()))
        assertEquals("REJECTED: the summary is empty", ws.submit(summary = " "))
        assertEquals("REJECTED: the suggested fix is empty", ws.submit(fix = ""))
        assertEquals("REJECTED: root cause line 6 is not in the causal slice of lane 0 (lines 4, 5)", ws.submit(rootCauseLine = 6))
        assertEquals(
            "REJECTED: evidence[1] (step 9, line 5): step 9 does not exist (lane 0 ran steps 1..7)",
            ws.submit(evidence = listOf(EvidenceArg(4, 5, "ok"), EvidenceArg(9, 5, "made up"))),
        )
        assertEquals(
            "REJECTED: evidence[0] (step 0, line 5): step 0 does not exist (lane 0 ran steps 1..7)",
            ws.submit(evidence = listOf(EvidenceArg(0, 5, "before anything ran"))),
        )
        assertEquals(
            "REJECTED: evidence[1] (step 5, line 6): line 6 is not in the causal slice of lane 0 (lines 4, 5)",
            ws.submit(evidence = listOf(EvidenceArg(3, 4, "i = 1"), EvidenceArg(5, 6, "run = 2"))),
        )
        assertNull(ws.report, "a rejected report is never stored")
        assertTrue(events.none { it is AgentEvent.ReportSubmitted })

        assertEquals(SubmitReportTool.ACCEPTED, ws.submit(evidence = listOf(EvidenceArg(3, 4, " i = 1 "), EvidenceArg(4, 5, "a[1] = 0 = a[0]"))))
        val report = assertNotNull(ws.report)
        assertEquals(0, report.lane)
        assertEquals(5, report.rootCauseLine)
        assertEquals(listOf(EvidenceItem(3, 4, "i = 1"), EvidenceItem(4, 5, "a[1] = 0 = a[0]")), report.evidence)
        val event = events.filterIsInstance<AgentEvent.ReportSubmitted>().single()
        assertEquals(5, event.report.rootCauseLine)
        assertEquals(listOf(3L, 4L), event.report.evidence.map { it.step })
    }

    @Test
    fun `an accepted de-identified report stores the lines a person sees`() = runTest {
        val ws = workspace("coins-greedy", deidentify = true)
        val raw = ws.case.spec.laneSources[0]
        val visibleReturn = AgentSource.plain(raw).lines.indexOfFirst { it.trim() == "return count" } + 1
        val recorded = assertNotNull(ws.forensic?.lane(0))
        val citable = TraceToolSupport.citableLines(ws, recorded)
        val agentSource = ws.laneSource(0)
        val agentReturn = citable.first { agentSource.lines[it - 1].trim().startsWith("return ") && "f1" !in agentSource.lines[it - 1] }
        val step = recorded.steps

        val answer = SubmitReportTool(ws).execute(
            SubmitReportTool.Args(0, agentReturn, "Greedy takes the largest coin first.", listOf(EvidenceArg(step, agentReturn, "returns 3")), "Use the DP."),
        )
        assertEquals(SubmitReportTool.ACCEPTED, answer)
        val report = assertNotNull(ws.report)
        assertEquals(visibleReturn, report.rootCauseLine)
        assertEquals(visibleReturn, report.evidence.single().line)
        assertEquals(25, visibleReturn, "the //@target line above it is not shown to a person")
    }
}
