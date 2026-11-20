package dev.counterproof.app.presentation.screens.tunnel

import dev.counterproof.app.engine.bots.SaboteurPhase
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.components.tunnel.TunnelBudgetUi
import dev.counterproof.app.presentation.components.tunnel.TunnelHoverUi
import dev.counterproof.app.presentation.components.tunnel.TunnelSeriesUi

/** One brush family chip: [selected] for the next "Run sweep", [swept] once a sweep of it finished. */
data class TunnelFamilyUi(
    val id: String,
    val label: String,
    val selected: Boolean = false,
    val swept: Boolean = false,
    /** Some swept lane broke the budget on this family. */
    val overBudget: Boolean = false,
    /** A sweep of this family is streaming in now. */
    val running: Boolean = false,
)

/**
 * The budget verdict over every swept series. [overBudgetAtN] is the smallest size that broke the budget (on
 * [failingFamily] / [failingLane]); [classExceeded] says the failing (else the selected) series fits confidently above
 * the budget's bound; [fittedLabel] is that series' fit ("n^2", "at least n"). [witnessId] is the stored `COST` witness
 * that Seal recipe seals, and [hasRecipe] whether the verdict carries a reproducible recipe.
 */
data class TunnelVerdictUi(
    val withinBudget: Boolean,
    val overBudgetAtN: Int? = null,
    val failingFamily: String? = null,
    val failingLane: Int? = null,
    val classExceeded: Boolean = false,
    val fittedLabel: String? = null,
    val witnessId: String? = null,
    val hasRecipe: Boolean = false,
    /** The fuel spent at [overBudgetAtN] and what the budget allowed there. */
    val fuelAtBreak: Long? = null,
    val budgetAtBreak: Long? = null,
    /** The trap at [overBudgetAtN] ("stack limit"), when the budget broke by trapping. */
    val trapLabel: String? = null,
) {
    /** Some sweep broke the budget. */
    val failed: Boolean get() = overBudgetAtN != null
}

/**
 * The Saboteur's run in the Tunnel (blueprint Section 6.1): its [phase], the probes it spent of [maxProbes], the family
 * leading the race ([leader], a label) and the most fuel a stressed lane spent so far ([peakFuel]). Once it breaks the
 * budget, [breachAtN] / [breachFuel] / [breachBudget] describe the breach and [climbed] says the climb found it (an
 * evolved probe with no recipe) rather than a family at a size.
 */
data class TunnelSaboteurUi(
    val running: Boolean = false,
    val phase: SaboteurPhase = SaboteurPhase.RACE,
    val probesUsed: Int = 0,
    val maxProbes: Int = 0,
    val leader: String? = null,
    val peakFuel: Long = 0L,
    val breachAtN: Int? = null,
    val breachFuel: Long? = null,
    val breachBudget: Long? = null,
    val climbed: Boolean = false,
    /** The run ended on its own (a breach or a spent budget), not by Stop. */
    val finished: Boolean = false,
) {
    val found: Boolean get() = breachAtN != null
}

/**
 * The Wind Tunnel of one case (blueprint Sections 4.5 and 7.1): the families to sweep, the plotted series with their
 * fits, the Stress budget and its verdict, and the seal of the breaching recipe.
 */
data class TunnelUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val caseId: String = "",
    val caseTitle: String = "",
    val statement: String = "",
    val claim: ClaimKind? = null,
    /** The parameter a sweep grows. */
    val sizeParam: String? = null,
    /** The sizes a sweep runs (doublings from 16 up to the schema maximum). */
    val sizes: List<Int> = emptyList(),
    val families: List<TunnelFamilyUi> = emptyList(),
    val series: List<TunnelSeriesUi> = emptyList(),
    /** The series the guide lines pass through. */
    val selectedSeriesKey: String? = null,
    val budget: TunnelBudgetUi? = null,
    val hovered: TunnelHoverUi? = null,
    val running: Boolean = false,
    /** Null until something was swept (or a stored `COST` witness exists). */
    val verdict: TunnelVerdictUi? = null,
    val sealing: Boolean = false,
    /** The case is closed (a Stress case closes when a sweep breaks its budget). */
    val closed: Boolean = false,
    val reduceMotion: Boolean = false,
    val message: String? = null,
    /** The last (or current) Saboteur run; null until one starts. */
    val saboteur: TunnelSaboteurUi? = null,
) {
    val isStress: Boolean get() = claim == ClaimKind.STRESS

    val selectedFamilies: List<TunnelFamilyUi> get() = families.filter { it.selected }

    val canRun: Boolean get() = !loading && error == null && !running && selectedFamilies.isNotEmpty()

    val canSeal: Boolean get() = verdict?.witnessId != null && !sealing && !running

    /** The Saboteur hunts Stress budgets, one run at a time, never beside a sweep. */
    val canRunSaboteur: Boolean get() = isStress && !loading && error == null && !running
}

sealed interface TunnelUiEvent {
    /** Select or deselect a family for the next "Run sweep". */
    data class FamilyToggled(val family: String) : TunnelUiEvent

    /** Sweep one family now. */
    data class RunFamily(val family: String) : TunnelUiEvent

    /** Sweep every selected family. */
    data object RunSweep : TunnelUiEvent

    /** Cancel the sweep in flight (finished series stay). */
    data object StopSweep : TunnelUiEvent

    data class SeriesVisibilityToggled(val key: String) : TunnelUiEvent

    /** Draw the guide lines through this series. */
    data class SeriesSelected(val key: String) : TunnelUiEvent

    data class PointHovered(val point: TunnelHoverUi?) : TunnelUiEvent

    /** Seal the breaching recipe as a proof capsule. */
    data object SealRecipe : TunnelUiEvent

    /** Let the Saboteur prober hunt the budget (Stress cases; Stop cancels it like a sweep). */
    data object RunSaboteur : TunnelUiEvent

    data object MessageShown : TunnelUiEvent

    /** Handled by the host. */
    data object Back : TunnelUiEvent
}

sealed interface TunnelEffect {
    /** A recipe was sealed: show its capsule. */
    data class OpenCapsule(val capsuleId: String) : TunnelEffect
}
