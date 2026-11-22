@file:OptIn(ExperimentalUuidApi::class)

package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.repository.CapsuleRepository
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.Capsule
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.engine.capsule.CapsuleDecode
import dev.counterproof.app.engine.capsule.CapsuleError
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.capsule.LaneSeal
import dev.counterproof.app.engine.capsule.ProofCapsule
import dev.counterproof.app.engine.capsule.VerifyOutcome
import dev.counterproof.app.engine.casefile.CaseManifest
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** The result of checking a capsule on this device. */
sealed interface CapsuleCheck {
    /**
     * The capsule decoded and was re-run. [outcome] says whether it reproduced; [matchesOtherPlatform] is true when the
     * capsule's lane seals equal the case's `referenceSeals` recorded on another platform. [isNew] is true when an
     * import stored a new row.
     */
    data class Checked(
        val capsule: Capsule,
        val proof: ProofCapsule,
        val outcome: VerifyOutcome,
        val matchesOtherPlatform: Boolean,
        val isNew: Boolean = false,
    ) : CapsuleCheck

    /** The text is not a usable capsule. [capsule] is the stored row when a stored token no longer decodes here. */
    data class Rejected(val error: CapsuleError, val capsule: Capsule? = null) : CapsuleCheck
}

/**
 * Verifies capsules on this device and imports shared ones (blueprint Section 4.5):
 *
 * - [verifyStored]: decodes a stored capsule's token, re-runs it, and records `verifiedHere` / `verifyDetail`. A token
 *   that no longer decodes here (sealed by another VM version) is recorded as unverified and returned as rejected.
 * - [importAndVerify]: decodes any text (a pasted token, a `.cproof` file, a shared message) without throwing on bad
 *   input, re-runs it, and stores it as [CapsuleOriginKind.IMPORTED]; importing a token already stored refreshes that
 *   row instead of adding a duplicate.
 *
 * Both compute `matchesOtherPlatform`: true iff the capsule verified here, its case is installed, its manifest has a `referenceSeals`
 * entry for a platform other than [currentPlatform][verifyStored], and every lane's seal (result, trap kind, steps,
 * fuel, both hash words) equals that entry. This is the cross-device proof without a second device. Repository
 * failures surface as `Result.failure`; capsule problems are [CapsuleCheck.Rejected] or a non-verified outcome. Every
 * check that reaches a result logs `capsule.verified` (hash, origin platform, outcome).
 */
