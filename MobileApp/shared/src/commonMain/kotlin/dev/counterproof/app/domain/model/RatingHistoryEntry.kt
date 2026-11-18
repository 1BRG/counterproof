package dev.counterproof.app.domain.model

/** One point of an actor's rating history: the triple after a rated session, appended in order of [seq]. */
data class RatingHistoryEntry(
    /** Insertion order; 0 for an entry not stored yet. */
    val seq: Long = 0,
    /** [BenchSession.ACTOR_ME], a prober or agent id, or `case:<caseId>` for a case's Resilience. */
    val actorId: String,
    val rating: RatingSnapshot,
    val sessionId: String?,
    val at: Long,
)
