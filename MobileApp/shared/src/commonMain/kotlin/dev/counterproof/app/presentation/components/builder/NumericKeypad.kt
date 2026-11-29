package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.keypad_cancel
import dev.counterproof.app.generated.resources.keypad_clear
import dev.counterproof.app.generated.resources.keypad_done
import dev.counterproof.app.generated.resources.keypad_range
import dev.counterproof.app.generated.resources.keypad_title
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * Applies one keypad key to [text] while the whole of it is still selected ([selected]: the keypad just opened), the way
 * a text field with its text selected takes a key: a digit replaces it (typing `5` over `25` gives `5`, not `255`) and
 * `<` clears it. `-` still toggles the sign of the value shown.
 */
internal fun keypadInput(text: String, key: Char, selected: Boolean): String = when {
    !selected || key == '-' -> keypadInput(text, key)
    key == '<' -> ""
    key in '0'..'9' -> keypadInput("", key)
    else -> text
}

/** Applies one keypad key to the text being typed: digits, `-` toggles the sign, `<` deletes. At most 20 characters. */
internal fun keypadInput(text: String, key: Char): String = when (key) {
    '-' -> if (text.startsWith("-")) text.drop(1) else "-$text"

    '<' -> text.dropLast(1)

    in '0'..'9' -> {
        val digits = text.removePrefix("-")
        val next = if (digits == "0") key.toString() else digits + key
        if (next.length > 19) text else (if (text.startsWith("-")) "-" else "") + next
    }

    else -> text
}

/** The typed value when it parses and lies in `lo..hi`; null otherwise. */
internal fun keypadValue(text: String, lo: Long, hi: Long): Long? = text.toLongOrNull()?.takeIf { it in lo..hi }

/** The [keypadInput] key a hardware key types: digits (row or numpad), minus toggles the sign, Backspace deletes. */
internal fun keypadKeyOf(key: Key): Char? = when (key) {
    Key.Zero, Key.NumPad0 -> '0'
    Key.One, Key.NumPad1 -> '1'
    Key.Two, Key.NumPad2 -> '2'
    Key.Three, Key.NumPad3 -> '3'
    Key.Four, Key.NumPad4 -> '4'
    Key.Five, Key.NumPad5 -> '5'
    Key.Six, Key.NumPad6 -> '6'
    Key.Seven, Key.NumPad7 -> '7'
    Key.Eight, Key.NumPad8 -> '8'
    Key.Nine, Key.NumPad9 -> '9'
    Key.Minus, Key.NumPadSubtract -> '-'
    Key.Backspace -> '<'
    else -> null
}

/**
 * A numeric keypad for an exact value in `lo..hi`. Done is enabled only for a value in range. It opens with the current
 * value selected, so the first digit replaces it rather than appending to it. It takes focus when it opens and reads keys
 * before anything inside it (`onPreviewKeyEvent`), so a hardware keyboard types into it (digits, minus, Backspace) and
 * Enter is always Done: its buttons never take focus, so Enter can never press the key last clicked. Those keys never
 * reach the Bench keyboard map underneath; Escape dismisses the dialog.
 */
@Composable
fun NumericKeypad(
    title: String,
    initial: Long,
    lo: Long,
    hi: Long,
    onDone: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) { NumericKeypadContent(title, initial, lo, hi, onDone, onDismiss) }
}

/** The keypad body without its dialog window, for previews and embedding. */
@Composable
fun NumericKeypadContent(
    title: String,
    initial: Long,
    lo: Long,
    hi: Long,
    onDone: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial.toString()) }
    // The opening value is selected: the first key replaces it.
    var selected by remember { mutableStateOf(true) }
    val value = keypadValue(text, lo, hi)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun press(key: Char) {
        text = keypadInput(text, key, selected)
        selected = false
    }

    fun confirm() {
        keypadValue(text, lo, hi)?.let(onDone)
    }
    val noFocus = Modifier.focusProperties { canFocus = false }
    val selectedState = if (selected) "selected" else null
    run {
        Column(
            Modifier
                .focusRequester(focus)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val typed = keypadKeyOf(event.key)
                    when {
                        typed != null -> {
                            press(typed)
                            true
                        }

                        event.key == Key.Enter || event.key == Key.NumPadEnter -> {
                            confirm()
                            true
                        }

                        else -> false
                    }
                }
                .width(300.dp)
                .background(BenchTokens.SurfaceRaised, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MonoText(stringResource(Res.string.keypad_title, title), style = MonoType.value)
            MonoText(stringResource(Res.string.keypad_range, lo.toString(), hi.toString()), style = MonoType.caption)
            Row(Modifier.fillMaxWidth().background(BenchTokens.Surface, RoundedCornerShape(8.dp)).padding(12.dp)) {
                // While selected the value sits on a selection tint, as in a text field with its text selected.
                MonoText(
                    text.ifEmpty { " " },
                    modifier = Modifier
                        .then(if (selected && text.isNotEmpty()) Modifier.background(KeypadSelection, RoundedCornerShape(4.dp)) else Modifier)
                        .semantics {
                            contentDescription = title
                            selectedState?.let { stateDescription = it }
                        },
                    style = MonoType.value.copy(fontSize = 24.sp),
                    color = if (value == null) BenchTokens.Contract else BenchTokens.TextPrimary,
                    maxLines = 1,
                )
            }
            listOf("123", "456", "789", "-0<").forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { key ->
                        OutlinedButton(onClick = { press(key) }, modifier = noFocus.weight(1f).heightIn(min = BenchTokens.MinTouch)) {
                            Text(
                                when (key) {
                                    '-' -> "±"
                                    '<' -> "⌫"
                                    else -> key.toString()
                                },
                                style = MonoType.value,
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    text = ""
                    selected = false
                }, modifier = noFocus) { Text(stringResource(Res.string.keypad_clear)) }
                TextButton(onClick = onDismiss, modifier = noFocus) { Text(stringResource(Res.string.keypad_cancel)) }
                Button(
                    onClick = ::confirm,
                    enabled = value != null,
                    modifier = noFocus,
                    colors = ButtonDefaults.buttonColors(containerColor = BenchTokens.GaugeFill, contentColor = BenchTokens.Surface),
                ) { Text(stringResource(Res.string.keypad_done)) }
            }
        }
    }
}

/** The selection tint behind a value the next key replaces (`buggyAccent` at 30 %). */
private val KeypadSelection = CounterproofColors.buggyAccent.copy(alpha = 0.3f)

@Preview
@Composable
private fun NumericKeypadPreview() {
    CounterproofPreviewTheme {
        NumericKeypadContent(title = "a[3]", initial = 9, lo = -1000, hi = 1000, onDone = {}, onDismiss = {})
    }
}