class VerifyCapsuleUseCase(
    private val capsules: CapsuleRepository,
    private val cases: CaseRepository,
    private val verifier: CapsuleVerifier,
    private val engineDispatcher: CoroutineDispatcher,
    private val codec: CapsuleCodec = CapsuleCodec,
    private val clock: () -> Long = ::nowEpochMillis,
    private val newId: () -> String = { Uuid.random().toString() },
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) {
    suspend fun verifyStored(capsuleId: String, currentPlatform: String): Result<CapsuleCheck> = resultOf {
        val stored = capsules.get(capsuleId).getOrThrow() ?: throw NoSuchElementException("No capsule $capsuleId")
        when (val decoded = codec.decode(stored.token)) {
            is CapsuleDecode.Failed -> {
                val updated = capsules.updateVerification(stored.id, false, CapsuleCodec.describe(decoded.error)).getOrThrow()
                CapsuleCheck.Rejected(decoded.error, updated ?: stored)
            }

            is CapsuleDecode.Decoded -> {
                val outcome = withContext(engineDispatcher) { verifier.verify(decoded.capsule) }
                val updated = capsules.updateVerification(stored.id, outcome.isVerified, CapsuleVerifier.describe(outcome)).getOrThrow() ?: stored
                CapsuleCheck.Checked(updated, decoded.capsule, outcome, matchesOtherPlatform(decoded.capsule, outcome, currentPlatform))
            }
        }
    }.onSuccess(::logVerified)

    suspend fun importAndVerify(rawToken: String, currentPlatform: String): Result<CapsuleCheck> = resultOf {
        when (val decoded = codec.decode(rawToken)) {
            is CapsuleDecode.Failed -> CapsuleCheck.Rejected(decoded.error)

            is CapsuleDecode.Decoded -> {
                val proof = decoded.capsule
                val outcome = withContext(engineDispatcher) { verifier.verify(proof) }
                val detail = CapsuleVerifier.describe(outcome)
                val existing = capsules.findByToken(decoded.token).getOrThrow()
                val stored = if (existing != null) {
                    capsules.updateVerification(existing.id, outcome.isVerified, detail).getOrThrow() ?: existing
                } else {
                    val seal = proof.primarySeal
                    Capsule(
                        id = newId(),
                        caseId = proof.caseId,
                        witnessId = null,
                        title = proof.title,
                        token = decoded.token,
                        origin = CapsuleOriginKind.IMPORTED,
                        originPlatform = proof.origin.platform,
                        hashHi = seal?.hashHi ?: 0L,
                        hashLo = seal?.hashLo ?: 0L,
                        verifiedHere = outcome.isVerified,
                        verifyDetail = detail,
                        createdAt = clock(),
                    ).also { capsules.save(it).getOrThrow() }
                }
                CapsuleCheck.Checked(stored, proof, outcome, matchesOtherPlatform(proof, outcome, currentPlatform), isNew = existing == null)
            }
        }
    }.onSuccess(::logVerified)

    private fun logVerified(check: CapsuleCheck) {
        val capsule = when (check) {
            is CapsuleCheck.Checked -> check.capsule
            is CapsuleCheck.Rejected -> check.capsule
        }
        telemetry.log(TelemetryEvents.CAPSULE_VERIFIED, caseId = capsule?.caseId) {
            put("hash", capsule?.let { capsuleHashHex(it.hashHi, it.hashLo) })
            put("originPlatform", capsule?.originPlatform)
            put("outcome", if (check is CapsuleCheck.Checked) capsuleOutcomeName(check.outcome) else OUTCOME_REJECTED)
        }
    }

    /**
     * See the class documentation. Only a capsule that [outcome] verified here can match: its `expected` seals are
     * otherwise just claims (anyone can copy a case's public `referenceSeals` into a capsule whose lanes do something
     * else). A case that is not installed (or cannot be read) never matches.
     */
    private suspend fun matchesOtherPlatform(proof: ProofCapsule, outcome: VerifyOutcome, currentPlatform: String): Boolean {
        if (!outcome.isVerified) return false
        val caseId = proof.caseId ?: return false
        val manifest = cases.loadSpec(caseId).getOrNull()?.manifest ?: return false
        return matchesOtherPlatform(manifest, proof.expected, currentPlatform)
    }

    private suspend fun <T> resultOf(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    companion object {
        /** The `outcome` of a `capsule.verified` event whose text did not decode as a capsule. */
        const val OUTCOME_REJECTED = "Rejected"

        /**
         * True iff [manifest] records seals for a platform other than [currentPlatform] that equal [expected] lane for
         * lane (result hex, trap kind, steps, fuel, hashHi, hashLo).
         */
        fun matchesOtherPlatform(manifest: CaseManifest, expected: List<LaneSeal>, currentPlatform: String): Boolean {
            if (expected.isEmpty()) return false
            val mine = expected.sortedBy { it.lane }
            return manifest.referenceSeals.any { (platform, seals) -> platform != currentPlatform && seals.sortedBy { it.lane } == mine }
        }
    }
}

/** A capsule's primary seal as 32 lowercase hex characters (`hashHi` then `hashLo`), as telemetry records it. */
fun capsuleHashHex(hashHi: Long, hashLo: Long): String = StableHash.hex(hashHi) + StableHash.hex(hashLo)

/** `Verified`, `Mismatch`, `Incompatible` or `Invalid`: the telemetry name of a verification outcome. */
fun capsuleOutcomeName(outcome: VerifyOutcome): String = when (outcome) {
    is VerifyOutcome.Verified -> "Verified"
    is VerifyOutcome.Mismatch -> "Mismatch"
    is VerifyOutcome.Incompatible -> "Incompatible"
    is VerifyOutcome.Invalid -> "Invalid"
}
