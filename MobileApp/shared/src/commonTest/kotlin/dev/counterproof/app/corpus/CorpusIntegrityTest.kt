package dev.counterproof.app.corpus

import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.SchemaValidator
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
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
        assertEquals(1, CaseFixtures.corpusVersion())
        assertEquals(ids.distinct(), ids, "duplicate ids in index.json")
        assertEquals(
            listOf("max-zero-seed", "mean-empty", "second-largest-equal", "window-last", "midpoint-overflow", "sum-int", "longest-run", "coins-greedy"),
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
}
