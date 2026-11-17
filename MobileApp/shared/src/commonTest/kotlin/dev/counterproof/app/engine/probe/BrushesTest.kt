package dev.counterproof.app.engine.probe

import dev.counterproof.app.engine.probe.brush.Brush
import dev.counterproof.app.engine.probe.brush.BrushRegistry
import dev.counterproof.app.engine.probe.brush.CollisionSearch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BrushesTest {
    private val letters = "abcdefghijklmnopqrstuvwxyz"

    private val schema = InputSchema(
        listOf(
            ParamSpec("n", ParamType.IntP(-50, 50)),
            ParamSpec("big", ParamType.LongP(-1_000_000_000_000L, 1_000_000_000_000L)),
            ParamSpec("a", ParamType.IntArrP(0, 20, -100, 100)),
            ParamSpec("la", ParamType.LongArrP(1, 20, 5L, 1000L)),
            ParamSpec("s", ParamType.StrP(letters, 0, 32)),
            ParamSpec("iv", ParamType.IntervalsP(0, 10, -100, 100)),
            ParamSpec("narrow", ParamType.IntArrP(2, 3, 7, 8)),
        ),
    )

    private fun apply(id: String, type: ParamType, size: Int = 10, seed: Long = 1L): ProbeValue {
        val brush = assertNotNull(BrushRegistry.byId(id), "brush $id")
        assertTrue(brush.appliesTo(type), "$id applies to $type")
        val out = Repairer.repairValue(brush.apply(type.defaultValue(), type, size, Rng(seed)), type)
        assertEquals(ValidationResult.Valid, SchemaValidator.validateValue(out, type), "$id on $type")
        return out
    }

    private fun ints(id: String, size: Int = 10, seed: Long = 1L): List<Int> = (apply(id, schema.params[2].type, size, seed) as ProbeValue.IntArrV).values

    private fun intervals(id: String, size: Int = 6, seed: Long = 1L): List<IntervalV> = (apply(id, schema.params[5].type, size, seed) as ProbeValue.IntervalsV).items

    private fun str(id: String, size: Int = 9, seed: Long = 1L): String = (apply(id, schema.params[4].type, size, seed) as ProbeValue.StrV).value

    @Test
    fun registryIdsAreUniqueAndCoverTheBlueprint() {
        val ids = BrushRegistry.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        val expected = listOf(
            "min", "max", "zero", "one", "minus-one", "max-minus-one",
            "sorted-up", "sorted-down", "all-equal", "two-values", "extremes", "organ-pipe", "sawtooth", "dup-pairs",
            "distinct", "single", "empty", "random",
            "all-same", "alternating", "palindrome", "thue-morse", "collision-pair",
            "touching", "nested", "identical", "disjoint", "chain-overlap", "point", "reverse-order",
        )
        for (id in expected) assertNotNull(BrushRegistry.byId(id), id)
        assertEquals(null, BrushRegistry.byId("nope"))
    }

    @Test
    fun forTypePutsFeaturedFirst() {
        val type = schema.params[2].type
        val plain = BrushRegistry.forType(type)
        assertTrue(plain.all { it.appliesTo(type) })
        assertEquals("sorted-up", plain.first().id)
        assertEquals("random", plain.last().id)
        val featured = BrushRegistry.forType(type, listOf("extremes", "palindrome", "dup-pairs"))
        assertEquals(listOf("extremes", "dup-pairs"), featured.take(2).map { it.id })
        assertEquals(plain.size, featured.size)
        assertEquals(plain.map { it.id }.toSet(), featured.map { it.id }.toSet())
        assertEquals(listOf("min", "max", "zero", "one", "minus-one", "max-minus-one"), BrushRegistry.forType(ParamType.IntP(0, 1)).map { it.id })
        assertTrue(BrushRegistry.forType(ParamType.BoolP).isEmpty())
    }

    @Test
    fun everyBrushYieldsValidValuesForEveryApplicableParameter() {
        for (brush in BrushRegistry.all) {
            for ((i, spec) in schema.params.withIndex()) {
                if (!brush.appliesTo(spec.type)) continue
                for (size in listOf(0, 1, 5, 25)) {
                    for (seed in 1L..3L) {
                        val rng = Rng(seed)
                        val v = brush.apply(spec.type.defaultValue(), spec.type, size, rng)
                        assertEquals(ValidationResult.Valid, SchemaValidator.validateValue(v, spec.type), "${brush.id} on ${spec.name} size $size: $v")
                        val p = brush.applyToProbe(schema.defaultProbe(), i, schema, size, Rng(seed))
                        assertEquals(ValidationResult.Valid, SchemaValidator.validate(p, schema), "${brush.id} probe on ${spec.name}")
                    }
                }
            }
        }
    }

    @Test
    fun brushesAreDeterministic() {
        for (brush in BrushRegistry.all) {
            for ((i, spec) in schema.params.withIndex()) {
                if (!brush.appliesTo(spec.type)) continue
                val a = brush.applyToProbe(schema.defaultProbe(), i, schema, 7, Rng(99L))
                val b = brush.applyToProbe(schema.defaultProbe(), i, schema, 7, Rng(99L))
                assertEquals(a, b, brush.id)
            }
        }
    }

    @Test
    fun scalarBrushes() {
        val t = ParamType.IntP(-50, 50)
        assertEquals(ProbeValue.IntV(-50), apply("min", t))
        assertEquals(ProbeValue.IntV(50), apply("max", t))
        assertEquals(ProbeValue.IntV(0), apply("zero", t))
        assertEquals(ProbeValue.IntV(1), apply("one", t))
        assertEquals(ProbeValue.IntV(-1), apply("minus-one", t))
        assertEquals(ProbeValue.IntV(49), apply("max-minus-one", t))
        // Clamped into the schema range.
        val pos = ParamType.IntP(5, 9)
        assertEquals(ProbeValue.IntV(5), apply("zero", pos))
        assertEquals(ProbeValue.IntV(5), apply("minus-one", pos))
        val full = ParamType.LongP(Long.MIN_VALUE, Long.MAX_VALUE)
        assertEquals(ProbeValue.LongV(Long.MIN_VALUE), apply("min", full))
        assertEquals(ProbeValue.LongV(Long.MAX_VALUE - 1), apply("max-minus-one", full))
        assertEquals(ProbeValue.LongV(Long.MIN_VALUE), apply("max-minus-one", ParamType.LongP(Long.MIN_VALUE, Long.MIN_VALUE)))
    }

    @Test
    fun arrayBrushShapes() {
        for (seed in 1L..5L) {
            val up = ints("sorted-up", seed = seed)
            assertEquals(10, up.size)
            assertTrue(up.zipWithNext().all { (x, y) -> x <= y }, "sorted-up $up")
            val down = ints("sorted-down", seed = seed)
            assertTrue(down.zipWithNext().all { (x, y) -> x >= y }, "sorted-down $down")
            assertEquals(1, ints("all-equal", seed = seed).toSet().size)
            assertEquals(2, ints("two-values", seed = seed).toSet().size)
            val dup = ints("dup-pairs", seed = seed)
            assertTrue((dup.indices step 2).all { dup[it] == dup[it + 1] }, "dup-pairs $dup")
            val distinct = ints("distinct", seed = seed)
            assertEquals(distinct.size, distinct.toSet().size)
        }
        assertEquals(List(10) { if (it % 2 == 0) -100 else 100 }, ints("extremes"))
        val pipe = ints("organ-pipe", size = 9)
        assertEquals(pipe, pipe.reversed())
        assertTrue(pipe.subList(0, 5).zipWithNext().all { (x, y) -> x < y }, "organ-pipe rises $pipe")
        val saw = ints("sawtooth", size = 12)
        assertTrue(saw.zipWithNext().count { (x, y) -> y < x } >= 2, "sawtooth drops $saw")
        assertEquals(1, ints("single").size)
        assertEquals(0, ints("empty").size)
        // `single` and `empty` respect minLength.
        assertEquals(1, (apply("empty", ParamType.LongArrP(1, 20, 5L, 1000L)) as ProbeValue.LongArrV).values.size)
        assertEquals(2, (apply("single", ParamType.IntArrP(2, 3, 7, 8)) as ProbeValue.IntArrV).values.size)
        // Sorting is a transform of the current array when there is one.
        val t = schema.params[2].type
        val sorted = BrushRegistry.byId("sorted-up")!!.apply(ProbeValue.IntArrV(listOf(3, -1, 2)), t, 10, Rng(1L))
        assertEquals(ProbeValue.IntArrV(listOf(-1, 2, 3)), sorted)
    }

    @Test
    fun stringBrushShapes() {
        assertEquals(1, str("all-same").toSet().size)
        val alt = str("alternating")
        assertEquals("ababababa", alt)
        for (seed in 1L..5L) {
            val p = str("palindrome", seed = seed)
            assertEquals(9, p.length)
            assertEquals(p, p.reversed())
        }
        assertEquals(9, str("random").length)
    }

    @Test
    fun thueMorseCollidesModulo2To64() {
        val pair = InputSchema(listOf(ParamSpec("s", ParamType.StrP("ab", 1, 4096)), ParamSpec("t", ParamType.StrP("ab", 1, 4096))))
        val p = BrushRegistry.byId("thue-morse")!!.applyToProbe(pair.defaultProbe(), 0, pair, 0, Rng(1L))
        assertEquals(ValidationResult.Valid, SchemaValidator.validate(p, pair))
        val s = (p.values[0] as ProbeValue.StrV).value
        val t = (p.values[1] as ProbeValue.StrV).value
        assertEquals(2048, s.length)
        assertNotEquals(s, t)
        assertTrue(s.startsWith("abbabaab"))
        for (base in listOf(31L, 131L, 1_000_003L)) {
            assertEquals(wrappingHash(s, base), wrappingHash(t, base), "base $base")
        }
        // Not a collision under an ordinary prime modulus.
        assertNotEquals(primeHash(s, 131L, 1_000_000_007L), primeHash(t, 131L, 1_000_000_007L))
    }

    @Test
    fun collisionSearchFindsAPairUnderAPrimeModulus() {
        val pair = assertNotNull(CollisionSearch.findPairOrNull(letters, 8, 131L, 1_000_000_007L, Rng(2024L), maxDraws = 200_000))
        val (a, b) = pair
        assertNotEquals(a, b)
        assertEquals(8, a.length)
        assertEquals(8, b.length)
        assertTrue(a.all { it in letters } && b.all { it in letters })
        assertEquals(primeHash(a, 131L, 1_000_000_007L), primeHash(b, 131L, 1_000_000_007L))
        assertEquals(primeHash(a, 131L, 1_000_000_007L), CollisionSearch.hash(a, 131L, 1_000_000_007L))
        // Deterministic for a seed.
        assertEquals(pair, CollisionSearch.findPairOrNull(letters, 8, 131L, 1_000_000_007L, Rng(2024L), maxDraws = 200_000))
        // A one-letter alphabet cannot collide.
        assertEquals(null, CollisionSearch.findPairOrNull("a", 8, 131L, 1_000_000_007L, Rng(1L)))
    }

    @Test
    fun collisionPairBrushFillsTwoStringsWithTheHintedHash() {
        val two = InputSchema(listOf(ParamSpec("s", ParamType.StrP(letters, 1, 20)), ParamSpec("k", ParamType.IntP(0, 9)), ParamSpec("t", ParamType.StrP(letters, 1, 20))))
        val brush: Brush = BrushRegistry.byId("collision-pair")!!
        val hint = HashHint(257L, 998_244_353L)
        val p = brush.applyToProbe(two.defaultProbe(), 2, two, 0, Rng(5L), hint)
        assertEquals(ValidationResult.Valid, SchemaValidator.validate(p, two))
        val s = (p.values[0] as ProbeValue.StrV).value
        val t = (p.values[2] as ProbeValue.StrV).value
        assertNotEquals(s, t)
        assertEquals(8, s.length)
        assertEquals(primeHash(s, 257L, 998_244_353L), primeHash(t, 257L, 998_244_353L))
        assertEquals(ProbeValue.IntV(0), p.values[1])
        // Default hint is base 131 modulo 1e9+7.
        val q = brush.applyToProbe(two.defaultProbe(), 0, two, 0, Rng(6L))
        val qs = (q.values[0] as ProbeValue.StrV).value
        val qt = (q.values[2] as ProbeValue.StrV).value
        assertEquals(primeHash(qs, 131L, 1_000_000_007L), primeHash(qt, 131L, 1_000_000_007L))
    }

    @Test
    fun intervalBrushShapes() {
        for (seed in 1L..5L) {
            val touching = intervals("touching", seed = seed)
            assertEquals(6, touching.size)
            assertTrue(touching.zipWithNext().all { (a, b) -> a.end == b.start }, "touching $touching")
            val nested = intervals("nested", seed = seed)
            val outer = nested.first()
            assertTrue(nested.all { outer.start <= it.start && it.end <= outer.end }, "nested $nested")
            assertTrue(nested.zipWithNext().all { (a, b) -> a.start <= b.start && b.end <= a.end }, "nested chain $nested")
            assertEquals(1, intervals("identical", seed = seed).toSet().size)
            val disjoint = intervals("disjoint", seed = seed)
            assertTrue(disjoint.zipWithNext().all { (a, b) -> a.end < b.start }, "disjoint $disjoint")
            val chain = intervals("chain-overlap", seed = seed)
            assertTrue(chain.zipWithNext().all { (a, b) -> b.start < a.end && a.end < b.end }, "chain-overlap $chain")
            assertTrue(intervals("point", seed = seed).all { it.start == it.end })
            val rev = intervals("reverse-order", seed = seed)
            assertTrue(rev.zipWithNext().all { (a, b) -> a.start > b.start }, "reverse-order $rev")
            assertEquals(6, intervals("random", seed = seed).size)
        }
    }

    private fun wrappingHash(s: String, base: Long): Long {
        var h = 0L
        for (c in s) h = h * base + c.code
        return h
    }

    private fun primeHash(s: String, base: Long, modulus: Long): Long {
        var h = 0L
        for (c in s) h = (h * base + c.code) % modulus
        return h
    }
}
