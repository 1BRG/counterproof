package dev.counterproof.app.ai

import dev.counterproof.app.ai.agents.AgentEvent
import dev.counterproof.app.ai.agents.AgentRunner
import dev.counterproof.app.ai.tools.ApplyBrushTool
import dev.counterproof.app.ai.tools.CheckContractTool
import dev.counterproof.app.ai.tools.ReadCaseTool
import dev.counterproof.app.ai.tools.ReduceWitnessTool
import dev.counterproof.app.ai.tools.RunProbeTool
import dev.counterproof.app.ai.tools.SubmitWitnessTool
import dev.counterproof.app.ai.tools.ToolJson
import dev.counterproof.app.ai.tools.adversaryTools
import dev.counterproof.app.ai.workspace.AgentBudget
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.ai.workspace.WorkspaceMode
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Blueprint Section 6.2: every Adversary tool on real bundled cases, with valid, malformed, out-of-contract, sealed,
 * de-identified and over-budget calls. Tools never throw; errors start with `ERROR:`; agents see what a person sees.
 */
class ToolContractTest {
    private suspend fun workspace(
        id: String,
        deidentify: Boolean = false,
        budget: AgentBudget = AgentBudget(),
        events: MutableList<AgentEvent> = mutableListOf(),
    ): AgentWorkspace {
        val spec = CaseFixtures.loadSpec(id)
        val deidentifier = if (deidentify) AgentRunner.deidentifierFor(spec) else null
        return AgentWorkspace(CaseFixtures.engine, CaseFixtures.compile(spec), budget, deidentifier, WorkspaceMode.Live) { events += it }
    }

    private fun ints(vararg v: Int) = ProbeJson.encode(Probe(ProbeValue.IntArrV(v.toList())))

    private fun pair(lo: Int, hi: Int) = ProbeJson.encode(Probe(ProbeValue.IntV(lo), ProbeValue.IntV(hi)))

    private fun strings(s: String, t: String) = ProbeJson.encode(Probe(ProbeValue.StrV(s), ProbeValue.StrV(t)))

    @Test
    fun `the registry holds the six reflection-free tools with their argument shapes`() = runTest {
        val registry = adversaryTools(workspace("longest-run"))
        val names = registry.tools.map { it.name }
        assertEquals(listOf("read_case", "check_contract", "run_probe", "apply_brush", "reduce_witness", "submit_witness"), names)

        val read = registry.tools.first { it.name == ReadCaseTool.NAME }.descriptor
        assertTrue(read.requiredParameters.isEmpty())
        val brush = registry.tools.first { it.name == ApplyBrushTool.NAME }.descriptor
        assertEquals(listOf("param", "brush"), brush.requiredParameters.map { it.name })
        assertEquals(setOf("size", "seed"), brush.optionalParameters.map { it.name }.toSet())
        val submit = registry.tools.first { it.name == SubmitWitnessTool.NAME }.descriptor
        assertEquals(listOf("probe", "explanation"), submit.requiredParameters.map { it.name })
    }

    @Test
    fun `read_case shows the case as a person sees it`() = runTest {
        val ws = workspace("longest-run")
        val text = ReadCaseTool(ws).execute(ReadCaseTool.Args())

        assertTrue(text.length <= AgentWorkspace.MAX_TOOL_OUTPUT, "${text.length}")
        assertTrue("statement: Return the length of the longest strictly increasing run." in text, text)
        assertTrue("signature: fun solve(a: IntArray): Int" in text, text)
        assertTrue("""a: "ints", length 1..64, each -1000..1000""" in text, text)
        assertTrue("""example probe: {"values":[{"type":"ints","values":[0]}]}""" in text, text)
        assertTrue("  a: distinct, sawtooth, sorted-up," in text, "featured brushes first: $text")
        assertTrue("1| fun contract(a: IntArray) {" in text, text)
        // The directive is stripped and the lines renumbered without a gap.
        assertFalse("//@target" in text, text)
        assertFalse("a[i] == a[i - 1]" in text, text)
        assertTrue("5|         if (a[i] >= a[i - 1]) {" in text, text)
        // The sealed Reference's source never appears.
        assertTrue("lane 1 (Reference): <sealed>" in text, text)
        assertFalse("a[i] > a[i - 1]" in text, text)
    }

