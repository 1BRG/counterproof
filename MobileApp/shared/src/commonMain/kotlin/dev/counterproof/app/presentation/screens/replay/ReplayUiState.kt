package dev.counterproof.app.presentation.screens.replay

import dev.counterproof.app.presentation.components.replay.TraceAction
import dev.counterproof.app.presentation.components.replay.TraceUi
import dev.counterproof.app.presentation.screens.bench.LaneUi

/**
 * Trace Replay of a stored witness (blueprint Section 7.1, Replay row): the case and witness header, the lanes' source
 * with line heat, and the recorded run ([trace]: tracks, playhead, split, Slice, Watch, fork, transport).
 */
data class ReplayUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val caseId: String? = null,
    /** The replayed witness, once it is loaded. */
    val witnessId: String? = null,
    val title: String = "",
    val statement: String = "",
    /** The replayed (minimal) probe, as literals: `[0, 0]`. */
    val witnessText: String = "",
    val minimal: Boolean = false,
    /** The stored split description ("Suspect 2 · Reference 1"). */
    val splitText: String? = null,
    val lanes: List<LaneUi> = emptyList(),
    val trace: TraceUi? = null,
) {
    val selectedLane: Int get() = trace?.selectedLane ?: lanes.firstOrNull()?.index ?: 0

    /** The Detective can explain this witness once its case and trace are loaded. */
    val canAskDetective: Boolean get() = caseId != null && witnessId != null && trace != null
}

/** One-off effects for the screen shell. */
sealed interface ReplayEffect {
    /** Start the Detective on [witnessId] of [caseId]. */
    data class AskDetective(val caseId: String, val witnessId: String) : ReplayEffect
}

sealed interface ReplayUiEvent {
    data class Seek(val step: Long) : ReplayUiEvent
    data class StepBy(val delta: Int) : ReplayUiEvent
    data object JumpToSplit : ReplayUiEvent
    data object ToggleSlice : ReplayUiEvent
    data object TogglePlay : ReplayUiEvent
    data object CycleSpeed : ReplayUiEvent
    data class SelectLane(val index: Int) : ReplayUiEvent
    data class HoverVar(val name: String?) : ReplayUiEvent
    data class Fork(val lane: Int, val slot: Int, val name: String, val newValue: Long) : ReplayUiEvent
    data object ClearFork : ReplayUiEvent

    /** Ask the Detective to explain this witness ([ReplayEffect.AskDetective]). */
    data object AskDetective : ReplayUiEvent

    /** Handled by the screen (navigation), never by the ViewModel. */
    data object Back : ReplayUiEvent

    companion object {
        fun of(action: TraceAction): ReplayUiEvent = when (action) {
            is TraceAction.Seek -> Seek(action.step)
            is TraceAction.StepBy -> StepBy(action.delta)
            TraceAction.JumpToSplit -> JumpToSplit
            TraceAction.ToggleSlice -> ToggleSlice
            TraceAction.TogglePlay -> TogglePlay
            TraceAction.CycleSpeed -> CycleSpeed
            is TraceAction.SelectLane -> SelectLane(action.index)
            is TraceAction.HoverVar -> HoverVar(action.name)
            is TraceAction.Fork -> Fork(action.lane, action.slot, action.name, action.newValue)
            TraceAction.ClearFork -> ClearFork
        }
    }
}
