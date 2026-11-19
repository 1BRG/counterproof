package dev.counterproof.app.corpus

import dev.counterproof.app.engine.capsule.ProofCapsule
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.probe.brush.ThueMorseBrush
import dev.counterproof.app.engine.probe.extremeProbes
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.engine.shrink.FailureSignature
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Every bundled case compiles, its schema extremes are calibrated against the contract, its stored witnesses split,
 * its raw witness reduces to exactly its reference witness, and its runs hash deterministically (blueprint Section 5.3:
 * this test is the authority if a corpus row and the code disagree).
 */
class CorpusIntegrityTest {
    private val engine = CaseFixtures.engine

    private suspend fun corpus(): List<Pair<CaseSpec, CompiledCase>> = CaseFixtures.loadCorpus().map { it to CaseFixtures.compile(it) }

    @Test
    fun indexListsEachBundledCaseOnceAndIdsMatchFolders() = runTest {
        val ids = CaseFixtures.corpusIds()
        assertEquals(2, CaseFixtures.corpusVersion())
        assertEquals(ids.distinct(), ids, "duplicate ids in index.json")
        assertEquals(
            listOf(
                "max-zero-seed", "mean-empty", "second-largest-equal", "window-last", "midpoint-overflow", "sum-int", // R01-R06
                "fraction-compare", "distance-abs", "floor-midpoint", "longest-run", "distinct-sorted", // R07-R11
                "first-occurrence", "two-sum-self", "coins-greedy", "activities-by-start", "knapsack-density", // R12-R16
                "hash-overflow-64", "hash-small-mod", // R21, R22
            ),
            ids,
        )
        for (id in ids) assertEquals(id, CaseFixtures.loadSpec(id).manifest.id, "case.json id of folder $id")
    }

    @Test
    fun everyCaseCompilesWithAResolvedClaim() = runTest {
        for ((spec, case) in corpus()) {
            assertEquals(spec.manifest.lanes.size, case.lanes.size)
            val claim = assertIs<Claim.Refute>(case.claim, spec.id)
            assertEquals(0, claim.suspect, spec.id)
            assertEquals(1, claim.reference, spec.id)
            assertTrue(case.lanes[claim.reference].sealed, "${spec.id}: the Reference is sealed")
            assertNotNull(case.lanes[claim.suspect].target, "${spec.id}: the Suspect carries a //@target")
        }
    }

    /** Section 3.1 rule 6: each schema extreme is either accepted or rejected by a named `require`. */
    @Test
    fun schemaExtremesAreAcceptedOrRejectedByANamedRule() = runTest {
        for ((spec, case) in corpus()) {
            for (probe in case.schema.extremeProbes()) {
                assertTrue(SchemaValidator.isValid(probe, case.schema), "${spec.id}: extreme $probe must be schema valid")
                when (val r = case.contractRunner.run(probe)) {
                    is ContractResult.Ok -> Unit
                    is ContractResult.Violation -> assertTrue(r.isNamedRule, "${spec.id}: extreme $probe rejected by an unnamed rule (${r.kind}: ${r.message})")
                }
            }
        }
    }

    @Test
    fun storedWitnessesAreValidAndSplit() = runTest {
        for ((spec, case) in corpus()) {
            for ((label, witness) in listOf("rawWitness" to spec.manifest.rawWitness, "referenceWitness" to spec.manifest.referenceWitness)) {
                val probe = witness ?: fail("${spec.id}: $label missing")
                val outcome = engine.run(case, probe)
                assertTrue(outcome.valid, "${spec.id}: $label is out of contract: ${outcome.contract}")
                val split = assertIs<Split.Output>(outcome.split, "${spec.id}: $label does not split (${outcome.lanes.map { it.valueText }})")
                assertEquals(2, split.partition.blocks.size, spec.id)
                assertEquals(1f, outcome.reading.proximity, "${spec.id}: $label proximity")
                assertEquals(TargetKind.Authored, outcome.reading.targetKind, spec.id)
                val gauged = engine.gauge(case, probe, engine.session(case))
                assertTrue(gauged.split, "${spec.id}: $label splits on the Gauge too")
            }
        }
    }

    @Test
    fun rawWitnessReducesToTheReferenceWitness() = runTest {
        for ((spec, case) in corpus()) {
            if (spec.id in CaseFixtures.BUDGET_CAPPED) continue // hashOverflowWitnessesAreThueMorsePairs
            val raw = spec.manifest.rawWitness!!
            val expected = spec.manifest.referenceWitness!!
            val keep = FailureSignature.of(case, engine.run(case, raw)) ?: fail("${spec.id}: no failure signature")
            assertEquals(FailureSignature.PairSplit(0, 1), keep, spec.id)
            val frames = engine.reduce(case, raw, keep).toList()
            val last = frames.last()
            assertTrue(last.done, spec.id)
            assertTrue(last.minimal, "${spec.id}: reduction hit the evaluation budget")
            assertEquals(expected, last.probe, "${spec.id}: reduced ${ProbeSize.of(raw)} to ${last.probe}")
            var size = ProbeSize.of(raw)
            for (frame in frames.dropLast(1)) {
                assertTrue(ProbeSize.of(frame.probe) < size, "${spec.id}: ${frame.pass} did not shrink")
                size = ProbeSize.of(frame.probe)
            }
        }
    }

