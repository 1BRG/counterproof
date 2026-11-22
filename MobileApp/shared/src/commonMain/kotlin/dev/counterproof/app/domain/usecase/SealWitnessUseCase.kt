@file:OptIn(ExperimentalUuidApi::class)

package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.repository.CapsuleRepository
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.Capsule
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.engine.capsule.CapsuleOrigin
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.capsule.ProofCapsule
import dev.counterproof.app.engine.capsule.VerifyOutcome
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.extensions.nowEpochMillis
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** A freshly sealed capsule: the stored row, the decoded capsule, its local verification and the (possibly reduced) witness. */
data class SealedCapsule(
    val capsule: Capsule,
    val proof: ProofCapsule,
    val outcome: VerifyOutcome,
    val witness: Witness,
)

/**
 * Seals a stored witness as a proof capsule (blueprint Section 4.5):
 *
 * 1. Loads and compiles the witness's case.
 * 2. A witness that is not yet minimal is reduced first (keeping its own failure signature) and the reduced witness is
 *    saved. A Stress witness with a recipe is sealed as its recipe and never reduced.
 * 3. [BenchEngine.seal] runs the lanes and builds the capsule; [CapsuleVerifier] re-runs it at once from the embedded
 *    sources, so a capsule that would not verify elsewhere is caught here.
 * 4. The token ([CapsuleCodec]) is stored as a [CapsuleOriginKind.LOCAL] capsule. Sealing the same capsule bytes twice
 *    returns the stored row (with its verification refreshed) instead of a duplicate.
 *
 * 5. `capsule.sealed` is logged (hash, origin platform, local verification outcome).
 *
 * Engine work runs on [engineDispatcher]. [platform] is `android` or `desktop-jvm` ([capsulePlatformName]).
 */
class SealWitnessUseCase(
    private val cases: CaseRepository,
    private val witnesses: WitnessRepository,
    private val capsules: CapsuleRepository,
    private val engine: BenchEngine,
    private val engineDispatcher: CoroutineDispatcher,
    private val codec: CapsuleCodec = CapsuleCodec,
    private val verifier: CapsuleVerifier = CapsuleVerifier(engine),
    private val platform: String = capsulePlatformName(),
    private val appVersion: String = "",
    private val clock: () -> Long = ::nowEpochMillis,
    private val newId: () -> String = { Uuid.random().toString() },
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) {
    suspend operator fun invoke(witnessId: String, note: String? = null): Result<SealedCapsule> = try {
        Result.success(seal(witnessId, note))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun seal(witnessId: String, note: String?): SealedCapsule {
        val found = witnesses.get(witnessId).getOrThrow() ?: throw NoSuchElementException("No witness $witnessId")
        val spec = cases.loadSpec(found.caseId).getOrThrow() ?: throw NoSuchElementException("No case ${found.caseId}")
        val case = withContext(engineDispatcher) {
            when (val compiled = engine.compile(spec)) {
                is CompileOutcome.Success -> compiled.case
                is CompileOutcome.Failure -> throw IllegalStateException("Case ${spec.id} does not compile: ${compiled.diagnostics.firstOrNull()}")
            }
        }
        val witness = reduceIfNeeded(case, found)
        val recipe = witness.recipe
        val probe = if (recipe != null) {
            withContext(engineDispatcher) { engine.expand(case, recipe) } ?: throw IllegalStateException("The witness recipe ${recipe.family} no longer expands")
        } else {
            witness.minimalProbe
        }
        val now = clock()
        val origin = CapsuleOrigin(platform, appVersion, now)
        val (proof, outcome) = withContext(engineDispatcher) {
            val sealed = engine.seal(case, probe, origin, note, recipe)
            sealed to verifier.verify(sealed)
        }
        val token = codec.encode(proof)
        val detail = CapsuleVerifier.describe(outcome)
        val existing = capsules.findByToken(token).getOrThrow()
        val stored = if (existing != null) {
            capsules.updateVerification(existing.id, outcome.isVerified, detail).getOrThrow() ?: existing
        } else {
            val seal = proof.primarySeal
            Capsule(
                id = newId(),
                caseId = proof.caseId,
                witnessId = witness.id,
                title = proof.title,
                token = token,
                origin = CapsuleOriginKind.LOCAL,
                originPlatform = platform,
                hashHi = seal?.hashHi ?: 0L,
                hashLo = seal?.hashLo ?: 0L,
                verifiedHere = outcome.isVerified,
                verifyDetail = detail,
                createdAt = now,
            ).also { capsules.save(it).getOrThrow() }
        }
        telemetry.log(TelemetryEvents.CAPSULE_SEALED, sessionId = witness.sessionId, caseId = stored.caseId) {
            put("hash", capsuleHashHex(stored.hashHi, stored.hashLo))
            put("originPlatform", stored.originPlatform)
            put("outcome", capsuleOutcomeName(outcome))
        }
        return SealedCapsule(stored, proof, outcome, witness)
    }

    /** Reduces a non-minimal, recipe-less witness under its own failure signature; saves and returns it if it shrank. */
    private suspend fun reduceIfNeeded(case: CompiledCase, witness: Witness): Witness {
        if (witness.isMinimal || witness.recipe != null) return witness
        val final = withContext(engineDispatcher) {
            val outcome = engine.run(case, witness.minimalProbe, RunConfig.Standard)
            val frames = engine.reduce(case, outcome) ?: throw IllegalStateException("The witness no longer splits the lanes")
            frames.last()
        }
        // Splits under Standard fuel but not under the reducer's Fuzz fuel: seal it as it is.
        if (final.pass == BenchEngine.NOT_FAILING) return witness
        val reduced = witness.copy(
            minimalProbe = final.probe,
            isMinimal = final.minimal,
            reductionEvaluations = witness.reductionEvaluations + final.evaluations,
        )
        witnesses.save(reduced).getOrThrow()
        return reduced
    }
}

/** This device's capsule platform name: [ProofCapsule.PLATFORM_ANDROID] or [ProofCapsule.PLATFORM_DESKTOP]. */
fun capsulePlatformName(): String = when (getPlatform()) {
    Platform.Android -> ProofCapsule.PLATFORM_ANDROID
    Platform.Desktop -> ProofCapsule.PLATFORM_DESKTOP
}
