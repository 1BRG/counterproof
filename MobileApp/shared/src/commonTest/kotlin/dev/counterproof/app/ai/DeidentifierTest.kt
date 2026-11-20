package dev.counterproof.app.ai

import dev.counterproof.app.ai.provider.AiProviderConfig
import dev.counterproof.app.ai.workspace.Deidentifier
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.kite.CompileResult
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.vm.Vm
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Blueprint Section 6.2: `//@target` stripping, deterministic renaming, translation, and behaviour-preserving output. */
class DeidentifierTest {
    private val sample = """
        // Adds two numbers.
        fun helper(x: Int, y: Int): Int {
            val sum = x + y // the sum
            return sum
        }

        fun solve(a: IntArray): Int {
            var best = 0
            for (i in 0 until a.size) {
                //@target a[i] > 100
                best = maxOf(best, helper(a[i], i))
            }
            return best
        }
    """.trimIndent()

    private val expected = """
        fun f1(p1: Int, p2: Int): Int {
            val v1 = p1 + p2
            return v1
        }

        fun solve(p3: IntArray): Int {
            var v2 = 0
            for (v3 in 0 until p3.size) {
                v2 = maxOf(v2, f1(p3[v3], v3))
            }
            return v2
        }
    """.trimIndent() + "\n"

    @Test
    fun `target directives are stripped even when de-identification is off`() {
        val source = """
            fun solve(a: IntArray): Int {
                //@target a.size > 3
                var n = 0 //@target n == 0
                return n // keep this comment
            }
        """.trimIndent()

        val stripped = Deidentifier.stripTargetDirectives(source)

        assertFalse("//@target" in stripped)
        assertEquals(
            listOf("fun solve(a: IntArray): Int {", "    var n = 0", "    return n // keep this comment", "}"),
            stripped.lines(),
        )
        assertIs<CompileResult.Success>(Kite.compile(stripped))
    }

    @Test
    fun `helpers, parameters and locals are renamed in pre-order while solve and contract keep their names`() {
        val deidentifier = Deidentifier.forSources(listOf(sample))

        assertEquals(expected, deidentifier.deidentify(sample))
        assertEquals(
            mapOf("helper" to "f1", "x" to "p1", "y" to "p2", "sum" to "v1", "a" to "p3", "best" to "v2", "i" to "v3"),
            deidentifier.mapping,
        )
        // Deterministic: the same sources always give the same mapping.
        assertEquals(deidentifier.mapping, Deidentifier.forSources(listOf(sample)).mapping)

        val contract = "fun contract(a: IntArray) {\n    require(a.size <= 8) { \"at most 8\" }\n}"
        val both = Deidentifier.forSources(listOf(contract, sample))
        val printed = both.deidentify(contract)
        assertTrue(printed.startsWith("fun contract(p1: IntArray) {"), printed)
        assertTrue("require(p1.size <= 8) { \"at most 8\" }" in printed, printed)
        assertEquals("p1", both.toDeidentifiedName("a"))
    }

    @Test
    fun `names translate both ways and members and string literals are left alone`() {
        val d = Deidentifier.forSources(listOf(sample))

        assertEquals("v2", d.toDeidentifiedName("best"))
        assertEquals("f1", d.toDeidentifiedName("helper"))
        assertEquals("best", d.toOriginalName("v2"))
        assertEquals("helper", d.toOriginalName("f1"))
        assertEquals("unknown", d.toOriginalName("unknown"))
        assertEquals("a[i] + best", d.translateExpressionToOriginal("p3[v3] + v2"))
        assertEquals("helper(a[3], i)", d.translateExpressionToOriginal("f1(p3[3], v3)"))
        assertEquals("v2 = p3[v3]; p3.size", d.translateTextToDeidentified("best = a[i]; a.size"))
        assertEquals("\"best\" v2 'a' 10L", d.translateTextToDeidentified("\"best\" best 'a' 10L"))
        assertEquals("best = 3, sum = 4", d.translateTextToOriginal("v2 = 3, v1 = 4"))
    }

