package dev.counterproof.app.domain.model

/** Who played a session. */
enum class ActorKind { HUMAN, PROBER, AGENT }

/** How a finished session ended. */
enum class SessionOutcome { WITNESS, ABANDONED, BUDGET }

/** One attempt at a case by one actor: a human on the Bench, a local prober, or an agent. */
data class BenchSession(
    val id: String,
    val caseId: String,
    val actorKind: ActorKind,
    /** `"me"`, a prober id such as `"scatter"`, or `"adversary:<model>"`. */
    val actorId: String,
    val seed: Long,
    /** `android` or `desktop-jvm`. */
    val platform: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val outcome: SessionOutcome? = null,
    val score: Double? = null,
    val probesTotal: Int = 0,
    val probesValid: Int = 0,
    val revealsUsed: Int = 0,
    val efficiency: Int? = null,
    val ratingBefore: Double? = null,
    val ratingAfter: Double? = null,
) {
    val isFinished: Boolean get() = endedAt != null

    companion object {
        /** The actor id of the person using this device. */
        const val ACTOR_ME = "me"
    }
}

/** One cell of the Ledger's family grid: an actor's finished sessions on one fault family. */
data class FamilyStat(
    val family: String,
    val played: Int,
    val won: Int,
    /** Mean efficiency over sessions that have one; null when none do. */
    val meanEfficiency: Double?,
)
