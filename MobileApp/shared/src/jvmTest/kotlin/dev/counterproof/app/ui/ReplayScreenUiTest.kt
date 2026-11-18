package dev.counterproof.app.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchPanel
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.replay.ReplayPreviewData
import dev.counterproof.app.presentation.screens.replay.ReplayScreen
import dev.counterproof.app.presentation.screens.replay.ReplayUiEvent
import dev.counterproof.app.presentation.screens.replay.ReplayUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure Replay overload rendered headlessly from [ReplayPreviewData] (longest-run at the split, Slice on). */
@OptIn(ExperimentalTestApi::class)
class ReplayScreenUiTest {
    private fun ComposeUiTest.replay(state: ReplayUiState = ReplayPreviewData.state, windowClass: AppWindowClass = AppWindowClass.Expanded): MutableList<ReplayUiEvent> {
        val events = mutableListOf<ReplayUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                ReplayScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    @Test
    fun `the lanes and the timeline expose the playhead and the split`() = runComposeUiTest {
        replay()

        onNodeWithContentDescription("Execution lanes")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 lanes · step 4 of 8 · split at step 4 · Slice on"))
        onNodeWithContentDescription("Trace timeline")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Step 4 of 8"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(4f, 0f..8f)))
        onNodeWithText("Witness [0, 0] · minimal", substring = true).assertIsDisplayed()
        onNodeWithContentDescription("Suspect run = 1").assertIsDisplayed()
        onNodeWithContentDescription("Slice")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "on · 4 of 8 steps · 4 of 6 lines · inputs a.size, a[0], a[1]"))
    }

    @Test
    fun `transport, slice and jump controls dispatch their events`() = runComposeUiTest {
        val events = replay()

        onAllNodesWithContentDescription("Toggle Slice").onFirst().performClick()
        onNodeWithContentDescription("Jump to split").performClick()
        onNodeWithContentDescription("Play").performClick()
        onNodeWithContentDescription("Step forward").performClick()
        onNodeWithContentDescription("Step back").performClick()
        onNodeWithContentDescription("Playback speed 1x").performClick()

        assertEquals(
            listOf(
                ReplayUiEvent.ToggleSlice,
                ReplayUiEvent.JumpToSplit,
                ReplayUiEvent.TogglePlay,
                ReplayUiEvent.StepBy(1),
                ReplayUiEvent.StepBy(-1),
                ReplayUiEvent.CycleSpeed,
            ),
            events,
        )
    }

    @Test
    fun `the keyboard map scrubs, jumps to the split and toggles the slice`() = runComposeUiTest {
        val events = replay()
        waitForIdle()

        onRoot().performKeyInput {
            pressKey(Key.D)
            pressKey(Key.X)
            pressKey(Key.DirectionRight)
            pressKey(Key.MoveHome)
        }

        assertEquals(listOf(ReplayUiEvent.JumpToSplit, ReplayUiEvent.ToggleSlice, ReplayUiEvent.StepBy(1), ReplayUiEvent.Seek(0)), events)
    }

    @Test
    fun `the compact layout stacks the trace and the source`() = runComposeUiTest {
        replay(windowClass = AppWindowClass.Compact)

        onNodeWithContentDescription("Execution lanes").assertIsDisplayed()
        onNodeWithContentDescription("Trace timeline").assertIsDisplayed()
        onNodeWithContentDescription("Watch").assertExists()
    }

    @Test
    fun `while loading the screen says so`() = runComposeUiTest {
        replay(ReplayPreviewData.loading)

        onNodeWithText("Recording the witness…").assertIsDisplayed()
    }

    @Test
    fun `the bench trace panel shows the trace and opens the full replay`() = runComposeUiTest {
        val events = mutableListOf<BenchUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                BenchScreen(uiState = BenchPreviewData.split.copy(panel = BenchPanel.Trace), onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
            }
        }

        onNodeWithContentDescription("Execution lanes").assertIsDisplayed()
        onNodeWithContentDescription("Jump to split").performScrollTo().performClick()
        onNodeWithText("Open full replay").performScrollTo().performClick()

        assertTrue(BenchUiEvent.TraceJumpToSplit in events)
        assertTrue(BenchUiEvent.OpenReplay(AppWindowClass.Compact) in events)
    }
}