    @Test
    fun `the de-identified sample compiles and computes the same results`() {
        val renamed = Deidentifier.forSources(listOf(sample)).deidentify(sample)
        val probes = listOf(listOf(1, 2, 3), listOf(50, 99, 0, 200), listOf(-5))
        for (values in probes) {
            val probe = Probe(listOf(ProbeValue.IntArrV(values)))
            assertEquals(run(sample, probe), run(renamed, probe), "probe $values")
        }
    }

    @Test
    fun `de-identified bundled cases compile and reproduce every lane on their reference witnesses`() = runTest {
        for (id in listOf("longest-run", "window-last", "midpoint-overflow", "coins-greedy")) {
            val spec = CaseFixtures.loadSpec(id)
            val probe = assertNotNull(spec.manifest.referenceWitness, "$id has a reference witness")
            assertCaseReproduces(spec, listOf(probe))
        }
    }

    @Test
    fun `every bundled source de-identifies to Kite that compiles`() = runTest {
        for (spec in CaseFixtures.loadCorpus()) {
            val sources = listOf(spec.contractSource) + spec.laneSources
            val d = Deidentifier.forSources(sources)
            for ((index, source) in sources.withIndex()) {
                val printed = d.deidentify(source)
                assertFalse("//" in printed, "${spec.id} source $index keeps a comment or directive")
                when (val result = Kite.compile(printed)) {
                    is CompileResult.Success -> Unit
                    is CompileResult.Failure -> fail("${spec.id} source $index: ${result.diagnostics}\n$printed")
                }
            }
            spec.manifest.referenceWitness?.let { assertCaseReproduces(spec, listOf(it)) }
        }
    }

    @Test
    fun `only cloud providers with the setting on are de-identified`() {
        val cloud = AiProviderConfig.Cloud(AiProviderKind.OPENAI, "sk-test-key", "gpt-4o")
        assertTrue(Deidentifier.enabledFor(cloud, deidentify = true))
        assertFalse(Deidentifier.enabledFor(cloud, deidentify = false))
        assertFalse(Deidentifier.enabledFor(AiProviderConfig.Ollama("http://localhost:11434", "llama3.2"), deidentify = true))
        assertFalse(Deidentifier.enabledFor(AiProviderConfig.ReplayOnly, deidentify = true))
    }

    @Test
    fun `display lines map back to the original statements`() {
        val withLines = Deidentifier.forSources(listOf(sample)).deidentifyWithLines(sample)

        // Original line 11 (`best = maxOf(...)`) is printed line 9; the directive line 10 has no display line.
        assertEquals(9, withLines.displayLine(11))
        assertEquals(11, withLines.originalLine(9))
        assertEquals(null, withLines.displayLine(10))
    }

    private fun assertCaseReproduces(spec: CaseSpec, probes: List<Probe>) {
        val sources = listOf(spec.contractSource) + spec.laneSources
        val d = Deidentifier.forSources(sources)
        for (probe in probes) {
            assertEquals(
                run(spec.contractSource, probe, "contract"),
                run(d.deidentify(spec.contractSource), probe, "contract"),
                "${spec.id} contract",
            )
            for ((lane, source) in spec.laneSources.withIndex()) {
                assertEquals(run(source, probe), run(d.deidentify(source), probe), "${spec.id} lane $lane")
            }
        }
    }

    /** The rendered result (or trap) of [function] in [source] on [probe]. */
    private fun run(source: String, probe: Probe, function: String = "solve"): String {
        val chunk = when (val compiled = Kite.compile(source)) {
            is CompileResult.Success -> compiled.chunk
            is CompileResult.Failure -> fail("does not compile: ${compiled.diagnostics}\n$source")
        }
        val result = Vm(chunk).run(probe, function = function)
        return if (result.trap != null) "trap ${result.trap?.kind}" else result.valueText
    }
}
