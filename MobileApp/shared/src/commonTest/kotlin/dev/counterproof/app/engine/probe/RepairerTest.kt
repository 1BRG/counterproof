package dev.counterproof.app.engine.probe

import dev.counterproof.app.engine.probe.mutate.Mutator
import dev.counterproof.app.engine.probe.mutate.TreeMutators
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RepairerTest {
    private fun repaired(value: ProbeValue, type: ParamType): ProbeValue {
        val out = Repairer.repairValue(value, type)
        assertEquals(ValidationResult.Valid, SchemaValidator.validateValue(out, type), "repair of $value gave $out")
        return out
    }

    @Test
    fun scalarsAreClamped() {
        assertEquals(ProbeValue.IntV(10), repaired(ProbeValue.IntV(99), ParamType.IntP(-10, 10)))
        assertEquals(ProbeValue.IntV(-10), repaired(ProbeValue.IntV(Int.MIN_VALUE), ParamType.IntP(-10, 10)))
        assertEquals(ProbeValue.LongV(5L), repaired(ProbeValue.LongV(-1L), ParamType.LongP(5L, 50L)))
        assertEquals(ProbeValue.LongV(7L), repaired(ProbeValue.IntV(7), ParamType.LongP(5L, 50L)))
        assertEquals(ProbeValue.IntV(10), repaired(ProbeValue.LongV(Long.MAX_VALUE), ParamType.IntP(-10, 10)))
        assertEquals(ProbeValue.BoolV(false), repaired(ProbeValue.StrV("x"), ParamType.BoolP))
        val ok = ProbeValue.IntV(3)
        assertTrue(Repairer.repairValue(ok, ParamType.IntP(0, 5)) === ok, "valid values are returned unchanged")
    }

    @Test
    fun stringsAreFixed() {
        val t = ParamType.StrP("ab", 3, 5)
        assertEquals(ProbeValue.StrV("aba"), repaired(ProbeValue.StrV("xb"), t)) // 'x' -> 'a', padded to 3
        assertEquals(ProbeValue.StrV("abbab"), repaired(ProbeValue.StrV("abbabba"), t)) // trimmed to 5
        assertEquals(ProbeValue.StrV("aaa"), repaired(ProbeValue.StrV(""), t))
        assertEquals(ProbeValue.StrV("aaa"), repaired(ProbeValue.IntV(1), t))
    }

    @Test
    fun arraysAreFixed() {
        val t = ParamType.IntArrP(2, 4, 0, 9)
        assertEquals(ProbeValue.IntArrV(listOf(0, 9)), repaired(ProbeValue.IntArrV(listOf(-5, 12)), t))
        assertEquals(ProbeValue.IntArrV(listOf(1, 0)), repaired(ProbeValue.IntArrV(listOf(1)), t))
        assertEquals(ProbeValue.IntArrV(listOf(1, 2, 3, 4)), repaired(ProbeValue.IntArrV(listOf(1, 2, 3, 4, 5, 6)), t))
        assertEquals(ProbeValue.IntArrV(listOf(3, 0)), repaired(ProbeValue.LongArrV(listOf(3L, Long.MIN_VALUE)), t))
        val l = ParamType.LongArrP(1, 2, 10L, 20L)
        assertEquals(ProbeValue.LongArrV(listOf(10L)), repaired(ProbeValue.LongArrV(emptyList()), l)) // pad with 0.coerceIn
        assertEquals(ProbeValue.LongArrV(listOf(20L, 10L)), repaired(ProbeValue.LongArrV(listOf(99L, 0L, 15L)), l))
    }

    @Test
    fun intervalsAreFixed() {
        val t = ParamType.IntervalsP(1, 2, -5, 5)
        assertEquals(
            ProbeValue.IntervalsV(listOf(IntervalV(1, 4), IntervalV(-5, 5))),
            repaired(ProbeValue.IntervalsV(listOf(IntervalV(4, 1), IntervalV(9, -9), IntervalV(0, 0))), t),
        )
        assertEquals(ProbeValue.IntervalsV(listOf(IntervalV(0, 0))), repaired(ProbeValue.IntervalsV(emptyList()), t))
    }

    @Test
    fun treesAreFixed() {
        val t = ParamType.TreeP(2, 5)
        assertEquals(ProbeValue.TreeV(listOf(-1, 0, 1, 0)), repaired(ProbeValue.TreeV(listOf(3, 7, 5, -2)), t))
        assertEquals(ProbeValue.TreeV(listOf(-1, 0)), repaired(ProbeValue.TreeV(listOf(-1)), t)) // padded as a path
        assertEquals(ProbeValue.TreeV(listOf(-1, 0)), repaired(ProbeValue.TreeV(emptyList()), t))
        assertEquals(ProbeValue.TreeV(listOf(-1, 0, 1, 2, 3)), repaired(ProbeValue.TreeV(listOf(-1, 1, 2, 3, 4, 5, 6)), t))
    }

    @Test
    fun graphsAreFixed() {
        val t = ParamType.GraphP(1, 4, 3, directed = false, weightMin = 1, weightMax = 5, simple = true)
        val broken = ProbeValue.GraphV(
            9,
            listOf(EdgeV(1, 1), EdgeV(1, 2, 9), EdgeV(2, 1), EdgeV(0, 7), EdgeV(0, 3, -4), EdgeV(2, 3), EdgeV(0, 1)),
            directed = true,
        )
        assertEquals(
            ProbeValue.GraphV(4, listOf(EdgeV(1, 2, 5), EdgeV(0, 3, 1), EdgeV(2, 3)), directed = false),
            repaired(broken, t),
        )
        // Directed simple graphs keep both (1, 2) and (2, 1).
        val d = ParamType.GraphP(1, 4, 9, directed = true, weightMin = 1, weightMax = 1, simple = true)
        assertEquals(2, (repaired(ProbeValue.GraphV(3, listOf(EdgeV(1, 2), EdgeV(2, 1), EdgeV(1, 2)), true), d) as ProbeValue.GraphV).edges.size)
        // Non-simple graphs keep loops and parallel edges.
        val m = ParamType.GraphP(1, 4, 9, directed = false, weightMin = 1, weightMax = 1, simple = false)
        assertEquals(3, (repaired(ProbeValue.GraphV(3, listOf(EdgeV(1, 1), EdgeV(1, 2), EdgeV(2, 1)), false), m) as ProbeValue.GraphV).edges.size)
        assertEquals(ProbeValue.GraphV(1, emptyList(), false), repaired(ProbeValue.GraphV(0, listOf(EdgeV(0, 0)), false), t))
    }

    @Test
    fun repairFixesParameterCount() {
        val schema = InputSchema(listOf(ParamSpec("a", ParamType.IntP(1, 3)), ParamSpec("b", ParamType.BoolP)))
        assertEquals(Probe(ProbeValue.IntV(3), ProbeValue.BoolV(false)), Repairer.repair(Probe(ProbeValue.IntV(8)), schema))
        assertEquals(
            Probe(ProbeValue.IntV(1), ProbeValue.BoolV(true)),
            Repairer.repair(Probe(ProbeValue.IntV(1), ProbeValue.BoolV(true), ProbeValue.IntV(4)), schema),
        )
    }

    private val everyType = InputSchema(
        listOf(
            ParamSpec("i", ParamType.IntP(-20, 20)),
            ParamSpec("l", ParamType.LongP(0L, 1L shl 50)),
            ParamSpec("b", ParamType.BoolP),
            ParamSpec("s", ParamType.StrP("xyz", 1, 12)),
            ParamSpec("a", ParamType.IntArrP(1, 16, -50, 50)),
            ParamSpec("la", ParamType.LongArrP(0, 8, Long.MIN_VALUE, Long.MAX_VALUE)),
            ParamSpec("iv", ParamType.IntervalsP(0, 6, 0, 30)),
            ParamSpec("t", ParamType.TreeP(1, 12)),
            ParamSpec("g", ParamType.GraphP(1, 8, 10, directed = false, weightMin = -3, weightMax = 7, simple = true)),
            ParamSpec("dg", ParamType.GraphP(0, 6, 12, directed = true, weightMin = 1, weightMax = 1, simple = false)),
        ),
    )

    @Test
    fun mutatorAlwaysProducesValidProbes() {
        val rng = Rng(31337L)
        var p = everyType.defaultProbe()
        val queue = ArrayList<Probe>()
        val changed = HashSet<Int>()
        repeat(500) { iteration ->
            val next = Mutator.mutate(p, everyType, rng, queue)
            assertEquals(ValidationResult.Valid, SchemaValidator.validate(next, everyType), "iteration $iteration: $next")
            for (i in next.values.indices) if (next.values[i] != p.values[i]) changed += i
            if (iteration % 7 == 0) queue += next
            // Restart from a queued probe now and then, as the fuzzer does.
            p = if (iteration % 50 == 49) queue[rng.nextInt(queue.size)] else next
        }
        assertEquals(everyType.params.indices.toSet(), changed, "every parameter was mutated at least once")
    }

    @Test
    fun mutatorRepairsBrokenInputAndIsDeterministic() {
        val broken = Probe(ProbeValue.StrV("not a probe"))
        val a = Mutator.mutate(broken, everyType, Rng(1L))
        assertEquals(ValidationResult.Valid, SchemaValidator.validate(a, everyType))
        assertEquals(a, Mutator.mutate(broken, everyType, Rng(1L)))
    }

    @Test
    fun treeMutatorsKeepParentInvariant() {
        val rng = Rng(5L)
        var parent = listOf(-1, 0, 0, 1, 1, 2)
        repeat(300) {
            parent = TreeMutators.mutate(parent, rng)
            if (parent.isNotEmpty()) {
                assertEquals(-1, parent[0])
                for (i in 1 until parent.size) assertTrue(parent[i] in 0 until i, "parent $parent")
            }
        }
    }
}
