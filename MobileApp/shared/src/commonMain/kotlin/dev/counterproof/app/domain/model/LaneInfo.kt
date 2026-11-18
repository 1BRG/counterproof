package dev.counterproof.app.domain.model

import dev.counterproof.app.engine.casefile.LaneRole

/** Whether a lane still takes part in the case. A ruling or a guard can strike it. */
enum class LaneStatus { ACTIVE, STRUCK }

/** One lane of a stored case. [id] is `"<caseId>#<ordinal>"`. */
data class LaneInfo(
    val id: String,
    val caseId: String,
    val ordinal: Int,
    val label: String,
    val role: LaneRole,
    val sealed: Boolean,
    val sourceText: String,
    /** `AUTHORED`, `AGENT:<model>`, `MUTANT:<operator>` or `IMPORTED`. */
    val origin: String,
    val status: LaneStatus = LaneStatus.ACTIVE,
    val struckByRulingId: String? = null,
    /** Bundled Arbitrate truth; never shown before the case is closed. */
    val truthCorrect: Boolean? = null,
) {
    val isStruck: Boolean get() = status == LaneStatus.STRUCK

    companion object {
        const val ORIGIN_AUTHORED = "AUTHORED"
        const val ORIGIN_IMPORTED = "IMPORTED"

        fun idOf(caseId: String, ordinal: Int): String = "$caseId#$ordinal"
    }
}
