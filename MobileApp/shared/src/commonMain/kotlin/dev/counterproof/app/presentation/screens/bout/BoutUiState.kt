package dev.counterproof.app.presentation.screens.bout

import dev.counterproof.app.domain.model.BoutWinner
import dev.counterproof.app.presentation.screens.bench.BenchBusy
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState

/** The prober as the Bout has revealed it so far (blueprint Section 7.1: name, rigor, revealed probes, best proximity, done). */
data class BoutOpponentUi(
    val proberId: String,
    val displayName: String,
    val rigor: Int,
    val revealedProbes: Int = 0,
    val totalProbes: Int = 0,
    /** The best proximity among the revealed probes, 0..1. */
    val bestProximity: Float = 0f,
    /** The prober's revealed probes split the lanes. */
    val split: Boolean = false,
    /** Every step is revealed (or the Bout ended). */
    val done: Boolean = false,
    /** Why the latest revealed probe was tried, e.g. "seed sorted-down" or "boundary a = -1". */
    val lastNote: String? = null,
)

/** A settled Bout. Ratings are the Rigor before the Bout and after both its updates; null when they could not be read. */
data class BoutResultUi(
    val winner: BoutWinner,
    val humanProbes: Int,
    val proberProbes: Int,
    val ratingBefore: Int?,
    val ratingAfter: Int?,
)

/**
 * The Bout screen: the Bench (the person's probe, Gauge, history and run bar) plus the opponent strip. [bench] is
 * rendered by `BenchScreen`'s content composable.
 */
data class BoutUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val bench: BenchUiState = BenchUiState(),
    val opponent: BoutOpponentUi? = null,
    val result: BoutResultUi? = null,
    /** The person gave up before either side split. */
    val forfeited: Boolean = false,
    /** The person's session, once one was opened by a commit (the Debrief needs it). */
    val sessionId: String? = null,
    /** The result is being stored and rated. */
    val concluding: Boolean = false,
) {
    /** The match is on: loaded, not settled. */
    val live: Boolean get() = !loading && error == null && result == null && !concluding

    val canForfeit: Boolean get() = live

    /** The person's turn number: their next run while the match is live, their last run once it is settled. */
    val turn: Int get() = (bench.history.size + if (live) 1 else 0).coerceAtLeast(1)

    /** The match waits on the person (live, nothing running): the bot only moves after their Run. */
    val yourTurn: Boolean get() = live && bench.busy == BenchBusy.Idle

    /** The Debrief of the person's session (only once the Bout is settled and a probe was committed). */
    val canOpenDebrief: Boolean get() = result != null && sessionId != null
}

sealed interface BoutUiEvent {
    /** A Bench event on the person's side (probe edits, commits, brushes, undo, history...). */
    data class Bench(val event: BenchUiEvent) : BoutUiEvent

    /** Give up: the prober's remaining steps decide between a loss (it splits) and a draw. */
    data object Forfeit : BoutUiEvent

    data object OpenDebrief : BoutUiEvent

    /** Leave the Bout; a live Bout with committed probes is forfeited first. */
    data object Back : BoutUiEvent
}

sealed interface BoutEffect {
    data class OpenDebrief(val sessionId: String) : BoutEffect
    data object Close : BoutEffect
    data class Message(val text: String) : BoutEffect
}