    @Test
    fun `read_case de-identifies names, strips directives and hides sealed sources`() = runTest {
        val midpoint = ReadCaseTool(workspace("midpoint-overflow", deidentify = true)).execute(ReadCaseTool.Args())
        assertTrue("signature: fun solve(p1: Int, p2: Int): Int" in midpoint, midpoint)
        assertTrue("""  p1: "int", 0..2147483647""" in midpoint, midpoint)
        assertTrue("  p2: max, max-minus-one," in midpoint, midpoint)
        assertTrue("fun contract(p1: Int, p2: Int) {" in midpoint, midpoint)
        assertTrue("return (p1 + p2) / 2" in midpoint, midpoint)
        assertFalse("toLong()" in midpoint, "the directive is gone: $midpoint")
        assertFalse("(hi - lo)" in midpoint || "(p2 - p1)" in midpoint, "the sealed Reference is hidden: $midpoint")

        val hash = ReadCaseTool(workspace("hash-small-mod", deidentify = true)).execute(ReadCaseTool.Args())
        assertTrue("fun f1(p1: String): Long {" in hash, hash)
        assertFalse("hashMod" in hash, hash)
        assertTrue("lane 1 (Reference): <sealed>" in hash, hash)
        assertFalse("return p1 == p2" in hash, hash)
    }

    @Test
    fun `check_contract answers valid or the broken rule with agent-facing names and lines`() = runTest {
        val plain = CheckContractTool(workspace("midpoint-overflow"))
        assertEquals("valid", plain.execute(CheckContractTool.Args(pair(1, 3))))
        assertEquals("invalid: contract line 3: hi must be at least lo", plain.execute(CheckContractTool.Args(pair(5, 3))))
        // The schema is checked before the contract, as on the Bench.
        val negative = plain.execute(CheckContractTool.Args(pair(-1, 3)))
        assertTrue(negative.startsWith("invalid: schema: lo: value -1 is outside 0..2147483647"), negative)

        val masked = CheckContractTool(workspace("midpoint-overflow", deidentify = true))
        assertEquals("invalid: contract line 3: p2 must be at least p1", masked.execute(CheckContractTool.Args(pair(5, 3))))
        val arity = masked.execute(CheckContractTool.Args(ProbeJson.encode(Probe(ProbeValue.IntV(1)))))
        assertTrue(arity.startsWith("ERROR:") && "p1, p2" in arity, arity)

        val run = CheckContractTool(workspace("longest-run", deidentify = true))
        val schema = run.execute(CheckContractTool.Args(ints()))
        assertTrue(schema.startsWith("invalid: schema: p1:"), schema)
        val malformed = run.execute(CheckContractTool.Args("{nope"))
        assertTrue(malformed.startsWith("ERROR: the probe is not ProbeJson"), malformed)
        assertTrue("""{"values":[{"type":"ints","values":[0]}]}""" in malformed, "shows the shape: $malformed")
        val wrongType = run.execute(CheckContractTool.Args("""{"values":[{"type":"int","value":3}]}"""))
        assertTrue(wrongType.startsWith("invalid: schema: p1:"), wrongType)
    }

    @Test
    fun `run_probe commits like the Bench, counts attempts and reports the split`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val ws = workspace("longest-run", events = events)
        val tool = RunProbeTool(ws)

        val agree = tool.execute(RunProbeTool.Args(ints(1, 2)))
        assertTrue(agree.startsWith("valid: yes"), agree)
        assertTrue("lane 0 (Suspect): 2, steps" in agree, agree)
        assertTrue("lane 1 (Reference, sealed): 2, steps" in agree, "sealed outputs are visible: $agree")
        assertTrue("split: no, the lanes agree" in agree, agree)
        assertTrue("next gate: a[i] == a[i - 1] (lane 0, line 5)" in agree, "gate line in display numbering: $agree")
        assertTrue(ws.gaugeSession.frontier.covered > 0, "the run joined the session's coverage")

