package dev.counterproof.app.presentation.components.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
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

    /** Ctrl / Cmd + J: show or hide the Desktop bottom Trace drawer. */
    data object ToggleDrawer : BenchKeyAction

    /** Ctrl / Cmd + K: the quick-actions menu. */
    data object QuickActions : BenchKeyAction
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
                Key.J -> BenchKeyAction.ToggleDrawer
                Key.K -> BenchKeyAction.QuickActions
                Key.Enter, Key.NumPadEnter -> BenchKeyAction.Run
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
 * Whether a text field under a keyboard map has focus. A map installed with `onPreviewKeyEvent` sees every key before
 * the focused field does, so it asks [active] first and lets typed letters, digits, Space and arrows through. Text
 * fields join with [textEntry]. Read only from key handlers, so its state is plain (not snapshot) state.
 */
class TextEntryGate {
    private val focused = HashSet<Any>() // membership only

    /** True while any registered text field has focus. */
    val active: Boolean get() = focused.isNotEmpty()

    fun set(owner: Any, hasFocus: Boolean) {
        if (hasFocus) focused += owner else focused -= owner
    }
}

/** The [TextEntryGate] of the nearest keyboard map, or null when none is installed. */
val LocalTextEntryGate = staticCompositionLocalOf<TextEntryGate?> { null }

/** Reports this text field's focus to the nearest [TextEntryGate]; leaving the composition while focused releases it. */
@Composable
fun Modifier.textEntry(): Modifier {
    val gate = LocalTextEntryGate.current ?: return this
    val owner = remember { Any() }
    DisposableEffect(gate, owner) { onDispose { gate.set(owner, false) } }
    return onFocusChanged { gate.set(owner, it.isFocused) }
}

/**
 * The Bench keyboard map, installed once on the Bench root with `onPreviewKeyEvent` so hardware keyboards on tablets get
 * it too. [onAction] returns whether it handled the action; handled key-downs are consumed. Nothing fires while a text
 * field registered with [gate] has focus.
 */
fun Modifier.benchKeyMap(gate: TextEntryGate? = null, onAction: (BenchKeyAction) -> Boolean): Modifier = onPreviewKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown || gate?.active == true) return@onPreviewKeyEvent false
    val action = BenchKeyMap.actionFor(event.key, ctrl = event.isCtrlPressed || event.isMetaPressed, shift = event.isShiftPressed)
    action != null && onAction(action)
}
