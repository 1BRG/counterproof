package dev.counterproof.app.presentation.screens.rulings

import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.engine.fuzz.StopReason
import dev.counterproof.app.presentation.components.rulings.ArbitrationSummaryUi
import dev.counterproof.app.presentation.components.rulings.ClassRowUi
import dev.counterproof.app.presentation.components.rulings.GuardAlertUi
import dev.counterproof.app.presentation.components.rulings.RulingCardUi
import dev.counterproof.app.presentation.components.rulings.RulingLaneUi
import dev.counterproof.app.presentation.screens.distill.DistillUiState

/** The live fuzzer as the Rulings strip shows it. */
data class FuzzStatusUi(
    val running: Boolean = false,
    val executions: Long = 0,
    /** Executions per second over the current run (monotonic time). */
    val perSecond: Long = 0,
    val coverage: Int = 0,
    /** Epochs merged so far. */
    val epochs: Int = 0,
    val queueSize: Int = 0,
    val openClasses: Int = 0,
    val finished: StopReason? = null,
)

/** What the Compact Rulings shows under the fuzz strip. */
enum class RulingsView { Deck, Classes, Distill }

/**
 * The Rulings of one Arbitrate case (blueprint Section 7.1): the fuzz strip, the deck of open classes (front first),
 * every class and stored ruling, the lanes (struck ones marked; truth only once the case is closed), guard alerts,
 * the Arbitration Complete summary and the inline Distill result.
 */
data class RulingsUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val caseId: String = "",
    val caseTitle: String = "",
    val statement: String = "",
    val fuzz: FuzzStatusUi = FuzzStatusUi(),
    val lanes: List<RulingLaneUi> = emptyList(),
    /** Open classes as cards, the front card first. */
    val cards: List<RulingCardUi> = emptyList(),
    val classes: List<ClassRowUi> = emptyList(),
    val guardAlerts: List<GuardAlertUi> = emptyList(),
    /** The case is closed: stored truth may show. */
    val closed: Boolean = false,
    /** This arbitration completed (at most one lane left, or the fuzzer finished with no open class). */
    val complete: Boolean = false,
    val summary: ArbitrationSummaryUi? = null,
    /** A ruling is being applied. */
    val deciding: Boolean = false,
    /** Decisions refused so far; a new value brings a sent-off card back. */
    val rejections: Int = 0,
    val view: RulingsView = RulingsView.Deck,
    val distill: DistillUiState? = null,
    val distilling: Boolean = false,
    val reduceMotion: Boolean = false,
    val message: String? = null,
) {
    val frontClassId: Int? get() = cards.firstOrNull()?.classId
    val survivors: List<RulingLaneUi> get() = lanes.filter { !it.struck }
    val struck: List<RulingLaneUi> get() = lanes.filter { it.struck }
    val openCount: Int get() = cards.size

    /** The search has not tried a single input yet. */
    val notStarted: Boolean get() = !fuzz.running && fuzz.executions == 0L

    /**
     * Fuzzed and agreed: the search ran, is stopped (paused or finished), and found no disagreement and no guard
     * violation, so every option behaved the same on every input it tried.
     */
    val agreed: Boolean get() = !fuzz.running && classes.isEmpty() && fuzz.executions > 0 && guardAlerts.isEmpty()
}

sealed interface RulingsUiEvent {
    /** Start the fuzzer, or pause it (cancelling the collection; it resumes where it stopped). */
    data object ToggleFuzz : RulingsUiEvent

    data class Decide(val classId: Int, val decision: ArbitrateDecision) : RulingsUiEvent

    /** Bring an open class's card to the front of the deck. */
    data class OpenClass(val classId: Int) : RulingsUiEvent

    data class ViewSelected(val view: RulingsView) : RulingsUiEvent

    /** Distill the live arbitration (its classes, queue, guard witnesses and seed) and show the suite inline. */
    data object Distill : RulingsUiEvent

    data object CloseDistill : RulingsUiEvent

    data object CopySuite : RulingsUiEvent

    /** Asks the host to open FileKit's saver for the inline suite (the ViewModel ignores it). */
    data object SaveSuite : RulingsUiEvent

    data class SuiteSaved(val name: String?, val error: String? = null) : RulingsUiEvent

    /** Delete this case's rulings, restore every lane and start a fresh arbitration. */
    data object ResetArbitration : RulingsUiEvent

    data object MessageShown : RulingsUiEvent

    /** Handled by the host. */
    data object Back : RulingsUiEvent
}
