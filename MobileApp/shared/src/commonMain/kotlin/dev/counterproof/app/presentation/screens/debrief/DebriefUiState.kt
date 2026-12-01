package dev.counterproof.app.presentation.screens.debrief

import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.presentation.screens.bench.offersBotMatch

/** One committed probe with its grade (blueprint Section 4.5). [reducibleBy] is `1 - reduced / elements` once reduced. */
data class DebriefAttemptUi(
    val ordinal: Int,
    val grade: AttemptGrade?,
    val proximity: Float,
    val elements: Int,
    val probeText: String,
    val valid: Boolean = true,
    val reducibleBy: Float? = null,
)

/**
 * One ruling of an Arbitrate session (blueprint Section 4.5): the class representative, the vote, the guard flags and,
 * only for a closed case with stored truth, whether it matched ([matchedTruth] comes from `Ruling.revealedIf`).
 */
data class DebriefRulingUi(
    val id: String,
    val representative: String,
    val partition: String,
    val decision: String,
    val guardTexts: List<String> = emptyList(),
    val struckLanes: List<Int> = emptyList(),
    val matchedTruth: Boolean? = null,
)

/** A rating as the Debrief shows it: rounded, with its deviation and band. */
data class DebriefRatingUi(val rating: Int, val deviation: Int, val band: String) {
    /** Glicko-2 deviation above 110: shown with a separate `Provisional` pill (never a trailing `?`). */
    val provisional: Boolean get() = deviation > 110
    val text: String get() = "$rating"
}

/** The Debrief of one session (blueprint Sections 1.2 step 7 and 7.1). */
data class DebriefUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val sessionId: String = "",
    val caseId: String? = null,
    val caseTitle: String = "",
    val family: String = "",
    val claim: ClaimKind? = null,
    val outcome: SessionOutcome? = null,
    /** False while the session is still open on the Bench (grades may still change). */
    val finished: Boolean = false,
    val attempts: List<DebriefAttemptUi> = emptyList(),
    /** 0..100; null for a session closed without probes. */
    val efficiency: Int? = null,
    /** The Glicko-2 score of the session (1.0 clean, 0.75 assisted, 0.0 none). */
    val score: Double? = null,
    val validProbes: Int = 0,
    val totalProbes: Int = 0,
    val parProbes: Int = 0,
    val ratingBefore: DebriefRatingUi? = null,
    val ratingAfter: DebriefRatingUi? = null,
    val resilienceBefore: Int? = null,
    val resilienceAfter: Int? = null,
    /** The session's best witness (newest minimal, else newest) as literals, e.g. `[0, 0]`. */
    val yourWitness: String? = null,
    val yourWitnessElements: Int? = null,
    val yourWitnessMinimal: Boolean = false,
    val witnessId: String? = null,
    /** The case's reference witness from its manifest, when it ships one. */
    val referenceWitness: String? = null,
    val referenceElements: Int? = null,
    val sealing: Boolean = false,
    /** Set once Seal stored a capsule. */
    val capsuleId: String? = null,
    /** Transient feedback (a failed seal, no next case). */
    val message: String? = null,
    /** Arbitrate sessions: the session's rulings, oldest first (truth masked until the case is closed). */
    val rulings: List<DebriefRulingUi> = emptyList(),
    val caseClosed: Boolean = false,
    /** The prober a Bout on this case would face (the one rated closest to your Rigor); null on Arbitrate cases. */
    val boutOpponentId: String? = null,
    val boutOpponentName: String? = null,
) {
    val canDistill: Boolean get() = caseId != null

    /** Probers are offered on Find the Bug and Version History cases only ([offersBotMatch]). */
    val canBout: Boolean get() = caseId != null && boutOpponentId != null && offersBotMatch(claim)

    val isArbitrate: Boolean get() = claim == ClaimKind.ARBITRATE

    /** Rigor after minus before; null when the session was not rated. */
    val rigorDelta: Int? get() = if (ratingBefore != null && ratingAfter != null) ratingAfter.rating - ratingBefore.rating else null

    val canReplay: Boolean get() = witnessId != null

    /** The Detective explains the session's witness; it needs the witness and its case. */
    val canAskDetective: Boolean get() = witnessId != null && caseId != null
    val canSeal: Boolean get() = witnessId != null && !sealing

    /** How your witness compares in size with the case's reference witness; null when either is missing. */
    val witnessComparison: WitnessComparison?
        get() {
            val mine = yourWitnessElements ?: return null
            val reference = referenceElements ?: return null
            return when {
                mine < reference -> WitnessComparison.Smaller
                mine == reference -> WitnessComparison.Equal
                else -> WitnessComparison.Larger
            }
        }
}

enum class WitnessComparison { Smaller, Equal, Larger }

sealed interface DebriefUiEvent {
    data object OpenReplay : DebriefUiEvent
    data object Seal : DebriefUiEvent

    /** Opens the next unsolved case in corpus order on the Bench. */
    data object NextCase : DebriefUiEvent

    /** Distill the case's witnesses and rulings into a `kotlin.test` suite ([DebriefEffect.OpenDistill]). */
    data object Distill : DebriefUiEvent

    /** Start a Bout on this case against the suggested prober ([DebriefEffect.OpenBout]). */
    data object StartBout : DebriefUiEvent

    /** Ask the Detective to explain the session's witness ([DebriefEffect.OpenDetective]). */
    data object AskDetective : DebriefUiEvent

    /** Close the sheet, pop the route, or leave the Inspector tab (handled by the host). */
    data object Back : DebriefUiEvent
}

/** One-off effects for the host (sheet, pushed route or Inspector tab). */
sealed interface DebriefEffect {
    data class OpenReplay(val witnessId: String) : DebriefEffect
    data class OpenCapsule(val capsuleId: String) : DebriefEffect

    /** Push the Distill route for [caseId]. */
    data class OpenDistill(val caseId: String) : DebriefEffect

    /** Push the Bout route: [caseId] against prober [proberId]. */
    data class OpenBout(val caseId: String, val proberId: String) : DebriefEffect

    /** Push the Agent run route with the Detective on [witnessId] of [caseId]. */
    data class OpenDetective(val caseId: String, val witnessId: String) : DebriefEffect

    /** The next case is open on the Bench: dismiss the Debrief and show the Bench. */
    data object ShowBench : DebriefEffect
}
