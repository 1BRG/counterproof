package dev.counterproof.app.domain.model

/** Where a stored capsule came from. Stored by name in `capsules.origin`. */
enum class CapsuleOriginKind { LOCAL, IMPORTED, BUNDLED }

/**
 * A stored proof capsule as the Ledger and the capsule card see it. The full capsule lives in [token]
 * (`cp1.<payload>.<check>`); [hashHi] / [hashLo] are lane 0's trace hash, for the seal glyph.
 */
data class Capsule(
    val id: String,
    val caseId: String?,
    val witnessId: String?,
    val title: String,
    val token: String,
    val origin: CapsuleOriginKind,
    /** Where it was sealed: `android` or `desktop-jvm`. */
    val originPlatform: String,
    val hashHi: Long,
    val hashLo: Long,
    /** The last verification on this device reproduced every lane. */
    val verifiedHere: Boolean,
    /** A one-line account of the last verification (or why it could not run). */
    val verifyDetail: String? = null,
    val createdAt: Long,
)
