package dev.counterproof.app.presentation.components.common

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/** Every action of the Bench keyboard map (blueprint Section 1.3). */
sealed interface BenchKeyAction {
    data object Run : BenchKeyAction
    data object Reduce : BenchKeyAction
    data object Seal : BenchKeyAction
    data class Step(val by: Int) : BenchKeyAction
    data object ScrubBack : BenchKeyAction
    data object Pause : BenchKeyAction
    data object ScrubForward : BenchKeyAction
    data object FirstStep : BenchKeyAction
    data object LastStep : BenchKeyAction
    data object JumpToSplit : BenchKeyAction
    data object ToggleSlice : BenchKeyAction

    /** 0-based lane index (keys 1 to 7). */
    data class ToggleLane(val lane: Int) : BenchKeyAction
    data object Brushes : BenchKeyAction
    data object Fuzz : BenchKeyAction
    data object Undo : BenchKeyAction
    data object Redo : BenchKeyAction
    data object ImportCapsule : BenchKeyAction
    data object ExportTelemetry : BenchKeyAction
}

object BenchKeyMap {
    private val laneKeys = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven)

    /** The action for [key] with the given modifiers, or null when the key is not mapped. Ctrl and Cmd are equivalent. */
    fun actionFor(key: Key, ctrl: Boolean, shift: Boolean): BenchKeyAction? {
        if (ctrl) {
            return when (key) {
                Key.Z -> if (shift) BenchKeyAction.Redo else BenchKeyAction.Undo
                Key.O -> BenchKeyAction.ImportCapsule
                Key.E -> BenchKeyAction.ExportTelemetry
                else -> null
            }
        }
        val lane = laneKeys.indexOf(key)
        if (lane >= 0) return BenchKeyAction.ToggleLane(lane)
        return when (key) {
            Key.Spacebar -> BenchKeyAction.Run
            Key.R -> BenchKeyAction.Reduce
            Key.S -> BenchKeyAction.Seal
            Key.DirectionLeft -> BenchKeyAction.Step(if (shift) -10 else -1)
            Key.DirectionRight -> BenchKeyAction.Step(if (shift) 10 else 1)
            Key.J -> BenchKeyAction.ScrubBack
            Key.K -> BenchKeyAction.Pause
            Key.L -> BenchKeyAction.ScrubForward
            Key.MoveHome -> BenchKeyAction.FirstStep
            Key.MoveEnd -> BenchKeyAction.LastStep
            Key.D -> BenchKeyAction.JumpToSplit
            Key.X -> BenchKeyAction.ToggleSlice
            Key.B -> BenchKeyAction.Brushes
            Key.F -> BenchKeyAction.Fuzz
            else -> null
        }
    }
}

/**
 * The Bench keyboard map, installed once on the Bench root with `onPreviewKeyEvent` so hardware keyboards on tablets get
 * it too. [onAction] returns whether it handled the action; handled key-downs are consumed.
 */
fun Modifier.benchKeyMap(onAction: (BenchKeyAction) -> Boolean): Modifier = onPreviewKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    val action = BenchKeyMap.actionFor(event.key, ctrl = event.isCtrlPressed || event.isMetaPressed, shift = event.isShiftPressed)
    action != null && onAction(action)
}
