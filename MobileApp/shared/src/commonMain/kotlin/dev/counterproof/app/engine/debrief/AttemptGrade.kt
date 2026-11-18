package dev.counterproof.app.engine.debrief

import dev.counterproof.app.engine.probe.ProbeSize

/**
 * The one grade each committed probe gets (blueprint Sections 1.1 and 4.5). Stored by [name] in
 * `probe_attempts.grade`; the presentation layer owns the labels and glyphs.
 */
enum class AttemptGrade {
    /** Produces a split and cannot be reduced. */
    MinimalWitness,

    /** Produces a split; the Debrief states how much it reduces. */
    Witness,

    /** No split, but proximity reached 0.90 or more for the first time. */
    NearMiss,

    /** Raised the best proximity so far. */
    Advance,

    /** Valid, new path, no gain. */
    Hold,

    /** Same path and proximity as an earlier probe. */
    Echo,

    /** Moved away from the split. */
    Drift,

    /** Failed a `require`. */
    OutOfContract,
    ;

    val isWitness: Boolean get() = this == MinimalWitness || this == Witness

    companion object {
        /** The grade stored under [name], or null for null / unknown names. */
        fun fromName(name: String?): AttemptGrade? = entries.firstOrNull { it.name == name }
    }
}

/** What the classifier needs to know about one committed probe. */
data class AttemptFacts(
    /** 1-based position within the session. */
    val ordinal: Int,
    val valid: Boolean,
    val split: Boolean,
    val proximity: Float,
    val pathSignature: Long,
    val size: ProbeSize,
    /** Set for witnesses once Reduce has run: the size of the reduced witness. */
    val reducedSize: ProbeSize? = null,
)

/** One probe with its grade. [reducibleBy] is set for a reduced [AttemptGrade.Witness]: `1 - reduced / elements`. */
data class GradedAttempt(val facts: AttemptFacts, val grade: AttemptGrade, val reducibleBy: Float? = null)
