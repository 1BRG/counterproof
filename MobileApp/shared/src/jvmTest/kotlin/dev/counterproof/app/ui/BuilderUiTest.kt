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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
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
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.presentation.components.builder.ArrayBarsEditor
import dev.counterproof.app.presentation.components.builder.IntervalsEditor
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

    @Test
    fun `the keypad opens with its value selected so the first digit replaces it`() = runComposeUiTest {
        var done: Long? = null
        setContent {
            AppTheme(isDarkMode = true) {
                NumericKeypadContent(title = "a[0]", initial = 25, lo = -1000, hi = 1000, onDone = { done = it }, onDismiss = {})
            }
        }
        waitForIdle()

        onNode(hasText("5") and hasClickAction()).performClick()
        onNodeWithText("Done").performClick()
        waitForIdle()

        assertEquals(5L, done, "typing 5 over 25 gives 5, not 255")
    }

    @Test
    fun `Enter is always Done, even right after a keypad button was clicked`() = runComposeUiTest {
        var done: Long? = null
        var cancelled = 0
        setContent {
            AppTheme(isDarkMode = true) {
                NumericKeypadContent(title = "a[0]", initial = 25, lo = -1000, hi = 1000, onDone = { done = it }, onDismiss = { cancelled++ })
            }
        }
        waitForIdle()

        onNode(hasText("7") and hasClickAction()).performClick()
        onNode(hasText("Cancel") and hasClickAction()).assertIsDisplayed()
        onRoot().performKeyInput {
            pressKey(Key.Three)
            pressKey(Key.Enter)
        }
        waitForIdle()

        assertEquals(73L, done, "Enter confirms the typed value instead of pressing the 7 again")
        assertEquals(0, cancelled)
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
    fun `the x under a bar deletes it in one tap`() = runComposeUiTest {
        val b = bars()

        onNodeWithContentDescription("Delete a[1]").assertHasClickAction().performClick()
        waitForIdle()

        assertEquals(listOf(3L, 4L), b.values)
        assertEquals(1, b.commits)
        onNodeWithContentDescription("Delete a[0]").performClick()
        waitForIdle()
        assertEquals(listOf(4L), b.values)
        onNodeWithContentDescription("Delete a[0]").assertDoesNotExist() // minLength = 1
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

    /** One parameter in a [StructureBuilder] 424 dp wide: an interval line of -100..100 spans 392 dp after 16 dp pads. */
    private class Built {
        var params by mutableStateOf(emptyList<ParamUi>())
        var commits = 0
        val value: ProbeValue get() = params.single().value
    }

    private fun ComposeUiTest.built(param: ParamUi, enabled: Boolean = true): Built {
        val b = Built().apply { params = listOf(param) }
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(424.dp)) {
                    StructureBuilder(
                        params = b.params,
                        selected = 0,
                        onSelect = {},
                        onChange = { i, v -> b.params = b.params.mapIndexed { j, p -> if (j == i) p.copy(value = v) else p } },
                        onCommit = { b.commits++ },
                        onBrush = { _, _ -> },
                        enabled = enabled,
                    )
                }
            }
        }
        waitForIdle()
        return b
    }

    private val intervalsType = ParamType.IntervalsP(minCount = 0, maxCount = 32, min = -100, max = 100)

    private fun intervals(vararg pairs: Pair<Int, Int>) = ProbeValue.IntervalsV(pairs.map { IntervalV(it.first, it.second) })

    /** The number line runs from a 16 dp pad to 16 dp short of the 40 dp column of `×` buttons. */
    private fun TouchInjectionScope.lineX(v: Int): Float {
        val left = 16.dp.toPx()
        return left + (v + 100) / 200f * (width - 2 * left - 40.dp.toPx())
    }

    private fun TouchInjectionScope.rowY(row: Int): Float = 32.dp.toPx() + 40.dp.toPx() * row + 20.dp.toPx()

    @Test
    fun `dragging an interval end near a neighbour snaps it there and makes touching intervals`() = runComposeUiTest {
        val b = built(ParamUi("intervals", intervalsType, intervals(0 to 10, 20 to 40), builderMax = 8))
        onNodeWithText("This input is set with presets", substring = true).assertDoesNotExist()

        onNodeWithContentDescription("Structure builder for intervals").performTouchInput {
            down(Offset(lineX(10), rowY(0)))
            moveTo(Offset(lineX(10) + 30.dp.toPx(), rowY(0)))
            moveTo(Offset(lineX(20) + 3.dp.toPx(), rowY(0))) // within the 6 dp snap of interval 1's start
            up()
        }
        waitForIdle()

        assertEquals(intervals(0 to 20, 20 to 40), b.value)
        assertEquals(1, b.commits, "committed on release")
        onNodeWithContentDescription("Structure builder for intervals").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 intervals: [0, 20], [20, 40]"))
    }

    @Test
    fun `dragging an interval body moves it without changing its width`() = runComposeUiTest {
        val b = built(ParamUi("intervals", intervalsType, intervals(-60 to 0), builderMax = 8))

        onNodeWithContentDescription("Structure builder for intervals").performTouchInput {
            down(Offset(lineX(-30), rowY(0)))
            moveTo(Offset(lineX(-30) + 30.dp.toPx(), rowY(0)))
            moveTo(Offset(lineX(10), rowY(0))) // +40 units; no snap target near -20 or 40
            up()
        }
        waitForIdle()

        assertEquals(intervals(-20 to 40), b.value)
        assertEquals(1, b.commits)
    }

    @Test
    fun `one tap on the dashed row adds a touching interval and the long-press menu edits and deletes`() = runComposeUiTest {
        val b = built(ParamUi("intervals", intervalsType, intervals(0 to 10, 20 to 40), builderMax = 8))
        onNodeWithText("+ Add interval").assertDoesNotExist() // the dashed row is the one add affordance

        onNodeWithContentDescription("Structure builder for intervals").performTouchInput { click(Offset(width / 2f, rowY(2))) }
        waitForIdle()
        assertEquals(intervals(0 to 10, 20 to 40, 40 to 60), b.value, "the first tap adds; the new interval starts where the last one ends")
        assertEquals(1, b.commits)

        onNodeWithContentDescription("Structure builder for intervals").performTouchInput { longClick(Offset(lineX(5), rowY(0))) }
        waitForIdle()
        onNodeWithText("Edit end…").performClick()
        waitForIdle()
        onNodeWithContentDescription("intervals[0].end").assertExists()
        type("5", "0")
        assertEquals(intervals(0 to 50, 20 to 40, 40 to 60), b.value)

        onNodeWithContentDescription("Structure builder for intervals").performTouchInput { longClick(Offset(lineX(30), rowY(1))) }
        waitForIdle()
        onNodeWithText("Delete").performClick()
        waitForIdle()
        assertEquals(intervals(0 to 50, 40 to 60), b.value)

        onNodeWithContentDescription("Structure builder for intervals").performTouchInput { click(Offset(width / 2f, rowY(2))) }
        waitForIdle()
        assertEquals(intervals(0 to 50, 40 to 60, 60 to 80), b.value)
        assertEquals(4, b.commits)
    }

    @Test
    fun `a full-width interval's label sits centred inside the bar and a tap on it still opens the keypad`() = runComposeUiTest {
        val b = built(ParamUi("intervals", intervalsType, intervals(-100 to 100), builderMax = 8))

        // `[-100, 100]` has room on neither side of the bar, so it is centred on the line: its left half (`[-100, `)
        // edits the start, its right half the end.
        onNodeWithContentDescription("Structure builder for intervals").performTouchInput { click(Offset(lineX(0), rowY(0))) }
        waitForIdle()
        onNodeWithContentDescription("intervals[0].start").assertExists()
        type("1", "0")
        assertEquals(ProbeValue.IntervalsV(listOf(IntervalV(10, 100))), b.value)

        // `[10, 100]` now fits left of the start handle: the label and its tap target move there together (its end
        // number, `100]`, is the part nearest the handle).
        onNodeWithContentDescription("Structure builder for intervals").performTouchInput { click(Offset(lineX(10) - 10.dp.toPx() - 8.dp.toPx(), rowY(0))) }
        waitForIdle()
        onNodeWithContentDescription("intervals[0].end").assertExists()
    }

    @Test
    fun `a tap on an interval's label opens the keypad for that end and its x deletes it`() = runComposeUiTest {
        val b = built(ParamUi("intervals", intervalsType, intervals(-60 to -40, 0 to 10), builderMax = 8))

        // The label `[-60, -40]` sits just right of the end handle at -40: its first number edits the start.
        onNodeWithContentDescription("Structure builder for intervals").performTouchInput { click(Offset(lineX(-40) + 10.dp.toPx() + 6.dp.toPx(), rowY(0))) }
        waitForIdle()
        onNodeWithContentDescription("intervals[0].start").assertExists()
        type("5", "0")
        assertEquals(ProbeValue.IntervalsV(listOf(IntervalV(50, 50), IntervalV(0, 10))), b.value, "a start past the end pulls the end along")

        onNodeWithContentDescription("Delete interval 1").performClick()
        waitForIdle()
        assertEquals(ProbeValue.IntervalsV(listOf(IntervalV(50, 50))), b.value)
        assertEquals(2, b.commits)
    }

    @Test
    fun `an end handle takes a slightly diagonal first drag`() = runComposeUiTest {
        val b = built(ParamUi("intervals", intervalsType, intervals(0 to 20), builderMax = 8))

        onNodeWithContentDescription("Structure builder for intervals").performTouchInput {
            down(Offset(lineX(20), rowY(0)))
            moveTo(Offset(lineX(20) + 4.dp.toPx(), rowY(0) + 30.dp.toPx())) // vertical past the slop first
            moveTo(Offset(lineX(60), rowY(0) + 30.dp.toPx()))
            up()
        }
        waitForIdle()

        assertEquals(intervals(0 to 60), b.value)
        assertEquals(1, b.commits)
    }

    /** Audit of Epic 8: an axis label wider than the pane made `coerceIn` an empty range and threw while drawing. */
    @Test
    fun `an intervals editor narrower than its axis labels still draws`() = runComposeUiTest {
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(24.dp)) {
                    IntervalsEditor(
                        items = listOf(IntervalV(Int.MIN_VALUE, Int.MAX_VALUE), IntervalV(0, 0)),
                        lo = Int.MIN_VALUE,
                        hi = Int.MAX_VALUE,
                        minCount = 0,
                        maxCount = 4,
                        label = "intervals",
                        onChange = {},
                        onCommit = {},
                        readOnly = true,
                    )
                }
            }
        }
        waitForIdle()
        onNodeWithContentDescription("Structure builder for intervals").assertExists()
        onRoot().captureToImage() // forces a draw pass
    }

    @Test
    fun `a read-only intervals editor shows its state and offers no edits`() = runComposeUiTest {
        val b = built(ParamUi("intervals", intervalsType, intervals(0 to 1, 1 to 2), builderMax = 8), enabled = false)

        onNodeWithContentDescription("Structure builder for intervals")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 intervals: [0, 1], [1, 2]"))
            .performTouchInput { longClick(Offset(lineX(1), rowY(1))) }
        waitForIdle()

        onNodeWithText("+ Add interval").assertDoesNotExist()
        onNodeWithText("Delete").assertDoesNotExist()
        assertEquals(intervals(0 to 1, 1 to 2), b.value)
        assertEquals(0, b.commits)
    }

    @Test
    fun `string cells cycle by vertical drag, grow and shrink at the tail, and pick from the alphabet`() = runComposeUiTest {
        val b = built(ParamUi("s", ParamType.StrP("abcdefgh", minLength = 0, maxLength = 32), ProbeValue.StrV("ab"), builderMax = 3))
        onNodeWithText("This input is set with presets", substring = true).assertDoesNotExist()

        onNodeWithContentDescription("Structure builder for s").performTouchInput {
            val cx = 24.dp.toPx()
            val cy = 28.dp.toPx()
            down(Offset(cx, cy))
            moveTo(Offset(cx, cy - 25.dp.toPx()))
            moveTo(Offset(cx, cy - 40.dp.toPx()))
            moveTo(Offset(cx, cy - 54.dp.toPx())) // two 24 dp steps up: a -> c
            up()
        }
        waitForIdle()
        assertEquals(ProbeValue.StrV("cb"), b.value)
        assertEquals(1, b.commits)

        onNodeWithContentDescription("Add character").performClick()
        waitForIdle()
        assertEquals(ProbeValue.StrV("cbb"), b.value, "appends a copy of the last letter")
        onNodeWithContentDescription("Add character").assertIsNotEnabled() // builderMax = 3
        onNodeWithContentDescription("Remove last character").performClick()
        waitForIdle()
        assertEquals(ProbeValue.StrV("cb"), b.value)

        onNodeWithContentDescription("Structure builder for s").performTouchInput { click(Offset(72.dp.toPx(), 28.dp.toPx())) }
        waitForIdle()
        onNodeWithText("h").performClick()
        waitForIdle()
        assertEquals(ProbeValue.StrV("ch"), b.value)
        assertEquals(4, b.commits)
        onNodeWithContentDescription("Structure builder for s").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 characters: \"ch\""))
    }

    @Test
    fun `a read-only string shows its letters without tail chips`() = runComposeUiTest {
        built(ParamUi("s", ParamType.StrP("abcdefgh", 0, 32), ProbeValue.StrV("ad"), builderMax = 10), enabled = false)

        onNodeWithContentDescription("Structure builder for s").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 characters: \"ad\""))
        onNodeWithContentDescription("Add character").assertDoesNotExist()
        onNodeWithContentDescription("Remove last character").assertDoesNotExist()
    }
}
