package dev.counterproof.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.agentrun.AgentRunPreviewData
import dev.counterproof.app.presentation.screens.agentrun.AgentRunScreen
import dev.counterproof.app.presentation.screens.agentrun.AgentRunTags
import dev.counterproof.app.presentation.screens.agentrun.AgentRunUiEvent
import dev.counterproof.app.presentation.screens.agentrun.AgentRunUiState
import dev.counterproof.app.presentation.screens.debrief.DebriefPreviewData
import dev.counterproof.app.presentation.screens.debrief.DebriefScreen
import dev.counterproof.app.presentation.screens.debrief.DebriefUiEvent
import dev.counterproof.app.presentation.screens.debrief.DebriefUiState
import dev.counterproof.app.presentation.screens.replay.ReplayPreviewData
import dev.counterproof.app.presentation.screens.replay.ReplayScreen
import dev.counterproof.app.presentation.screens.replay.ReplayTags
import dev.counterproof.app.presentation.screens.replay.ReplayUiEvent
import dev.counterproof.app.presentation.screens.replay.ReplayUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Detective's report card with its evidence links, and the Ask Detective buttons on Replay and the Debrief. */
@OptIn(ExperimentalTestApi::class)
class DetectiveScreenUiTest {
    private fun ComposeUiTest.agentRun(state: AgentRunUiState, windowClass: AppWindowClass): MutableList<AgentRunUiEvent> {
        val events = mutableListOf<AgentRunUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                AgentRunScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun ComposeUiTest.replay(state: ReplayUiState, showAskDetective: Boolean = true): MutableList<ReplayUiEvent> {
        val events = mutableListOf<ReplayUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                ReplayScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Expanded, showAskDetective = showAskDetective)
            }
        }
        return events
    }

    private fun ComposeUiTest.debrief(state: DebriefUiState): MutableList<DebriefUiEvent> {
        val events = mutableListOf<DebriefUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                DebriefScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
            }
        }
        return events
    }

    @Test
    fun `the compact report card shows the root cause, summary and fix, and evidence rows open their steps`() = runComposeUiTest {
        val report = AgentRunPreviewData.report
        val events = agentRun(AgentRunPreviewData.detectiveReport, AppWindowClass.Compact)

        onNodeWithContentDescription("AI explanation").performScrollTo().assertIsDisplayed()
        onNodeWithText("Root cause · line 5").performScrollTo().assertIsDisplayed()
        onNodeWithText(report.summary).performScrollTo().assertIsDisplayed()
        onNodeWithText(report.suggestedFix).performScrollTo().assertIsDisplayed()

        onNodeWithContentDescription("Evidence step 4").performScrollTo().performClick()
        onNodeWithTag(AgentRunTags.evidence(3)).performScrollTo().performClick()
        assertEquals(listOf<AgentRunUiEvent>(AgentRunUiEvent.OpenEvidence(4), AgentRunUiEvent.OpenEvidence(3)), events)
    }

    @Test
    fun `the expanded layout shows the report beside the transcript, and no card without a report`() = runComposeUiTest {
        var state by mutableStateOf(AgentRunPreviewData.detectiveReport)
        val events = mutableListOf<AgentRunUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                AgentRunScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Expanded)
            }
        }
        onNodeWithText("Step 3 · line 4").performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Evidence step 3").performClick()
        assertEquals(listOf<AgentRunUiEvent>(AgentRunUiEvent.OpenEvidence(3)), events)

        state = AgentRunPreviewData.verifiedReplay
        waitForIdle()
        onNodeWithContentDescription("AI explanation").assertDoesNotExist()
    }

    @Test
    fun `replay offers Ask Detective once its case and witness are loaded`() = runComposeUiTest {
        val events = replay(ReplayPreviewData.state.copy(witnessId = "s1#w2"))
        onNodeWithTag(ReplayTags.ASK_DETECTIVE).assertIsDisplayed()
        onNodeWithText("Ask Explainer AI").performClick()
        assertEquals(listOf<ReplayUiEvent>(ReplayUiEvent.AskDetective), events)
    }

    @Test
    fun `replay hides Ask Detective without a witness`() = runComposeUiTest {
        replay(ReplayPreviewData.state.copy(witnessId = null))
        onNodeWithTag(ReplayTags.ASK_DETECTIVE).assertDoesNotExist()
    }

    @Test
    fun `replay without a host for the Detective shows no button`() = runComposeUiTest {
        replay(ReplayPreviewData.state.copy(witnessId = "s1#w2"), showAskDetective = false)
        onNodeWithTag(ReplayTags.ASK_DETECTIVE).assertDoesNotExist()
    }

    @Test
    fun `the debrief asks the Detective about its witness, and needs one`() = runComposeUiTest {
        val events = debrief(DebriefPreviewData.concluded)
        onNodeWithText("Explain with AI").performScrollTo().assertIsEnabled().performClick()
        assertEquals(listOf<DebriefUiEvent>(DebriefUiEvent.AskDetective), events)
        assertTrue(DebriefPreviewData.concluded.canAskDetective)
    }

    @Test
    fun `the debrief disables Ask Detective without a witness`() = runComposeUiTest {
        val events = debrief(DebriefPreviewData.concluded.copy(witnessId = null))
        // Results show only the actions a session earned: no counterexample, no Explain with AI.
        onNodeWithText("Explain with AI").assertDoesNotExist()
        assertTrue(events.isEmpty())
    }
}
