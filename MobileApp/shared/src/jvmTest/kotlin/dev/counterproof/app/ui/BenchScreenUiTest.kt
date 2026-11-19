package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.presentation.components.bench.RunBar
import dev.counterproof.app.presentation.components.bench.SourcePane
import dev.counterproof.app.presentation.components.common.BenchKeyAction
import dev.counterproof.app.presentation.components.common.BenchKeyMap
import dev.counterproof.app.presentation.components.common.VisibleSource
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchBusy
import dev.counterproof.app.presentation.screens.bench.BenchPanel
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.LaneUi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pure Bench overload rendered headlessly from [BenchPreviewData]: no Koin, no ViewModel, no device. */
@OptIn(ExperimentalTestApi::class)
class BenchScreenUiTest {
    private fun androidx.compose.ui.test.ComposeUiTest.bench(state: BenchUiState, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<BenchUiEvent> {
        val events = mutableListOf<BenchUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                BenchScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    @Test
    fun `the split fixture shows the minimal witness grade, verdict and a full gauge`() = runComposeUiTest {
        bench(BenchPreviewData.split)

        onNodeWithText("Longest increasing run").assertIsDisplayed()
        onNodeWithContentDescription("Probe 4 · Minimal Witness").assertIsDisplayed()
        onNodeWithContentDescription("Minimal Witness", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("Minimal witness stored · 2 to 2 elements", substring = true).assertIsDisplayed()
        onNodeWithText("Minimal witness: [0, 0]", substring = true).assertIsDisplayed()
        onNode(hasContentDescription("Proximity gauge"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Split · lanes part ways"))
        onNodeWithContentDescription("Structure builder for a").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 elements: [0, 0]"),
        )
    }

    @Test
    fun `run, history and panel controls emit their events`() = runComposeUiTest {
        val events = bench(BenchPreviewData.split)

        onNodeWithText("Run").performClick()
        onNodeWithContentDescription("Probe 2 · Advance").performClick()
        onNodeWithText("Source").performClick()

        assertEquals(
            listOf(BenchUiEvent.RunPressed, BenchUiEvent.HistorySelected(2), BenchUiEvent.PanelSelected(BenchPanel.Source)),
            events,
        )
    }

    @Test
    fun `seal waits for capsules and nothing runs while reducing`() = runComposeUiTest {
        bench(BenchPreviewData.reduction)

        onNodeWithText("Seal").assertIsNotEnabled()
        onNodeWithText("Running…", substring = true).assertDoesNotExist()
        onNodeWithText("Run").assertIsNotEnabled()
        onNodeWithContentDescription("Reduction theatre")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "drop-chunks · 9 to 4 elements"))
    }

    @Test
    fun `the space key runs the probe`() = runComposeUiTest {
        val events = bench(BenchPreviewData.gauge)
        waitForIdle()

        onRoot().performKeyInput { pressKey(Key.Spacebar) }

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.RunPressed), events)
    }

    @Test
    fun `the expanded layout has lanes, probe and inspector panes`() = runComposeUiTest {
        val events = bench(BenchPreviewData.split, AppWindowClass.Expanded)

        onAllNodesWithText("Suspect").onFirst().assertIsDisplayed()
        onNodeWithText("Debrief").assertIsDisplayed()
        onNodeWithText("Capsule").assertIsDisplayed()
        onNodeWithContentDescription("Proximity gauge").assertIsDisplayed()
        onNodeWithText("Debrief").performClick()

        assertTrue(events.any { it is BenchUiEvent.InspectorSelected })
    }

    @Test
    fun `with no case open the bench says so`() = runComposeUiTest {
        bench(BenchPreviewData.empty)

        onNodeWithText("No case open").assertIsDisplayed()
    }

    @Test
    fun `the keyboard map follows the blueprint`() {
        assertEquals(BenchKeyAction.Run, BenchKeyMap.actionFor(Key.Spacebar, ctrl = false, shift = false))
        assertEquals(BenchKeyAction.Reduce, BenchKeyMap.actionFor(Key.R, ctrl = false, shift = false))
        assertEquals(BenchKeyAction.Undo, BenchKeyMap.actionFor(Key.Z, ctrl = true, shift = false))
        assertEquals(BenchKeyAction.Redo, BenchKeyMap.actionFor(Key.Z, ctrl = true, shift = true))
        assertEquals(BenchKeyAction.ToggleLane(2), BenchKeyMap.actionFor(Key.Three, ctrl = false, shift = false))
        assertEquals(BenchKeyAction.Step(-10), BenchKeyMap.actionFor(Key.DirectionLeft, ctrl = false, shift = true))
        assertNull(BenchKeyMap.actionFor(Key.Q, ctrl = false, shift = false))
    }

