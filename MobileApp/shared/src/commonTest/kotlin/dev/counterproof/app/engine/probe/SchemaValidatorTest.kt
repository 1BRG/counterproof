package dev.counterproof.app.engine.probe

import dev.counterproof.app.engine.KiteTestSupport.chunk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SchemaValidatorTest {
    private val schema = InputSchema(
        listOf(
            ParamSpec("n", ParamType.IntP(-5, 10)),
            ParamSpec("big", ParamType.LongP(1L, 1L shl 40)),
            ParamSpec("flag", ParamType.BoolP),
            ParamSpec("s", ParamType.StrP("ab", 1, 6)),
            ParamSpec("a", ParamType.IntArrP(1, 5, -100, 100)),
            ParamSpec("la", ParamType.LongArrP(0, 3, -9L, 9L)),
            ParamSpec("iv", ParamType.IntervalsP(1, 4, 0, 50)),
            ParamSpec("t", ParamType.TreeP(1, 8)),
            ParamSpec("g", ParamType.GraphP(2, 6, 5, directed = false, weightMin = 1, weightMax = 9, simple = true)),
        ),
    )

    private fun probeWith(index: Int, value: ProbeValue): Probe = Probe(schema.defaultProbe().values.toMutableList().also { it[index] = value })

    private fun assertInvalid(index: Int, value: ProbeValue, reasonFragment: String) {
        val r = SchemaValidator.validate(probeWith(index, value), schema)
        assertIs<ValidationResult.Invalid>(r, "expected $value to be rejected")
        assertEquals(index, r.paramIndex)
        assertEquals(schema.params[index].name, r.paramName)
        assertTrue(reasonFragment in r.reason, "reason '${r.reason}' should mention '$reasonFragment'")
    }

    @Test
    fun defaultProbeIsValidAndSmallest() {
        val p = schema.defaultProbe()
        assertEquals(ValidationResult.Valid, SchemaValidator.validate(p, schema))
        assertEquals(ProbeValue.IntV(0), p.values[0])
        assertEquals(ProbeValue.LongV(1L), p.values[1])
        assertEquals(ProbeValue.StrV("a"), p.values[3])
        assertEquals(ProbeValue.IntArrV(listOf(0)), p.values[4])
        assertEquals(ProbeValue.LongArrV(emptyList()), p.values[5])
        assertEquals(ProbeValue.IntervalsV(listOf(IntervalV(0, 0))), p.values[6])
        assertEquals(ProbeValue.TreeV(listOf(-1)), p.values[7])
        assertEquals(ProbeValue.GraphV(2, emptyList(), false), p.values[8])
    }

    @Test
    fun extremeProbesAreValidAndCoverBounds() {
        val extremes = schema.extremeProbes()
        assertTrue(extremes.size >= schema.params.size * 2)
        assertEquals(extremes.size, extremes.distinct().size)
        for (p in extremes) assertEquals(ValidationResult.Valid, SchemaValidator.validate(p, schema), "probe $p")
        assertTrue(extremes.any { it.values[0] == ProbeValue.IntV(-5) })
        assertTrue(extremes.any { it.values[0] == ProbeValue.IntV(10) })
        assertTrue(extremes.any { (it.values[4] as ProbeValue.IntArrV).values == List(5) { 100 } })
        assertTrue(extremes.any { (it.values[8] as ProbeValue.GraphV).edges.size == 5 })
    }

    @Test
    fun handWrittenValidValues() {
        val p = Probe(
            ProbeValue.IntV(10),
            ProbeValue.LongV(1L shl 40),
            ProbeValue.BoolV(true),
            ProbeValue.StrV("abba"),
            ProbeValue.IntArrV(listOf(-100, 100, 0)),
            ProbeValue.LongArrV(listOf(9L, -9L, 0L)),
            ProbeValue.IntervalsV(listOf(IntervalV(0, 50), IntervalV(3, 3))),
            ProbeValue.TreeV(listOf(-1, 0, 0, 2, 1)),
            ProbeValue.GraphV(4, listOf(EdgeV(0, 1, 9), EdgeV(1, 2), EdgeV(2, 0, 3)), false),
        )
        assertEquals(ValidationResult.Valid, SchemaValidator.validate(p, schema))
    }

    @Test
    fun scalarViolations() {
        assertInvalid(0, ProbeValue.IntV(11), "outside")
        assertInvalid(0, ProbeValue.IntV(-6), "outside")
        assertInvalid(1, ProbeValue.LongV(0L), "outside")
        assertInvalid(1, ProbeValue.LongV((1L shl 40) + 1), "outside")
    }

    @Test
    fun stringViolations() {
        assertInvalid(3, ProbeValue.StrV(""), "length")
        assertInvalid(3, ProbeValue.StrV("abababa"), "length")
        assertInvalid(3, ProbeValue.StrV("abc"), "alphabet")
    }

    @Test
    fun arrayViolations() {
        assertInvalid(4, ProbeValue.IntArrV(emptyList()), "length")
        assertInvalid(4, ProbeValue.IntArrV(List(6) { 0 }), "length")
        assertInvalid(4, ProbeValue.IntArrV(listOf(0, 101)), "element 101")
        assertInvalid(5, ProbeValue.LongArrV(listOf(-10L)), "element -10")
        assertInvalid(5, ProbeValue.LongArrV(List(4) { 0L }), "length")
    }

    @Test
    fun intervalViolations() {
        assertInvalid(6, ProbeValue.IntervalsV(listOf(IntervalV(5, 2))), "reversed")
        assertInvalid(6, ProbeValue.IntervalsV(listOf(IntervalV(-1, 2))), "outside")
        assertInvalid(6, ProbeValue.IntervalsV(listOf(IntervalV(1, 51))), "outside")
        assertInvalid(6, ProbeValue.IntervalsV(emptyList()), "count")
    }

    @Test
    fun treeViolations() {
        assertInvalid(7, ProbeValue.TreeV(listOf(0, 0)), "root")
        assertInvalid(7, ProbeValue.TreeV(listOf(-1, 1)), "parent[1]") // self-parent: a cycle
        assertInvalid(7, ProbeValue.TreeV(listOf(-1, 2, 0)), "parent[1]") // forward edge: a cycle
        assertInvalid(7, ProbeValue.TreeV(listOf(-1, -1)), "parent[1]") // a second root
        assertInvalid(7, ProbeValue.TreeV(emptyList()), "node count")
        assertInvalid(7, ProbeValue.TreeV(bamboo(9)), "node count")
    }

    @Test
    fun graphViolations() {
        assertInvalid(8, ProbeValue.GraphV(3, listOf(EdgeV(1, 1)), false), "self-loop")
        assertInvalid(8, ProbeValue.GraphV(3, listOf(EdgeV(1, 2), EdgeV(2, 1)), false), "duplicate")
        assertInvalid(8, ProbeValue.GraphV(3, listOf(EdgeV(0, 3)), false), "endpoint")
        assertInvalid(8, ProbeValue.GraphV(3, listOf(EdgeV(0, 1, 10)), false), "weight")
        assertInvalid(8, ProbeValue.GraphV(1, emptyList(), false), "node count")
        assertInvalid(8, ProbeValue.GraphV(6, denseEdges(6, 6, false, true, 1), false), "edge count")
        assertInvalid(8, ProbeValue.GraphV(3, emptyList(), true), "undirected")
        // Directed graphs: (1, 2) and (2, 1) are different edges.
        val directed = ParamType.GraphP(1, 5, 5, directed = true, weightMin = 1, weightMax = 1, simple = true)
        assertEquals(ValidationResult.Valid, SchemaValidator.validateValue(ProbeValue.GraphV(3, listOf(EdgeV(1, 2), EdgeV(2, 1)), true), directed))
        // Non-simple graphs allow loops and parallel edges.
        val multi = ParamType.GraphP(1, 5, 5, directed = false, weightMin = 1, weightMax = 1, simple = false)
        assertEquals(ValidationResult.Valid, SchemaValidator.validateValue(ProbeValue.GraphV(3, listOf(EdgeV(1, 1), EdgeV(1, 2), EdgeV(2, 1)), false), multi))
    }

    @Test
    fun wrongCountAndWrongType() {
        val short = Probe(schema.defaultProbe().values.dropLast(1))
        val r = SchemaValidator.validate(short, schema)
        assertIs<ValidationResult.Invalid>(r)
        assertEquals(-1, r.paramIndex)
        assertTrue("expected 9" in r.reason)
        assertInvalid(0, ProbeValue.LongV(0L), "expected Int")
        assertInvalid(2, ProbeValue.IntV(1), "expected Boolean")
        assertInvalid(4, ProbeValue.LongArrV(listOf(1L)), "expected IntArray")
        assertInvalid(7, ProbeValue.IntArrV(listOf(-1, 0)), "expected Tree")
        assertInvalid(5, ProbeValue.BoolArrV(listOf(true)), "expected LongArray")
    }

    // ── ContractRunner ──────────────────────────────────────────────────────────────────────

    private val contract = """
        fun contract(a: IntArray, n: Int) {
            require(a.size in 1..64) { "length must be 1 to 64" }
            require(n >= 10) { "n must be at least 10" }
        }
    """.trimIndent()

    @Test
    fun contractOkOnValidInput() {
        val r = ContractRunner(chunk(contract)).run(Probe(ProbeValue.IntArrV(listOf(1, 2)), ProbeValue.IntV(12)))
        assertIs<ContractResult.Ok>(r)
        assertTrue(r.fuel > 0)
        assertTrue(r.atomStats != null)
    }

    @Test
    fun contractViolationReportsMessageLineAndDistance() {
        val runner = ContractRunner(chunk(contract))
        val r = runner.run(Probe(ProbeValue.IntArrV(listOf(1)), ProbeValue.IntV(3)))
        assertIs<ContractResult.Violation>(r)
        assertEquals("n must be at least 10", r.message)
        assertEquals(3, r.line)
        assertEquals(7L, r.distance) // 10 - 3
        val closer = runner.run(Probe(ProbeValue.IntArrV(listOf(1)), ProbeValue.IntV(9)))
        assertIs<ContractResult.Violation>(closer)
        assertEquals(1L, closer.distance)
        val empty = runner.run(Probe(ProbeValue.IntArrV(emptyList()), ProbeValue.IntV(50)))
        assertIs<ContractResult.Violation>(empty)
        assertEquals("length must be 1 to 64", empty.message)
        assertEquals(2, empty.line)
        assertEquals(1L, empty.distance) // size 0 vs >= 1
    }

    @Test
    fun contractOutOfFuelIsAViolation() {
        val spin = """
            fun contract(n: Int) {
                var x = n
                while (x >= 0) {
                    x = x + 0
                }
            }
        """.trimIndent()
        val r = ContractRunner.run(chunk(spin), Probe(ProbeValue.IntV(1)))
        assertIs<ContractResult.Violation>(r)
        assertTrue("fuel" in r.message.lowercase(), r.message) // the VM's own OutOfFuel message
        assertTrue(r.line != null)
        assertTrue(r.distance > 0)
    }
}
