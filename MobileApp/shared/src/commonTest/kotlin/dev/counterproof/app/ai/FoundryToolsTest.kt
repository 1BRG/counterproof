package dev.counterproof.app.ai

import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.FoundryAgent
import dev.counterproof.app.ai.tools.CompileKiteTool
import dev.counterproof.app.ai.tools.FoundrySupport
import dev.counterproof.app.ai.tools.ReadCaseTool
import dev.counterproof.app.ai.tools.RunProbeTool
import dev.counterproof.app.ai.tools.SubmitVariantTool
import dev.counterproof.app.ai.tools.foundryTools
import dev.counterproof.app.ai.workspace.AgentBudget
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.ai.workspace.StagedVariant
import dev.counterproof.app.ai.workspace.WorkspaceMode
import dev.counterproof.app.engine.casefile.CaseCompiler
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.kite.CompileResult
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.Partition
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.FoundryScripts
import dev.counterproof.app.fixtures.FoundryScripts.CONTRACT
import dev.counterproof.app.fixtures.FoundryScripts.SCHEMA
import dev.counterproof.app.fixtures.FoundryScripts.SORT_MERGE
import dev.counterproof.app.fixtures.FoundryScripts.STACK
import dev.counterproof.app.fixtures.FoundryScripts.STATEMENT
import dev.counterproof.app.fixtures.FoundryScripts.STRICT
import dev.counterproof.app.fixtures.FoundryScripts.TITLE
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Blueprint Section 6.2: the Foundry's tools on the merge-intervals draft, which starts with no lanes. `compile_kite`
 * stages a candidate that `run_probe` runs beside the submitted variants; `submit_variant` adds lanes mechanically and
 * rejects bad sources, signature mismatches, renamed duplicates and an eighth lane. The engine's draft facade runs 0-
 * and 1-lane cases cleanly while `BenchEngine.compile` still demands two variants.
 */
class FoundryToolsTest {
    private val engine = CaseFixtures.engine

    private fun workspace(requested: Int = 3, events: MutableList<AgentEvent> = mutableListOf()): AgentWorkspace = AgentWorkspace(engine, FoundryScripts.draft(), AgentBudget(maxToolCalls = 200), deidentifier = null, mode = WorkspaceMode.Live) { events += it }
        .also { it.requestedVariants = requested }

    private suspend fun AgentWorkspace.readCase() = ReadCaseTool(this).execute(ReadCaseTool.Args())

    private suspend fun AgentWorkspace.compile(source: String) = CompileKiteTool(this).execute(CompileKiteTool.Args(source))

    private suspend fun AgentWorkspace.probe(json: String) = RunProbeTool(this).execute(RunProbeTool.Args(json))

    private suspend fun AgentWorkspace.submit(label: String, source: String, rationale: String = "Another approach.") = SubmitVariantTool(this).execute(SubmitVariantTool.Args(label, source, rationale))

    @Test
    fun `the engine compiles Foundry drafts of 0 and 1 lanes and runs them, while compile stays strict`() {
        val empty = FoundryScripts.draft()
        assertEquals(0, empty.lanes.size)
        assertEquals(ClaimKind.ARBITRATE, empty.claim.kind)
        val probe = Probe(ProbeValue.IntervalsV(listOf(IntervalV(1, 3))))
        val none = engine.run(empty, probe)
        assertIs<ContractResult.Ok>(none.contract)
        assertTrue(none.lanes.isEmpty())
        assertEquals(Partition.Empty, none.partition)
        assertTrue(none.partition.isUnanimous)
        assertNull(none.split)
        assertIs<ContractResult.Violation>(engine.run(empty, Probe(ProbeValue.IntervalsV(listOf(IntervalV(5, 1))))).contract)

        val oneSpec = FoundryAgent.draftSpec(TITLE, STATEMENT, SCHEMA, CONTRACT, lanes = listOf("Sort + merge" to SORT_MERGE))
        val one = assertIs<CompileOutcome.Success>(engine.compileFoundryDraft(oneSpec)).case
        val single = engine.run(one, probe, session = engine.session(one))
        assertEquals(1, single.lanes.size)
        assertNotNull(single.lanes.single().result)
        assertTrue(single.lanes.single().steps > 0 && single.lanes.single().fuel > 0)
        assertNull(single.split)

        val strict = assertIs<CompileOutcome.Failure>(engine.compile(oneSpec))
        assertTrue(strict.diagnostics.any { "at least two VARIANT lanes" in it.diagnostic.message }, strict.toString())
        val twoSpec = FoundryAgent.draftSpec(TITLE, STATEMENT, SCHEMA, CONTRACT, lanes = listOf("A" to SORT_MERGE, "B" to STRICT), id = "foundry-merge")
        assertIs<CompileOutcome.Success>(engine.compile(twoSpec))

        val refute = oneSpec.copy(manifest = oneSpec.manifest.copy(claim = ClaimKind.REFUTE))
        assertIs<CompileOutcome.Failure>(engine.compileFoundryDraft(refute))
        val badReturn = FoundryAgent.draftSpec(TITLE, STATEMENT, SCHEMA, CONTRACT, lanes = listOf("A" to SORT_MERGE, "B" to "fun solve(intervals: List<Interval>): Int {\n    return 0\n}"))
        assertIs<CompileOutcome.Failure>(engine.compileFoundryDraft(badReturn))
        assertIs<CompileResult.Success>(engine.compileKite(SORT_MERGE))
        assertIs<CompileResult.Failure>(engine.compileKite("fun solve( {"))
    }

