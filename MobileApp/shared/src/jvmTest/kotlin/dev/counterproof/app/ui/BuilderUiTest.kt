package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.presentation.components.builder.ArrayBarsEditor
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

    /** Three bars on a symlog range (-2e9..2e9), where a drag cannot land on 600; no tail slot (maxLength = 3). */
    private class Bars {
        var values by mutableStateOf(listOf(3L, 9L, 4L))
        var commits = 0
    }

    private fun ComposeUiTest.bars(): Bars {
        val b = Bars()
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(300.dp)) {
                    ArrayBarsEditor(
                        values = b.values,
                        lo = -2_000_000_000,
                        hi = 2_000_000_000,
                        minLength = 1,
                        maxLength = 3,
                        label = "a",
                        onChange = { b.values = it },
                        onCommit = { b.commits++ },
                    )
                }
            }
        }
        waitForIdle()
        return b
    }

    private fun ComposeUiTest.type(vararg keys: String) {
        onNode(hasText("Clear") and hasClickAction()).performClick()
        keys.forEach { onNode(hasText(it) and hasClickAction()).performClick() }
        onNode(hasText("Done") and hasClickAction()).performClick()
        waitForIdle()
    }

    @Test
    fun `a double tap on a bar opens the keypad and commits the exact value`() = runComposeUiTest {
        val b = bars()

        // Below the baseline of bar 1, away from its value readout, so only the double tap opens the keypad.
        onNodeWithContentDescription("Structure builder for a").performTouchInput { doubleClick(Offset(width / 2f, height * 0.62f)) }
        waitForIdle()
        onNodeWithContentDescription("a[1]").assertExists()
        type("6", "0", "0")

        assertEquals(listOf(3L, 600L, 4L), b.values)
        assertEquals(1, b.commits, "the keypad commits once")
        onNodeWithContentDescription("a[1]").assertDoesNotExist()
    }

    @Test
    fun `a tap on a bar's index label opens the keypad and cancel keeps the array`() = runComposeUiTest {
        val b = bars()

        onNodeWithContentDescription("Structure builder for a").performTouchInput { click(Offset(width * 5f / 6f, height - 6f)) }
        waitForIdle()
        onNodeWithContentDescription("a[2]").assertExists()
        onNode(hasText("Cancel") and hasClickAction()).performClick()
        waitForIdle()

        onNodeWithContentDescription("a[2]").assertDoesNotExist()
        assertEquals(listOf(3L, 9L, 4L), b.values)
        assertEquals(0, b.commits)
    }

    @Test
    fun `a single tap in the plot does nothing`() = runComposeUiTest {
        val b = bars()

        onNodeWithContentDescription("Structure builder for a").performTouchInput { click(Offset(width / 6f, height * 0.62f)) }
        waitForIdle()

        onNodeWithContentDescription("a[0]").assertDoesNotExist()
        assertEquals(listOf(3L, 9L, 4L), b.values)
    }

    @Test
    fun `the long-press menu offers Edit value and commits through the keypad`() = runComposeUiTest {
        val b = bars()

        onNodeWithContentDescription("Structure builder for a").performTouchInput { longClick(Offset(width / 6f, height * 0.62f)) }
        waitForIdle()
        onNodeWithText("Edit value…").performClick()
        waitForIdle()
        onNodeWithContentDescription("a[0]").assertExists()
        type("1", "2", "3", "4", "5", "6", "7")

        assertEquals(listOf(1_234_567L, 9L, 4L), b.values)
        assertEquals(1, b.commits)
    }
}