    @Test
    fun referenceWitnessRunsHashDeterministically() = runTest {
        for ((spec, case) in corpus()) {
            val probe: Probe = spec.manifest.referenceWitness!!
            val a = engine.run(case, probe, RunConfig.Standard)
            val b = engine.run(CaseFixtures.compile(spec), probe, RunConfig.Standard)
            assertEquals(a.lanes.size, b.lanes.size)
            for (i in a.lanes.indices) {
                val ha = assertNotNull(a.lanes[i].traceHash, "${spec.id}: lane $i hash")
                assertEquals(ha, b.lanes[i].traceHash, "${spec.id}: lane $i hash differs between compilations")
                assertEquals(a.lanes[i].result, b.lanes[i].result)
            }
            assertEquals(a.pathSignature, b.pathSignature, spec.id)
            assertNotNull(spec.manifest.referenceSeals[ProofCapsule.PLATFORM_DESKTOP], "${spec.id}: no desktop-jvm seals (run GoldenHashWriter)")
            for ((platform, seals) in spec.manifest.referenceSeals) {
                for (seal in seals) {
                    val run = a.lanes[seal.lane]
                    assertEquals(seal.fuel, run.fuel, "${spec.id} $platform lane ${seal.lane} fuel")
                    assertEquals(seal.steps, run.steps, "${spec.id} $platform lane ${seal.lane} steps")
                    assertEquals(seal.hashHi, run.traceHash!!.hi, "${spec.id} $platform lane ${seal.lane} hash")
                    assertEquals(seal.hashLo, run.traceHash!!.lo, "${spec.id} $platform lane ${seal.lane} hash")
                }
            }
        }
    }

    /**
     * R21: the raw witness is exactly what the `thue-morse` brush puts on the Bench (2,048 characters each), and the
     * reference is the shortest Thue-Morse collision for base 131: `t(10)`, 1,024 characters, because
     * `v2(131 - 1) + sum over i in 1..9 of (v2(131^2 - 1) + i - 1) = 1 + 63 = 64` while `t(9)` reaches only 53 bits.
     */
    @Test
    fun hashOverflowWitnessesAreThueMorsePairs() = runTest {
        val spec = CaseFixtures.loadSpec(CaseFixtures.HASH_OVERFLOW_ID)
        val case = CaseFixtures.compile(spec)
        val brushed = engine.applyBrush(case, engine.initialProbe(case), 0, "thue-morse", 8, Rng(42L))
        assertEquals(spec.manifest.rawWitness, brushed, "the raw witness is the brush pair")
        fun pair(k: Int) = Probe(ProbeValue.StrV(ThueMorseBrush.sequence(k, 'a', 'b')), ProbeValue.StrV(ThueMorseBrush.sequence(k, 'b', 'a')))
        assertEquals(pair(11), spec.manifest.rawWitness)
        assertEquals(pair(10), spec.manifest.referenceWitness)

        fun hash64(s: String): Long = s.fold(0L) { h, c -> h * 131L + c.code.toLong() }
        for (k in 10..11) {
            val (s, t) = pair(k).values.map { (it as ProbeValue.StrV).value }
            assertEquals(hash64(s), hash64(t), "t($k) collides in 64 bits")
            assertNotNull(engine.run(case, pair(k)).split, "t($k) splits")
        }
        val (s9, t9) = pair(9).values.map { (it as ProbeValue.StrV).value }
        assertTrue(hash64(s9) != hash64(t9), "t(9) does not collide")
        assertNull(engine.run(case, pair(9)).split, "so t(9) does not split")
    }

    /** R22: the stored pair is the `collision-pair` brush output for seed 42 (8 letters each). */
    @Test
    fun smallModulusWitnessIsTheCollisionPairBrushOutput() = runTest {
        val spec = CaseFixtures.loadSpec("hash-small-mod")
        val case = CaseFixtures.compile(spec)
        val brushed = engine.applyBrush(case, engine.initialProbe(case), 0, "collision-pair", 8, Rng(42L))
        assertEquals(spec.manifest.rawWitness, brushed)
        assertEquals(spec.manifest.referenceWitness, brushed, "already 1-minimal: no pass breaks the pair and keeps the collision")
        val (s, t) = brushed!!.values.map { (it as ProbeValue.StrV).value }
        assertEquals(8, s.length)
        assertFalse(s == t)
    }
}
