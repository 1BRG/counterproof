package dev.counterproof.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.presentation.components.builder.NumericKeypadContent
import dev.counterproof.app.presentation.components.builder.StructureBuilder
import dev.counterproof.app.presentation.screens.bench.ParamUi
import kotlin.test.Test
import kotlin.test.assertEquals

/** Builder gestures and keyboard input, headless. */
@OptIn(ExperimentalTestApi::class)
class BuilderUiTest {
    @Test
    fun `a stepper uses the bounds of the selected parameter after a tab switch`() = runComposeUiTest {
        // Two Int parameters share the editor's call site; k stops at 5, n goes to 1000.
        var params by mutableStateOf(
            listOf(
                ParamUi("k", ParamType.IntP(1, 5), ProbeValue.IntV(5)),
                ParamUi("n", ParamType.IntP(0, 1000), ProbeValue.IntV(5)),
            ),
        )
        var selected by mutableIntStateOf(0)
        setContent {
            AppTheme(isDarkMode = true) {
                StructureBuilder(
                    params = params,
                    selected = selected,
                    onSelect = { selected = it },
                    onChange = { p, v -> params = params.mapIndexed { i, x -> if (i == p) x.copy(value = v) else x } },
                    onCommit = {},
                    onBrush = { _, _ -> },
                )
            }
        }
        onNodeWithContentDescription("Increase k").performClick() // composes and uses k's gesture handler first
        waitForIdle()

        selected = 1
        waitForIdle()
        onNodeWithContentDescription("Increase n").performClick()
        waitForIdle()

        assertEquals(ProbeValue.IntV(6), params[1].value, "the + button must not clamp n to k's maximum")
    }

    @Test
    fun `the keypad takes focus and types from a hardware keyboard`() = runComposeUiTest {
        var done: Long? = null
        setContent {
            AppTheme(isDarkMode = true) {
                NumericKeypadContent(title = "a[3]", initial = 9, lo = -1000, hi = 1000, onDone = { done = it }, onDismiss = {})
            }
        }
        waitForIdle()

        onRoot().performKeyInput {
            pressKey(Key.Backspace)
            pressKey(Key.Four)
            pressKey(Key.Two)
            pressKey(Key.Minus)
            pressKey(Key.Enter)
        }
        waitForIdle()

        assertEquals(-42L, done)
    }
}
