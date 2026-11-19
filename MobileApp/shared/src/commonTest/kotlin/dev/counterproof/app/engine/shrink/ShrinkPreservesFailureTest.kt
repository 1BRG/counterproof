package dev.counterproof.app.engine.shrink

import dev.counterproof.app.engine.KiteTestSupport.ints
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamSpec
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.probe.defaultProbe
import dev.counterproof.app.engine.probe.mutate.Mutator
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Every accepted reduction step keeps the failure, and every pass candidate is valid and strictly smaller. */
class ShrinkPreservesFailureTest {
    private val engine = CaseFixtures.engine

    @Test
    fun everyFrameOfACorpusReductionStillFails() = runTest {
        // Cases with a raw witness (Refute); an Arbitrate reference witness is already minimal (CorpusIntegrityTest).
        for (spec in CaseFixtures.loadCorpus().filter { it.manifest.rawWitness != null }) {
            val case = CaseFixtures.compile(spec)
            val raw = spec.manifest.rawWitness!!
            val keep = FailureSignature.of(case, engine.run(case, raw))!!
            val check = FailurePredicate(case, keep)
            var size = ProbeSize.of(raw)
            for (frame in engine.reduce(case, raw, keep).toList()) {
                assertTrue(check.holds(frame.probe), "${spec.id}: frame ${frame.pass} ${frame.probe} lost the failure")
                assertTrue(engine.run(case, frame.probe).split != null, "${spec.id}: ${frame.probe} no longer splits")
                if (!frame.done) {
                    assertEquals(size, frame.sizeBefore)
                    assertTrue(frame.sizeAfter < frame.sizeBefore, "${spec.id}: ${frame.pass} did not shrink")
                    size = frame.sizeAfter
                }
            }
        }
    }

    private val schemas = listOf(
        InputSchema(listOf(ParamSpec("a", ParamType.IntArrP(0, 12, -50, 50)), ParamSpec("k", ParamType.IntP(-3, 40)))),
        InputSchema(listOf(ParamSpec("a", ParamType.IntArrP(2, 12, 5, 900)))),
        InputSchema(listOf(ParamSpec("xs", ParamType.LongArrP(1, 10, -5_000_000_000L, 5_000_000_000L)), ParamSpec("flag", ParamType.BoolP))),
        InputSchema(listOf(ParamSpec("s", ParamType.StrP("abc", 0, 10)), ParamSpec("t", ParamType.StrP("xy", 2, 6)))),
        InputSchema(listOf(ParamSpec("iv", ParamType.IntervalsP(1, 8, -20, 20)))),
        InputSchema(listOf(ParamSpec("t", ParamType.TreeP(1, 12)))),
        InputSchema(listOf(ParamSpec("g", ParamType.GraphP(1, 7, 12, false, 1, 9, true)))),
        InputSchema(listOf(ParamSpec("g", ParamType.GraphP(2, 6, 10, true, -4, 4, false)), ParamSpec("n", ParamType.LongP(-10, 10)))),
    )

    @Test
    fun everyPassYieldsOnlyValidStrictlySmallerDistinctCandidates() {
        val rng = Rng(20251122)
        for (schema in schemas) {
            var probe = schema.defaultProbe()
            repeat(60) {
                probe = Mutator.mutate(probe, schema, rng)
                val size = ProbeSize.of(probe)
                for (pass in ShrinkPasses.default) {
                    val seen = HashSet<ProbeSize>()
                    for (c in pass.candidates(probe, schema)) {
                        assertTrue(SchemaValidator.isValid(c, schema), "${pass.name} produced invalid $c from $probe")
                        val s = ProbeSize.of(c)
                        assertTrue(s < size, "${pass.name}: $c is not smaller than $probe")
                        assertTrue(seen.add(s), "${pass.name}: duplicate $c")
                    }
                }
            }
        }
    }

    /** A synthetic predicate over each schema's first parameter: reduction keeps it, and the result is 1-minimal. */
    @Test
    fun syntheticPredicatesAreKeptAndReducedToOneMinimal() = runTest {
        fun weight(v: ProbeValue): Long = when (v) {
            is ProbeValue.IntArrV -> v.values.sumOf { kotlin.math.abs(it.toLong()) }
            is ProbeValue.LongArrV -> v.values.sumOf { if (it == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(it) }
            is ProbeValue.StrV -> v.value.count { it != v.value.firstOrNull() }.toLong() + v.value.length
            is ProbeValue.IntervalsV -> v.items.sumOf { (it.end - it.start).toLong() + 1 }
            is ProbeValue.TreeV -> v.parent.size.toLong()
            is ProbeValue.GraphV -> v.edges.size.toLong() + v.n
            else -> 0L
        }
        val rng = Rng(7)
        for (schema in schemas) {
            var probe = schema.defaultProbe()
            repeat(40) { probe = Mutator.mutate(probe, schema, rng) }
            val threshold = (weight(probe.values[0]) / 2).coerceAtLeast(1)
            val holds = { p: Probe -> SchemaValidator.isValid(p, schema) && weight(p.values[0]) >= threshold }
            if (!holds(probe)) continue
            val frames = Shrinker(ShrinkPasses.default, schema, holds).reduce(probe, ShrinkBudget(20_000)).toList()
            frames.forEach { assertTrue(holds(it.probe), "${schema.params[0].type}: lost the predicate at ${it.probe}") }
            val last = frames.last()
            assertTrue(last.minimal)
            for (pass in ShrinkPasses.default) {
                for (c in pass.candidates(last.probe, schema)) assertFalse(holds(c), "${pass.name}: $c still holds; ${last.probe} is not 1-minimal")
            }
        }
    }

    @Test
    fun reductionIsColdAndCancellable() = runTest {
        val case = CaseFixtures.longestRun()
        val flow = engine.reduce(case, Probe(ints(7, 3, 3, 9, 4, 4, 8, 1, 6)), FailureSignature.PairSplit(0, 1))
        val firstOnly = flow.take(1).toList()
        assertEquals(1, firstOnly.size)
        assertFalse(firstOnly[0].done)
        assertEquals(flow.toList(), flow.toList(), "each collection replays the same reduction")
    }

    @Test
    fun aProbeThatDoesNotFailIsReturnedAsIs() = runTest {
        val case = CaseFixtures.longestRun()
        val frames = engine.reduce(case, Probe(ints(1, 2, 3)), FailureSignature.PairSplit(0, 1)).toList()
        assertEquals(1, frames.size)
        assertEquals(Probe(ints(1, 2, 3)), frames.single().probe)
        assertTrue(frames.single().done)
        assertFalse(frames.single().minimal)
        assertEquals(dev.counterproof.app.engine.run.BenchEngine.NOT_FAILING, frames.single().pass, "[1, 1, 3] would split, but it is not a reduction of [1, 2, 3]")
    }
}
