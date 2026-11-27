package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.counterproof.app.presentation.components.replay.HoverUi
import dev.counterproof.app.presentation.components.replay.HoverValueUi
import dev.counterproof.app.presentation.components.replay.StepList
import dev.counterproof.app.presentation.components.replay.TraceAction
import dev.counterproof.app.presentation.components.replay.WatchPane
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchPanel
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.replay.ReplayPreviewData
import dev.counterproof.app.presentation.screens.replay.ReplayScreen
import dev.counterproof.app.presentation.screens.replay.ReplayUiEvent
import dev.counterproof.app.presentation.screens.replay.ReplayUiState
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure Replay overload rendered headlessly from [ReplayPreviewData] (longest-run at the split, Slice on). */
@OptIn(ExperimentalTestApi::class)
class ReplayScreenUiTest {
    private fun ComposeUiTest.replay(state: ReplayUiState = ReplayPreviewData.state, windowClass: AppWindowClass = AppWindowClass.Expanded): MutableList<ReplayUiEvent> {
        val events = mutableListOf<ReplayUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                ReplayScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    @Test
    fun `the lanes and the timeline expose the playhead and the split`() = runComposeUiTest {
        replay()

        onNodeWithContentDescription("Execution trace")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 runs · step 4 of 8 · mismatch at step 4 · Root Cause on"))
        onNodeWithContentDescription("Trace timeline")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Step 4 of 8"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(4f, 0f..8f)))
        onNodeWithText("Counterexample [0, 0] · minimal", substring = true).assertIsDisplayed()
        onNodeWithContentDescription("Buggy Code run = 1").assertIsDisplayed()
        onNodeWithContentDescription("Root Cause")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "on · 4 of 8 steps · 4 of 6 lines · inputs a.size, a[0], a[1]"))
    }

    @Test
    fun `transport, slice and jump controls dispatch their events`() = runComposeUiTest {
        val events = replay()

        onAllNodesWithContentDescription("Toggle Root Cause").onFirst().performClick()
        onNodeWithContentDescription("Jump to mismatch").performClick()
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

        onNodeWithContentDescription("Execution trace").assertIsDisplayed()
        onNodeWithContentDescription("Trace timeline").assertIsDisplayed()
        onNodeWithContentDescription("Variables").assertExists()
    }

    @Test
    fun `while loading the screen says so`() = runComposeUiTest {
        replay(ReplayPreviewData.loading)

        onNodeWithText("Recording the counterexample…").assertIsDisplayed()
    }

    @Test
    fun `the bench trace panel shows the trace and opens the full replay`() = runComposeUiTest {
        val events = mutableListOf<BenchUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                BenchScreen(uiState = BenchPreviewData.split.copy(panel = BenchPanel.Trace), onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
            }
        }

        onNodeWithContentDescription("Execution trace").assertIsDisplayed()
        onNodeWithContentDescription("Jump to mismatch").performScrollTo().performClick()
        onNodeWithText("Open full trace").performScrollTo().performClick()

        assertTrue(BenchUiEvent.TraceJumpToSplit in events)
        assertTrue(BenchUiEvent.OpenReplay(AppWindowClass.Compact) in events)
    }

    @Test
    fun `tapping a watch local inspects it and the inspect bar never changes height`() = runComposeUiTest {
        val actions = mutableListOf<TraceAction>()
        var hover by mutableStateOf<HoverUi?>(null)
        setContent {
            CounterproofPreviewTheme {
                WatchPane(ReplayPreviewData.trace.watch, hover, fork = null, forkError = null, onAction = { actions += it })
            }
        }
        val barBefore = onNodeWithContentDescription("Hover inspect").getUnclippedBoundsInRoot()
        val rowBefore = onNodeWithContentDescription("Buggy Code run = 1").getUnclippedBoundsInRoot()

        onNodeWithContentDescription("Buggy Code run = 1").performTouchInput { click(Offset(width * 0.4f, height / 2f)) }
        waitForIdle()
        assertEquals(listOf<TraceAction>(TraceAction.HoverVar("run")), actions)

        hover = HoverUi("run", listOf(HoverValueUi(0, "Suspect", "1"), HoverValueUi(1, "Reference", null, sealed = true)), StepList(longArrayOf(2, 6)))
        waitForIdle()
        val barAfter = onNodeWithContentDescription("Hover inspect").getUnclippedBoundsInRoot()
        assertEquals(barBefore.height, barAfter.height, "showing a value keeps the bar's height")
        assertEquals(rowBefore.top, onNodeWithContentDescription("Buggy Code run = 1").getUnclippedBoundsInRoot().top, "nothing below moves")

        // Tapping the inspected local again, or the bar, clears it.
        onNodeWithContentDescription("Buggy Code run = 1").performTouchInput { click(Offset(width * 0.4f, height / 2f)) }
        onNodeWithContentDescription("Hover inspect").performClick()
        waitForIdle()
        assertEquals(listOf<TraceAction>(TraceAction.HoverVar("run"), TraceAction.HoverVar(null), TraceAction.HoverVar(null)), actions)
    }

    @Test
    fun `scrolling the watch over a local or moving a mouse across it inspects nothing`() = runComposeUiTest {
        val actions = mutableListOf<TraceAction>()
        setContent {
            CounterproofPreviewTheme {
                Column(Modifier.height(140.dp).verticalScroll(rememberScrollState())) {
                    WatchPane(ReplayPreviewData.trace.watch, hover = null, fork = null, forkError = null, onAction = { actions += it })
                }
            }
        }
        val row = onNodeWithContentDescription("Buggy Code best = 1")
        row.performTouchInput { swipe(Offset(width * 0.4f, height / 2f), Offset(width * 0.4f, height / 2f - 100f), durationMillis = 300) }
        waitForIdle()
        onNodeWithContentDescription("Buggy Code a = [0, 0]").performMouseInput {
            moveTo(Offset(width * 0.2f, height / 2f))
            moveTo(Offset(width * 0.5f, height / 2f))
            moveTo(Offset(width * 0.5f, height * 3f))
        }
        waitForIdle()

        assertEquals(emptyList(), actions)
    }

    @Test
    fun `the replay screen sends a watch tap as a hover event`() = runComposeUiTest {
        val events = replay()

        onNodeWithContentDescription("Buggy Code best = 1").performTouchInput { click(Offset(width * 0.4f, height / 2f)) }
        waitForIdle()

        assertEquals(listOf<ReplayUiEvent>(ReplayUiEvent.HoverVar("best")), events)
    }
}
