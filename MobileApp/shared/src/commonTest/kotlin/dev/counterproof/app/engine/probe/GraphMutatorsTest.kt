package dev.counterproof.app.engine.probe

import dev.counterproof.app.engine.probe.brush.BrushRegistry
import dev.counterproof.app.engine.probe.mutate.GraphMutators
import dev.counterproof.app.engine.probe.mutate.Mutator
import dev.counterproof.app.engine.probe.mutate.TreeMutators
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tree and graph mutators (blueprint Section 4.2) under the edge cases the corpus relies on: directed, weighted and
 * multigraph schemas, tight node and edge bounds. Every step of [Mutator.mutate] stays schema-valid, keeps the
 * orientation, and over a run every graph operator (node count, edge count, endpoints, weights) changes something.
 */
class GraphMutatorsTest {
    private fun graphSchema(t: ParamType.GraphP) = InputSchema(listOf(ParamSpec("g", t)))

    private val graphTypes = listOf(
        ParamType.GraphP(1, 16, 32, directed = false, weightMin = 1, weightMax = 1, simple = true),
        ParamType.GraphP(1, 16, 32, directed = true, weightMin = 1, weightMax = 1, simple = true),
        ParamType.GraphP(0, 8, 12, directed = false, weightMin = -5, weightMax = 5, simple = false),
        ParamType.GraphP(2, 6, 20, directed = true, weightMin = 1, weightMax = 9, simple = false),
        ParamType.GraphP(4, 4, 3, directed = false, weightMin = 2, weightMax = 2, simple = true),
        ParamType.GraphP(3, 3, 0, directed = true, weightMin = 1, weightMax = 1, simple = true),
        ParamType.GraphP(1, 2, 1, directed = false, weightMin = 1, weightMax = 5, simple = true),
    )

    @Test
    fun graphMutationsStayValidUnderTightAndDirectedSchemas() {
        for (t in graphTypes) {
            val schema = graphSchema(t)
            for (start in listOf("complete", "cycle", "two-components", "random")) {
                var p = BrushRegistry.byId(start)!!.applyToProbe(schema.defaultProbe(), 0, schema, 8, Rng(3L))
                val rng = Rng(11L)
                repeat(400) { i ->
                    p = Mutator.mutate(p, schema, rng)
                    assertEquals(ValidationResult.Valid, SchemaValidator.validate(p, schema), "$t from $start, step $i: $p")
                    assertEquals(t.directed, (p.values[0] as ProbeValue.GraphV).directed)
                }
            }
        }
    }

    @Test
    fun everyGraphOperatorChangesSomethingOverARun() {
        for (t in graphTypes.take(4)) {
            val rng = Rng(5L)
            var g = BrushRegistry.byId("connected")!!.apply(t.defaultValue(), t, 6, Rng(1L)) as ProbeValue.GraphV
            var grew = false
            var shrank = false
            var added = false
            var removed = false
            var reweighted = false
            var rewired = false
            repeat(600) {
                val next = Repairer.repairValue(GraphMutators.mutate(g, t, rng), t) as ProbeValue.GraphV
                assertEquals(ValidationResult.Valid, SchemaValidator.validateValue(next, t), "$t: $next")
                if (next.n > g.n) grew = true
                if (next.n < g.n) shrank = true
                if (next.n == g.n) {
                    if (next.edges.size > g.edges.size) added = true
                    if (next.edges.size < g.edges.size) removed = true
                    if (next.edges.size == g.edges.size && next.edges != g.edges) {
                        val diff = next.edges.indices.filter { next.edges[it] != g.edges[it] }
                        for (i in diff) {
                            if (next.edges[i].u == g.edges[i].u && next.edges[i].v == g.edges[i].v) reweighted = true else rewired = true
                        }
                    }
                }
                g = next
            }
            assertTrue(grew && shrank && added && removed && rewired, "$t: grew $grew shrank $shrank added $added removed $removed rewired $rewired")
            if (t.weightMin < t.weightMax) assertTrue(reweighted, "$t: a weight changed")
        }
    }

    @Test
    fun mergingKeepsEdgesOnTheMergedNodeAndDropsLoopsOnlyWhenSimple() {
        val simple = ParamType.GraphP(1, 8, 16, false, 1, 1, true)
        val multi = simple.copy(simple = false)
        val triangle = ProbeValue.GraphV(3, listOf(EdgeV(0, 1), EdgeV(1, 2), EdgeV(2, 0)), false)
        var sawLoop = false
        var sawMerge = false
        for (seed in 0L until 200L) {
            val raw = GraphMutators.mutate(triangle, multi, Rng(seed))
            if (raw.n == 2) {
                sawMerge = true
                val repairedMulti = Repairer.repairValue(raw, multi) as ProbeValue.GraphV
                assertEquals(3, repairedMulti.edges.size, "a multigraph keeps the loop and the parallel edge: $raw")
                if (repairedMulti.edges.any { it.u == it.v }) sawLoop = true
                val repairedSimple = Repairer.repairValue(raw, simple) as ProbeValue.GraphV
                assertEquals(listOf(EdgeV(0, 1)), repairedSimple.edges.map { EdgeV(minOf(it.u, it.v), maxOf(it.u, it.v)) }, "simple: one edge left from $raw")
            }
        }
        assertTrue(sawMerge && sawLoop)
    }

    @Test
    fun treeMutationsRespectTightNodeBounds() {
        for (t in listOf(ParamType.TreeP(3, 3), ParamType.TreeP(0, 2), ParamType.TreeP(1, 5))) {
            val schema = InputSchema(listOf(ParamSpec("t", t)))
            var p = schema.defaultProbe()
            val rng = Rng(9L)
            val sizes = HashSet<Int>()
            repeat(300) {
                p = Mutator.mutate(p, schema, rng)
                assertEquals(ValidationResult.Valid, SchemaValidator.validate(p, schema), "$t: $p")
                sizes += (p.values[0] as ProbeValue.TreeV).parent.size
            }
            assertEquals((t.minNodes..t.maxNodes).toSet(), sizes, "$t: every legal size is reached")
        }
        // Reattach, path and star operators keep 0 <= parent[i] < i on a bushy start.
        val rng = Rng(2L)
        var parent = listOf(-1, 0, 0, 1, 1, 2, 2, 3)
        repeat(200) {
            parent = TreeMutators.mutate(parent, rng)
            for (i in 1 until parent.size) assertTrue(parent[i] in 0 until i, "$parent")
        }
    }
}