        val split = tool.execute(RunProbeTool.Args(ints(0, 0)))
        assertTrue("split: yes, lanes 0 vs 1 disagree" in split, split)
        assertTrue("proximity: 1.00" in split, split)

        val probes = events.filterIsInstance<AgentEvent.ProbeTried>()
        assertEquals(listOf(false, true), probes.map { it.split })
        assertEquals(Probe(ProbeValue.IntArrV(listOf(0, 0))), ws.lastProbe)
        assertEquals(2, ws.probesTried)
        assertEquals(2, ws.validProbesTried)
        assertEquals(2, ws.firstWitnessProbe)
        assertNotNull(ws.lastSplitOutcome)

        val schemaBroken = tool.execute(RunProbeTool.Args(ints()))
        assertTrue(schemaBroken.startsWith("ERROR: a:"), schemaBroken)
        assertEquals(2, ws.probesTried, "a probe the schema rejects never runs")
    }

    @Test
    fun `run_probe reports a contract violation and de-identified gates`() = runTest {
        val ws = workspace("midpoint-overflow", deidentify = true)
        val tool = RunProbeTool(ws)
        val invalid = tool.execute(RunProbeTool.Args(pair(5, 3)))
        assertTrue(invalid.startsWith("valid: no, contract line 3: p2 must be at least p1"), invalid)
        assertEquals(1, ws.probesTried)
        assertEquals(0, ws.validProbesTried)

        val valid = tool.execute(RunProbeTool.Args(pair(1, 3)))
        assertTrue("next gate: p1.toLong() + p2.toLong() > 2147483647L (lane 0, line 2)" in valid, valid)
        assertFalse(" lo" in valid || " hi" in valid, valid)
    }

    @Test
    fun `apply_brush paints one parameter by its agent-facing name`() = runTest {
        val ws = workspace("midpoint-overflow", deidentify = true)
        val tool = ApplyBrushTool(ws)
        assertEquals(pair(0, Int.MAX_VALUE), tool.execute(ApplyBrushTool.Args("p2", "max")))
        assertEquals(Probe(ProbeValue.IntV(0), ProbeValue.IntV(Int.MAX_VALUE)), ws.lastProbe)
        // Other parameters keep the last probe's values; the original name is accepted too.
        assertEquals(pair(1, Int.MAX_VALUE), tool.execute(ApplyBrushTool.Args("lo", "one")))

        val unknown = tool.execute(ApplyBrushTool.Args("zz", "max"))
        assertTrue(unknown.startsWith("ERROR: unknown parameter") && "p1, p2" in unknown, unknown)
        val wrongBrush = tool.execute(ApplyBrushTool.Args("p1", "sorted-up"))
        assertTrue(wrongBrush.startsWith("ERROR: brush \"sorted-up\" does not apply to p1") && "max" in wrongBrush, wrongBrush)

        val run = workspace("longest-run")
        val equal = ApplyBrushTool(run).execute(ApplyBrushTool.Args("a", "all-equal", size = 4, seed = 7))
        val values = (ProbeJson.decode(equal).values.single() as ProbeValue.IntArrV).values
        assertEquals(4, values.size)
        assertEquals(1, values.toSet().size)
    }

    @Test
    fun `reduce_witness shrinks a split and refuses a probe that does not split`() = runTest {
        val ws = workspace("longest-run")
        val tool = ReduceWitnessTool(ws)
        val reduced = tool.execute(ReduceWitnessTool.Args(ints(7, 3, 3, 9, 4, 4, 8, 1, 6)))
        assertTrue("reduced: ${ints(0, 0)}" in reduced, reduced)
        assertTrue("values: a = [0, 0]" in reduced, reduced)
        assertTrue("elements: 9 -> 2" in reduced, reduced)
        assertTrue("minimal: yes" in reduced, reduced)
        assertEquals(Probe(ProbeValue.IntArrV(listOf(0, 0))), ws.lastProbe)

        val agree = tool.execute(ReduceWitnessTool.Args(ints(1, 2)))
        assertTrue(agree.startsWith("ERROR: the lanes agree"), agree)
        val outOfContract = ReduceWitnessTool(workspace("midpoint-overflow")).execute(ReduceWitnessTool.Args(pair(5, 3)))
        assertTrue(outOfContract.startsWith("ERROR: the probe is out of contract (contract line 3"), outOfContract)
    }

    @Test
    fun `submit_witness accepts only a valid splitting probe`() = runTest {
        val ws = workspace("hash-small-mod")
        val tool = SubmitWitnessTool(ws)

        val agree = tool.execute(SubmitWitnessTool.Args(strings("ab", "ab"), "Equal strings."))
        assertTrue(agree.startsWith("REJECTED: the lanes agree on this probe (lane 0 true, lane 1 true)"), agree)
        assertNull(ws.acceptedWitness)

        val schema = tool.execute(SubmitWitnessTool.Args(strings("", "a"), "Empty."))
        assertTrue(schema.startsWith("REJECTED: out of contract, schema: s:"), schema)
        assertNull(ws.acceptedWitness)

        assertTrue(tool.execute(SubmitWitnessTool.Args("not json", "x")).startsWith("ERROR:"))
        assertNull(ws.acceptedWitness)

        val collision = strings("sdlnxmvo", "wceiljao")
        assertEquals(SubmitWitnessTool.ACCEPTED, tool.execute(SubmitWitnessTool.Args(collision, " Line 11 compares hashes, which collide. ")))
        assertEquals(ProbeJson.decode(collision), ws.acceptedWitness)
        assertEquals("Line 11 compares hashes, which collide.", ws.witnessExplanation)

        val midpoint = workspace("midpoint-overflow")
        val outOfContract = SubmitWitnessTool(midpoint).execute(SubmitWitnessTool.Args(pair(5, 3), "x"))
        assertEquals("REJECTED: out of contract, contract line 3: hi must be at least lo", outOfContract)
        assertNull(midpoint.acceptedWitness)
    }

    @Test
    fun `every tool answers the budget error once the tool budget is spent`() = runTest {
        val events = mutableListOf<AgentEvent>()
        val ws = workspace("longest-run", budget = AgentBudget(maxToolCalls = 1), events = events)
        assertTrue(ReadCaseTool(ws).execute(ReadCaseTool.Args()).startsWith("case: "))
        assertEquals(AgentWorkspace.BUDGET_SPENT, RunProbeTool(ws).execute(RunProbeTool.Args(ints(0, 0))))
        assertEquals(AgentWorkspace.BUDGET_SPENT, SubmitWitnessTool(ws).execute(SubmitWitnessTool.Args(ints(0, 0), "x")))
        assertNull(ws.acceptedWitness, "an over-budget submission never runs")
        assertEquals(0, ws.probesTried)
        assertEquals(3, ws.toolOrdinal)
        assertEquals(3, events.filterIsInstance<AgentEvent.ToolReturned>().size)
    }

    @Test
    fun `a gate on a sealed lane is reported as hidden, never as its text`() = runTest {
        val ws = workspace("longest-run")
        val outcome = ws.engine.run(ws.case, Probe(ProbeValue.IntArrV(listOf(1, 2))), session = ws.gaugeSession)
        // As the Gauge reads an unrevealed sealed lane's gate: lane 1 is the Reference, and its text is withheld.
        val sealedGate = outcome.copy(reading = outcome.reading.copy(gateLane = 1, gateText = null, gateLine = 5))
        val text = ToolJson.describe(sealedGate, ws)
        assertTrue("next gate: hidden (lane 1 is sealed)" in text, text)
        assertFalse("line 5" in text, text)
    }

    @Test
    fun `numbers print without platform formatting`() {
        assertEquals("0.00", ToolJson.fixed2(0f))
        assertEquals("0.42", ToolJson.fixed2(0.4213f))
        assertEquals("0.99", ToolJson.fixed2(0.99f))
        assertEquals("1.00", ToolJson.fixed2(1f))
    }
}
