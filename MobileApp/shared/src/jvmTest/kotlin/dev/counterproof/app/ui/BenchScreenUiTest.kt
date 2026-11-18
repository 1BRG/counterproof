package dev.counterproof.app.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.components.common.BenchKeyAction
import dev.counterproof.app.presentation.components.common.BenchKeyMap
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchPanel
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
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
}