    @Test
    fun `the registry holds the five Foundry tools in prompt order with their argument shapes`() {
        val registry = foundryTools(workspace())
        assertEquals(listOf("read_case", "compile_kite", "check_contract", "run_probe", "submit_variant"), registry.tools.map { it.name })
        fun required(name: String) = registry.tools.first { it.name == name }.descriptor.requiredParameters.map { it.name }
        assertEquals(listOf("source"), required(CompileKiteTool.NAME))
        assertEquals(listOf("label", "source", "rationale"), required(SubmitVariantTool.NAME))
    }

    @Test
    fun `read_case on the empty draft shows the expected signature, schema, contract and no lanes`() = runTest {
        val ws = workspace()
        val text = ws.readCase()
        assertTrue(text.startsWith("case: $TITLE (ARBITRATE)"), text)
        assertTrue("statement: $STATEMENT" in text, text)
        assertTrue("signature: fun solve(intervals: List<Interval>): <return type>" in text, text)
        assertTrue("intervals: \"intervals\", 0..32 items" in text, text)
        assertTrue("example probe: {" in text, text)
        assertTrue("1| fun contract(intervals: List<Interval>) {" in text, text)
        assertTrue("variants: 0 of 3 submitted" in text, text)
        assertTrue(text.endsWith(ReadCaseTool.NO_LANES), text)

        ws.expectedReturnType = FoundryScripts.RETURN_TYPE
        assertTrue("signature: fun solve(intervals: List<Interval>): List<Interval>" in ws.readCase())

        val probed = ws.probe(FoundryScripts.OVERLAPPING)
        assertTrue(probed.startsWith("valid: yes\nlanes: none yet"), probed)
        assertTrue("split: no" in probed, probed)
    }

    @Test
    fun `compile_kite answers OK and stages the candidate, so run_probe runs it before it is submitted`() = runTest {
        val ws = workspace()
        val ok = ws.compile(SORT_MERGE)
        assertTrue(ok.startsWith("${CompileKiteTool.OK} fun solve(intervals: List<Interval>): List<Interval>"), ok)
        assertTrue("run_probe now runs this candidate as lane 0 (draft) beside 0 submitted variant(s)" in ok, ok)
        val staged = assertNotNull(ws.stagedVariant)
        assertEquals(1, assertNotNull(staged.compiled).lanes.size)
        assertEquals(0, ws.case.lanes.size, "staging never changes the workspace case")

        val probed = ws.probe(FoundryScripts.OVERLAPPING)
        assertTrue("lane 0 (${StagedVariant.DRAFT_LABEL}): " in probed, probed)
        assertEquals(1, ws.probesTried)

        // With one variant submitted, the staged candidate runs beside it and the split shows.
        assertTrue(ws.submit("Sort + merge", SORT_MERGE).startsWith("${SubmitVariantTool.ACCEPTED} 0"))
        assertNull(ws.stagedVariant, "submitting clears the staged candidate")
        ws.compile(STRICT)
        val split = ws.probe(FoundryScripts.TOUCHING)
        assertTrue("lane 0 (Sort + merge): " in split && "lane 1 (draft): " in split, split)
        assertTrue("split: yes, lanes 0 vs 1 disagree" in split, split)
    }

    @Test
    fun `compile_kite reports syntax, signature and return type problems as line and column diagnostics`() = runTest {
        val ws = workspace()
        ws.compile(SORT_MERGE)
        val syntax = ws.compile("fun solve(intervals: List<Interval>): List<Interval> {\n    val x = \n}")
        assertTrue(syntax.startsWith("ERROR: compile failed with"), syntax)
        assertTrue(syntax.lines().drop(1).all { Regex("""\d+:\d+ .+""").matches(it) || it.startsWith("…") }, syntax)
        assertNull(ws.stagedVariant, "a failed compile clears the staged candidate")

        val many = (1..14).joinToString("\n", prefix = "fun solve(intervals: List<Interval>): Int {\n", postfix = "\n    return 0\n}") { "    val v$it = missing$it" }
        val capped = ws.compile(many)
        assertTrue(capped.startsWith("ERROR: compile failed with"), capped)
        assertTrue(capped.lines().size <= FoundrySupport.MAX_DIAGNOSTICS + 2, capped)

        val wrongParams = ws.compile("fun solve(a: IntArray): Int {\n    return a.size\n}")
        assertTrue(wrongParams.startsWith("ERROR: 1:1 fun solve takes (IntArray) but the contract takes (List<Interval>)"), wrongParams)
        val unit = ws.compile("fun solve(intervals: List<Interval>) {\n}")
        assertTrue("must return a value" in unit, unit)
        val missing = ws.compile("fun helper(x: Int): Int {\n    return x\n}")
        assertTrue(missing.startsWith("ERROR: 1:1 define fun solve(intervals: List<Interval>)"), missing)

        ws.expectedReturnType = FoundryScripts.RETURN_TYPE
        val wrongReturn = ws.compile("fun solve(intervals: List<Interval>): Int {\n    return intervals.size\n}")
        assertTrue("returns Int but every variant must return List<Interval>" in wrongReturn, wrongReturn)
    }

