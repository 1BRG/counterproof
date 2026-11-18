package dev.counterproof.app.engine.capsule

import dev.counterproof.app.engine.casefile.CaseManifest
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.LaneManifest
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.LaneRun
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.engine.tunnel.RecipeExpander
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.engine.vm.RunConfig

/** The verdict of re-running a capsule on this device. */
sealed interface VerifyOutcome {
    /** Every lane reproduced its seal and the split has the sealed kind. [platform] is where it was sealed. */
    data class Verified(val platform: String, val laneCount: Int) : VerifyOutcome

    /** Lane [lane] (or -1 for the split) produced [actual] where the capsule promises [expected] for [field]. */
    data class Mismatch(val lane: Int, val field: String, val expected: String, val actual: String) : VerifyOutcome

    /** Sealed by another Kite VM version; nothing was run. */
    data class Incompatible(val capsuleVm: Int, val localVm: Int) : VerifyOutcome

    /** The capsule cannot be run: it does not compile, the probe breaks the schema or contract, or it is malformed. */
    data class Invalid(val reason: String) : VerifyOutcome

    val isVerified: Boolean get() = this is Verified
}

/**
 * Re-runs a [ProofCapsule] from its own embedded sources (blueprint Section 4.5):
 *
 * 1. `vmVersion` must equal [localVmVersion] (`Kite.VM_VERSION`), else [VerifyOutcome.Incompatible].
 * 2. The contract and every lane compile from the embedded sources, else [VerifyOutcome.Invalid].
 * 3. A recipe is expanded with [RecipeExpander]; the schema and contract must accept the probe.
 * 4. Every lane runs with [RunConfig.Standard].
 * 5. Each lane's result bytes or trap kind, `steps`, `fuel` and both hash words are compared with `expected`
 *    ([VerifyOutcome.Mismatch] names the first lane and field that differ).
 * 6. The split is recomputed and its kind compared.
 *
 * Never throws on a hostile or damaged capsule: anything that cannot run is [VerifyOutcome.Invalid].
 */
class CapsuleVerifier(private val engine: BenchEngine, private val localVmVersion: Int = Kite.VM_VERSION) {
    fun verify(capsule: ProofCapsule): VerifyOutcome {
        if (capsule.vmVersion != localVmVersion) return VerifyOutcome.Incompatible(capsule.vmVersion, localVmVersion)
        if (capsule.format != ProofCapsule.FORMAT) return VerifyOutcome.Invalid("unsupported capsule format ${capsule.format}")
        if (!capsule.hasSingleInput) return VerifyOutcome.Invalid("a capsule carries exactly one of probe and recipe")
        if (capsule.lanes.isEmpty()) return VerifyOutcome.Invalid("the capsule has no lanes")
        val sealedLanes = capsule.expected.map { it.lane }
        if (sealedLanes.sorted() != capsule.lanes.indices.toList()) {
            return VerifyOutcome.Invalid("expected seals cover lanes $sealedLanes, not 0..${capsule.lanes.size - 1}")
        }
        return try {
            run(capsule)
        } catch (e: RuntimeException) {
            VerifyOutcome.Invalid("the capsule could not be run: ${e.message ?: e::class.simpleName}")
        }
    }

    private fun run(capsule: ProofCapsule): VerifyOutcome {
        val case = when (val compiled = engine.compile(specOf(capsule))) {
            is CompileOutcome.Success -> compiled.case

            is CompileOutcome.Failure -> {
                val first = compiled.diagnostics.firstOrNull()
                val where = first?.let { "${it.file}:${it.diagnostic.span.line}: ${it.diagnostic.message}" } ?: "unknown error"
                return VerifyOutcome.Invalid("does not compile ($where)")
            }
        }
        val probe = capsule.probe
            ?: capsule.recipe?.let { RecipeExpander.expand(it, capsule.schema, capsule.sizeParam, capsule.hashHint) }
            ?: return VerifyOutcome.Invalid("the recipe ${capsule.recipe?.family} does not expand on this schema")
        val outcome = engine.run(case, probe, RunConfig.Standard)
        val contract = outcome.contract
        if (contract is ContractResult.Violation) return VerifyOutcome.Invalid("the probe is out of contract: ${contract.message}")
        for (seal in capsule.expected.sortedBy { it.lane }) {
            val run = outcome.lane(seal.lane) ?: return VerifyOutcome.Invalid("lane ${seal.lane} did not run")
            mismatch(seal, run)?.let { return it }
        }
        val actualKind = outcome.split?.capsuleKind()
        if (actualKind != capsule.split.kind) {
            return VerifyOutcome.Mismatch(-1, FIELD_SPLIT, capsule.split.kind.name, actualKind?.name ?: "none")
        }
        return VerifyOutcome.Verified(capsule.origin.platform, capsule.lanes.size)
    }

