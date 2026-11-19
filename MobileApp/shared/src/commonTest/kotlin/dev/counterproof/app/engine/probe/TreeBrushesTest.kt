package dev.counterproof.app.engine.probe

import dev.counterproof.app.engine.probe.brush.BrushRegistry
import dev.counterproof.app.engine.probe.brush.TreeBrushes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The six tree brushes of blueprint Section 4.2: valid parent lists for every size, exact shapes, registry lookup. */
class TreeBrushesTest {
    private val type = ParamType.TreeP(minNodes = 1, maxNodes = 64)
    private val ids = listOf("bamboo", "star", "caterpillar", "balanced", "broom", "random-recursive")
    private val sizes = listOf(1, 2, 8, 64)

    private fun parents(id: String, n: Int, seed: Long = 42L, t: ParamType = type): List<Int> {
        val brush = assertNotNull(BrushRegistry.byId(id), id)
        val v = brush.apply(t.defaultValue(), t, n, Rng(seed))
        return (v as ProbeValue.TreeV).parent
    }

    @Test
    fun everyBrushYieldsAValidTreeOfTheRequestedSize() {
        assertEquals(ids, TreeBrushes.all.map { it.id })
        for (id in ids) {
            for (n in sizes) {
                val p = parents(id, n)
                assertEquals(n, p.size, "$id at $n")
                assertEquals(-1, p[0], "$id at $n: the root")
                for (i in 1 until n) assertTrue(p[i] in 0 until i, "$id at $n: parent[$i] = ${p[i]}")
                assertEquals(ValidationResult.Valid, SchemaValidator.validateValue(ProbeValue.TreeV(p), type), "$id at $n")
            }
        }
    }

    @Test
    fun sizesAreClampedToTheSchemaAndAnEmptySchemaGivesAnEmptyTree() {
        for (id in ids) {
            assertEquals(64, parents(id, 500).size, "$id clamps to maxNodes")
            assertEquals(1, parents(id, 0).size, "$id clamps to minNodes")
            assertEquals(emptyList(), parents(id, 0, t = ParamType.TreeP(0, 8)), "$id with zero nodes")
        }
    }

    @Test
    fun structuredShapesAreExact() {
        assertEquals(listOf(-1, 0, 1, 2, 3, 4, 5, 6), parents("bamboo", 8))
        assertEquals(listOf(-1, 0, 0, 0, 0, 0, 0, 0), parents("star", 8))
        assertEquals(listOf(-1, 0, 0, 1, 1, 2, 2, 3), parents("balanced", 8))
        // Broom: a handle of 4 nodes (0-1-2-3) and 4 bristles on node 3.
        assertEquals(listOf(-1, 0, 1, 2, 3, 3, 3, 3), parents("broom", 8))
        // Caterpillar: a spine of 4 nodes (0-1-2-3) and leaves 4..7 dealt round-robin onto it.
        assertEquals(listOf(-1, 0, 1, 2, 0, 1, 2, 3), parents("caterpillar", 8))
        assertEquals(listOf(-1, 0), parents("broom", 2))
        assertEquals(listOf(-1, 0), parents("caterpillar", 2))
        for (id in ids) assertEquals(listOf(-1), parents(id, 1), id)
        // Every structured brush ignores the seed.
        for (id in ids - "random-recursive") assertEquals(parents(id, 64, seed = 1L), parents(id, 64, seed = 2L), id)
    }

    @Test
    fun treeDepthsMatchTheirShapes() {
        fun depth(p: List<Int>): Int {
            val d = IntArray(p.size)
            for (i in 1 until p.size) d[i] = d[p[i]] + 1
            return d.maxOrNull() ?: 0
        }
        assertEquals(63, depth(parents("bamboo", 64)))
        assertEquals(1, depth(parents("star", 64)))
        assertEquals(6, depth(parents("balanced", 64)))
        assertEquals(32, depth(parents("broom", 64)), "handle 0..31, bristles one below")
        assertEquals(32, depth(parents("caterpillar", 64)), "spine 0..31, leaves one below")
    }

    @Test
    fun randomRecursiveIsDeterministicPerSeed() {
        val a = parents("random-recursive", 64, seed = 7L)
        assertEquals(a, parents("random-recursive", 64, seed = 7L))
        assertNotEquals(a, parents("random-recursive", 64, seed = 8L))
        assertTrue(a.drop(2).any { it != 0 } && a.drop(1).withIndex().any { (i, p) -> p != i }, "neither a star nor a bamboo: $a")
    }

    @Test
    fun registryOffersTreeBrushesOnlyForTrees() {
        assertEquals(BrushRegistry.all.map { it.id }.distinct(), BrushRegistry.all.map { it.id }, "brush ids are unique")
        assertEquals(ids, BrushRegistry.forType(type).map { it.id })
        assertEquals(listOf("balanced") + (ids - "balanced"), BrushRegistry.forType(type, listOf("balanced")).map { it.id })
        for (other in listOf(ParamType.IntArrP(0, 8, 0, 9), ParamType.StrP("ab", 0, 8), ParamType.IntervalsP(0, 8, 0, 9), ParamType.IntP(0, 9))) {
            assertTrue(BrushRegistry.forType(other).none { it.id in ids }, "$other")
        }
    }
}
