package dev.counterproof.app.presentation.components.capsule

import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.engine.capsule.SealGlyphBits
import dev.counterproof.app.engine.casefile.LaneRole

/** Where a capsule's local verification stands (blueprint Section 7.1, the Capsule screen's `verify`). */
enum class CapsuleVerifyStatus { Idle, Running, Verified, Mismatch, Incompatible }

/** One lane embedded in a capsule. A sealed lane's [lines] stay collapsed until the reader unseals it. */
data class CapsuleLaneUi(
    val index: Int,
    val label: String,
    val role: LaneRole,
    val sealed: Boolean,
    /** The source is shown (a sealed lane was unsealed, or an open lane was expanded). */
    val expanded: Boolean = false,
    val lines: List<String> = emptyList(),
    /** Steps this lane ran when sealed; null when the capsule could not be decoded here. */
    val steps: Long? = null,
)

/**
 * Everything [ProofCapsuleCard] draws. [hashHi] is lane 0's high trace-hash word; [glyph] derives from it.
 * [stepsTotal] and [laneCount] feed the "Reproduced on this device" row; [verifyDetail] explains anything else.
 */
data class CapsuleCardUi(
    val id: String,
    val title: String,
    val hashHi: Long,
    val origin: CapsuleOriginKind,
    val originPlatform: String,
    val verify: CapsuleVerifyStatus = CapsuleVerifyStatus.Idle,
    val verifyDetail: String? = null,
    val stepsTotal: Long? = null,
    val laneCount: Int = 0,
    val matchesOtherPlatform: Boolean = false,
    val lanes: List<CapsuleLaneUi> = emptyList(),
    val token: String = "",
    /** The installed case this capsule belongs to; enables Open on Bench. */
    val caseId: String? = null,
    val note: String? = null,
) {
    val glyph: SealGlyphBits get() = SealGlyphBits.of(hashHi)

    /** `9C41-F0AA-12BE-77D3`: the 16 upper-case hex digits of [hashHi] in groups of four. */
    val hashText: String get() = formatHash(hashHi)

    /** A file name for Save: the title as a slug (`longest-increasing-run`), without the extension. */
    val fileName: String get() = slug(title)

    companion object {
        fun formatHash(hashHi: Long): String = hashHi.toULong().toString(16).padStart(16, '0').uppercase().chunked(4).joinToString("-")

        fun slug(text: String): String {
            val slug = text.lowercase().map { if (it.isLetterOrDigit() && it.code < 128) it else '-' }.joinToString("")
                .split('-').filter { it.isNotEmpty() }.joinToString("-")
            return slug.ifEmpty { "capsule" }.take(64)
        }

        /** Readable name of a capsule platform id (`android`, `desktop-jvm`). */
        fun platformLabel(platform: String): String = when (platform) {
            "android" -> "Android"
            "desktop-jvm", "desktop" -> "Desktop JVM"
            else -> platform
        }
    }
}