    private fun mismatch(seal: LaneSeal, run: LaneRun): VerifyOutcome.Mismatch? {
        val lane = seal.lane
        val actualHex = run.result?.hex
        val actualTrap = run.trap?.kind
        if (seal.trapKind != actualTrap) {
            return VerifyOutcome.Mismatch(lane, FIELD_TRAP, seal.trapKind?.name ?: "none", actualTrap?.name ?: "none")
        }
        if (seal.resultHex != actualHex) {
            return VerifyOutcome.Mismatch(lane, FIELD_RESULT, renderHex(seal.resultHex), renderHex(actualHex))
        }
        if (seal.steps != run.steps) return VerifyOutcome.Mismatch(lane, FIELD_STEPS, "${seal.steps}", "${run.steps}")
        if (seal.fuel != run.fuel) return VerifyOutcome.Mismatch(lane, FIELD_FUEL, "${seal.fuel}", "${run.fuel}")
        val hash = run.traceHash ?: return VerifyOutcome.Mismatch(lane, FIELD_HASH_HI, hex(seal.hashHi), "none")
        if (seal.hashHi != hash.hi) return VerifyOutcome.Mismatch(lane, FIELD_HASH_HI, hex(seal.hashHi), hex(hash.hi))
        if (seal.hashLo != hash.lo) return VerifyOutcome.Mismatch(lane, FIELD_HASH_LO, hex(seal.hashLo), hex(hash.lo))
        return null
    }

    companion object {
        const val FIELD_RESULT = "result"
        const val FIELD_TRAP = "trap"
        const val FIELD_STEPS = "steps"
        const val FIELD_FUEL = "fuel"
        const val FIELD_HASH_HI = "hashHi"
        const val FIELD_HASH_LO = "hashLo"
        const val FIELD_SPLIT = "split"

        /** The id a capsule's rebuilt case gets when the capsule names none. */
        const val ANONYMOUS_CASE_ID = "capsule"

        /** Rebuilds a compilable [CaseSpec] from the capsule's embedded claim, schema, contract and lanes. */
        fun specOf(capsule: ProofCapsule): CaseSpec = CaseSpec(
            CaseManifest(
                id = capsule.caseId ?: ANONYMOUS_CASE_ID,
                title = capsule.title,
                claim = capsule.claim,
                family = "capsule",
                statement = capsule.note ?: capsule.title,
                schema = capsule.schema,
                lanes = capsule.lanes.mapIndexed { i, lane -> LaneManifest("lane_$i.kite", lane.label, lane.role, lane.sealed) },
                guards = capsule.guards,
                budget = capsule.budget,
                sizeParam = capsule.sizeParam,
                hashHint = capsule.hashHint,
            ),
            capsule.contractSource,
            capsule.lanes.map { it.source },
        )

        /** A split's capsule kind. */
        fun Split.capsuleKind(): CapsuleSplitKind = when (this) {
            is Split.Output -> CapsuleSplitKind.OUTPUT
            is Split.State -> CapsuleSplitKind.STATE
            is Split.Cost -> CapsuleSplitKind.COST
            is Split.Guarded -> CapsuleSplitKind.GUARD
        }

        /** A one-line description of [outcome] for `capsules.verifyDetail`. */
        fun describe(outcome: VerifyOutcome): String = when (outcome) {
            is VerifyOutcome.Verified -> "Verified: ${outcome.laneCount} lanes reproduced the seal from ${outcome.platform}"

            is VerifyOutcome.Mismatch -> {
                val who = if (outcome.lane < 0) "the split" else "lane ${outcome.lane}"
                "Mismatch: $who ${outcome.field} expected ${outcome.expected}, got ${outcome.actual}"
            }

            is VerifyOutcome.Incompatible -> "Incompatible: sealed with Kite VM ${outcome.capsuleVm}, this build runs VM ${outcome.localVm}"

            is VerifyOutcome.Invalid -> "Invalid: ${outcome.reason}"
        }

        private fun hex(word: Long): String = StableHash.hex(word)

        /** The rendered value of canonical result bytes given as hex, or the hex itself if it does not decode. */
        private fun renderHex(text: String?): String {
            if (text == null) return "none"
            if (text.length % 2 != 0) return text
            val bytes = ByteArray(text.length / 2)
            for (i in bytes.indices) {
                val hi = text[2 * i].digitToIntOrNull(16) ?: return text
                val lo = text[2 * i + 1].digitToIntOrNull(16) ?: return text
                bytes[i] = (hi * 16 + lo).toByte()
            }
            return try {
                ProbeCodec.render(bytes)
            } catch (e: RuntimeException) {
                text
            }
        }
    }
}