    @Test
    fun `submit_variant adds lanes side by side, fixes the return type and names the next persona`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val ws = workspace(requested = 3, events = events)
        val first = ws.submit("Sort + merge", SORT_MERGE, "Plain and readable.")
        assertEquals("${SubmitVariantTool.ACCEPTED} 0\nNext variant (2 of 3) persona: optimised for speed", first)
        assertEquals(1, ws.case.lanes.size)
        assertEquals("Sort + merge", ws.case.lanes[0].label)
        assertEquals(FoundryScripts.RETURN_TYPE, ws.expectedReturnType)
        assertEquals(AgentEvent.VariantSubmitted(0, "Sort + merge", "Plain and readable.", SORT_MERGE), events.filterIsInstance<AgentEvent.VariantSubmitted>().single())

        assertTrue(ws.submit("In-place stack", STACK).startsWith("${SubmitVariantTool.ACCEPTED} 1\nNext variant (3 of 3) persona: defensive"))
        val last = ws.submit("Strict overlap", STRICT)
        assertTrue(last.startsWith("${SubmitVariantTool.ACCEPTED} 2\nAll 3 requested variants are submitted"), last)
        assertEquals(listOf(0, 1, 2), ws.variants.map { it.lane })

        val probed = ws.probe(FoundryScripts.TOUCHING)
        assertTrue("lane 0 (Sort + merge)" in probed && "lane 1 (In-place stack)" in probed && "lane 2 (Strict overlap)" in probed, probed)
        assertTrue("split: yes, lanes 0,1 vs 2 disagree" in probed, probed)
        val recording = ws.buildRecording(FoundryAgent.NAME, "anthropic", "m", "in", "out", foundrySeed = null)
        assertNull(recording.variants, "only a Foundry recording (with its seed) embeds variants")
    }

    @Test
    fun `submit_variant rejects blanks, bad sources, mismatches, renamed duplicates and an eighth lane`() = runTest {
        val ws = workspace(requested = 7)
        assertEquals("${SubmitVariantTool.REJECTED} the label is blank", ws.submit(" ", SORT_MERGE))
        assertEquals("${SubmitVariantTool.REJECTED} the rationale is blank", ws.submit("A", SORT_MERGE, rationale = ""))
        assertTrue(ws.submit("A", "fun solve( {").startsWith("${SubmitVariantTool.REJECTED} compile failed with"))
        assertTrue(ws.submit("A", "fun solve(a: IntArray): Int {\n    return 0\n}").startsWith("${SubmitVariantTool.REJECTED} 1:1 fun solve takes (IntArray)"))
        assertTrue(ws.variants.isEmpty())

        assertTrue(ws.submit("Sort + merge", SORT_MERGE).startsWith(SubmitVariantTool.ACCEPTED))
        val intReturn = ws.submit("Count", "fun solve(intervals: List<Interval>): Int {\n    return intervals.size\n}")
        assertTrue("every variant must return List<Interval>" in intReturn, intReturn)
        assertEquals(
            "${SubmitVariantTool.REJECTED} duplicate of lane 0 (same implementation with renamed variables)",
            ws.submit("Renamed", FoundryScripts.SORT_MERGE_RENAMED),
        )
        assertTrue(ws.submit("sort + MERGE", STACK).startsWith("${SubmitVariantTool.REJECTED} lane 0 is already labelled Sort + merge"))
        assertEquals(1, ws.case.lanes.size)

        for (k in 1 until CaseCompiler.MAX_LANES) assertTrue(ws.submit("Pad $k", FoundryScripts.padded(k)).startsWith(SubmitVariantTool.ACCEPTED), "variant $k")
        assertEquals(CaseCompiler.MAX_LANES, ws.case.lanes.size)
        val eighth = ws.submit("Strict overlap", STRICT)
        assertEquals("${SubmitVariantTool.REJECTED} the case already has 7 lanes, the most a case can hold", eighth)

        // A full case still compiles candidates, but no lane is left to stage them in.
        val ok = ws.compile(STRICT)
        assertTrue(ok.startsWith(CompileKiteTool.OK) && "staged:" !in ok, ok)
        assertNull(assertNotNull(ws.stagedVariant).compiled)
        assertFalse("draft" in ws.probe(FoundryScripts.EMPTY))
    }
}
