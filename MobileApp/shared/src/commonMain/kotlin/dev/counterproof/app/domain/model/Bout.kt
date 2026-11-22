package dev.counterproof.app.domain.model

import dev.counterproof.app.domain.usecase.SessionConclusion
import dev.counterproof.app.engine.bots.Prober
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.Probe

/** Who took a Bout (blueprint Section 6.1). */
enum class BoutWinner(
    /** The Glicko-2 score of the person against the prober. */
    val score: Double,
) {
    /** The person split first. */
    Human(1.0),

    /** The prober split first, or the person forfeited against a prober that splits. */
    Prober(0.0),

    /** Neither side split. */
    Draw(0.5),
}

/** One probe of the prober's precomputed session, as the Bout reveals it. */
data class BoutStep(
    /** 1-based, in the order the prober evaluated it. */
    val ordinal: Int,
    val probe: Probe,
    val proximity: Float,
    val split: Boolean,
    val note: String,
)

/**
 * A Bout ready to play: the compiled [case] both sides probe, the [prober] and its whole session computed up front
 * ([steps], stopping at its first split), revealed one step every [paceMs].
 */
data class PreparedBout(
    /** Unique per prepared Bout; the history key of a Bout without a human session. */
    val id: String,
    val case: CompiledCase,
    val prober: Prober,
    val steps: List<BoutStep>,
    val paceMs: Long,
    /** The seed the prober's session ran with. */
    val seed: Long = 0L,
) {
    val probesUsed: Int get() = steps.size

    /** The prober's session ended on a split (its last step). */
    val foundSplit: Boolean get() = steps.lastOrNull()?.split == true

    /** The prober's split step, or null when it never splits. */
    val splitStep: BoutStep? get() = steps.lastOrNull()?.takeIf { it.split }
}

/**
 * A settled Bout. [ratingBefore] is the person's Rigor before the Bout (before the case session was rated) and
 * [ratingAfter] after both the case session and the extra result against the prober.
 */
data class BoutConclusion(
    val winner: BoutWinner,
    val humanProbes: Int,
    val proberProbes: Int,
    val boutScore: Double,
    val ratingBefore: RatingSnapshot?,
    val ratingAfter: RatingSnapshot?,
    /** The person's case session, concluded as usual; null when they never committed a probe. */
    val caseConclusion: SessionConclusion?,
    /** The Bout had already been settled: nothing was re-rated. */
    val alreadyConcluded: Boolean = false,
)