    @Test
    fun `on a narrow phone every run bar label stays on one line and Run keeps its width`() = runComposeUiTest {
        var runs = 0
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(280.dp)) {
                    RunBar(
                        busy = BenchBusy.Idle,
                        canRun = true,
                        canReduce = true,
                        canUndo = true,
                        canRedo = true,
                        onRun = { runs++ },
                        onReduce = {},
                        onSeal = {},
                        onUndo = {},
                        onRedo = {},
                    )
                }
            }
        }

        for (label in listOf("Undo", "Redo", "Reduce", "Seal", "Run")) {
            val box = onNodeWithText(label, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue(box.width > box.height, "$label is laid out on one line (${box.width} x ${box.height})")
            assertTrue(box.height < 24.dp, "$label is a single line high (${box.height})")
        }
        val run = onNodeWithText("Run").assertIsDisplayed().assertHasClickAction()
        assertTrue(run.getUnclippedBoundsInRoot().width >= 72.dp, "Run is never squeezed")
        run.performClick()
        assertEquals(1, runs)
    }

    private fun sourceLane(lines: List<String>) = LaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = lines)

    @Test
    fun `the source pane never shows a target directive and numbers its lines without gaps`() = runComposeUiTest {
        // lane_0.kite of longest-run, as authored: the directive is line 5, the `if` it guards line 6.
        val raw = """
            fun solve(a: IntArray): Int {
                var best = 1
                var run = 1
                for (i in 1 until a.size) {
                    //@target a[i] == a[i - 1]
                    if (a[i] >= a[i - 1]) {
                        run++
                    } else {
                        run = 1
                    }
                    best = maxOf(best, run)
                }
                return best
            }
        """.trimIndent()
        val visible = VisibleSource.of(raw)
        val gate = visible.displayLine(5) // the engine's gate line is the directive's own line
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(360.dp).height(600.dp)) {
                    SourcePane(sourceLane(visible.lines), highlightLine = gate, sliceLines = visible.remapLines(setOf(2, 6)))
                }
            }
        }

        onAllNodesWithText("@target", substring = true, useUnmergedTree = true).assertCountEquals(0)
        for (n in 1..13) onNodeWithText("$n", useUnmergedTree = true).assertExists("gutter number $n")
        onAllNodesWithText("14", useUnmergedTree = true).assertCountEquals(0)
        assertEquals(5, gate)
        // Row 5 is the guarded `if`; the pane reports it as the highlighted line.
        val ifRow = onNodeWithText("if (a[i] >= a[i - 1]) {", substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val five = onNodeWithText("5", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(five.top < ifRow.bottom && ifRow.top < five.bottom, "gutter 5 sits on the `if` row")
        onNodeWithContentDescription("Suspect source")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "line 5 · Slice 2 lines"))
    }

    @Test
    fun `long source lines scroll sideways while the line numbers stay put`() = runComposeUiTest {
        val long = "    val longName = alpha + beta + gamma + delta + epsilon + zeta + eta + theta"
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(240.dp).height(200.dp)) {
                    SourcePane(sourceLane(listOf("fun solve(): Int {", long, "    return longName", "}")), highlightLine = null)
                }
            }
        }
        val code = onNodeWithText("val longName", substring = true, useUnmergedTree = true)
        val before = code.getUnclippedBoundsInRoot()
        val numberBefore = onNodeWithText("2", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(before.height < 24.dp, "the long line is not wrapped (${before.height})")
        assertTrue(before.right > 240.dp, "the long line runs past the pane")

        code.performTouchInput { swipeLeft() }
        waitForIdle()

        val after = code.getUnclippedBoundsInRoot()
        assertTrue(after.left < before.left, "the code scrolled left")
        assertEquals(numberBefore.left, onNodeWithText("2", useUnmergedTree = true).getUnclippedBoundsInRoot().left, "the gutter stays put")
        // Every row shares the scroll, so the other rows moved by the same amount.
        val other = onNodeWithText("return longName", substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(after.left, other.left)
    }

    @Test
    fun `an identifier is inspected by a tap, never by a scroll or a passing mouse`() = runComposeUiTest {
        val target = "    var best = 1"
        val lines = listOf("fun solve(): Int {", target) + List(40) { "    x += 1" } + listOf("    return best", "}")
        val inspected = mutableListOf<String?>()
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(320.dp).height(200.dp)) {
                    SourcePane(sourceLane(lines), highlightLine = null, onHoverVar = { inspected += it })
                }
            }
        }
        val row = onNodeWithText(target, useUnmergedTree = true)
        val rowBox = row.getUnclippedBoundsInRoot()
        val source = onNodeWithContentDescription("Suspect source")
        val sourceBox = source.getUnclippedBoundsInRoot()
        // `target` is the longest line, so the row's text is as wide as it (plus the 8 dp end margin).
        val charW = (rowBox.width - 8.dp) / target.length
        val bestX = charW * 10f // inside "best" (characters 8 to 11)

        // A finger that lands on `best` and scrolls the list inspects nothing.
        source.performTouchInput {
            val x = (rowBox.left - sourceBox.left + bestX).toPx()
            val y = (rowBox.top - sourceBox.top + rowBox.height / 2).toPx()
            swipe(Offset(x, y), Offset(x, y - 120.dp.toPx()), durationMillis = 300)
        }
        waitForIdle()
        assertEquals(emptyList(), inspected, "a scroll is not a tap")
    }

    @Test
    fun `a click inspects an identifier and a passing mouse does not`() = runComposeUiTest {
        val target = "    var best = 1"
        val inspected = mutableListOf<String?>()
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(320.dp).height(200.dp)) {
                    SourcePane(sourceLane(listOf("fun solve(): Int {", target, "    return best", "}")), highlightLine = null, onHoverVar = { inspected += it })
                }
            }
        }
        val row = onNodeWithText(target, useUnmergedTree = true)
        val charW = (row.getUnclippedBoundsInRoot().width - 8.dp) / target.length

        row.performMouseInput {
            moveTo(Offset(charW.toPx() * 5f, height / 2f))
            moveTo(Offset(charW.toPx() * 10f, height / 2f))
            moveTo(Offset(charW.toPx() * 14f, height / 2f))
        }
        waitForIdle()
        assertEquals(emptyList(), inspected, "hovering is not a click")

        row.performTouchInput { click(Offset(charW.toPx() * 10f, height / 2f)) }
        waitForIdle()
        assertEquals(listOf<String?>("best"), inspected)
    }
}
