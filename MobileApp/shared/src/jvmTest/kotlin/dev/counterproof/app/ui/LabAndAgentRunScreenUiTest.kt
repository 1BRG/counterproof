package dev.counterproof.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.components.agent.FoundryVariantTags
import dev.counterproof.app.presentation.components.agent.StrategyGraphNodes
import dev.counterproof.app.presentation.components.agent.StrategyGraphView
import dev.counterproof.app.presentation.components.agent.strategyGraphStateDescription
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.agentrun.AgentRunPreviewData
import dev.counterproof.app.presentation.screens.agentrun.AgentRunScreen
import dev.counterproof.app.presentation.screens.agentrun.AgentRunTags
import dev.counterproof.app.presentation.screens.agentrun.AgentRunUiEvent
import dev.counterproof.app.presentation.screens.agentrun.AgentRunUiState
import dev.counterproof.app.presentation.screens.lab.LabPreviewData
import dev.counterproof.app.presentation.screens.lab.LabScreen
import dev.counterproof.app.presentation.screens.lab.LabTags
import dev.counterproof.app.presentation.screens.lab.LabUiEvent
import dev.counterproof.app.presentation.screens.lab.LabUiState
import dev.counterproof.app.presentation.theme.BenchTokens
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure Lab and agent run overloads, and the live strategy graph's semantics and tiny-canvas safety. */
@OptIn(ExperimentalTestApi::class)
class LabAndAgentRunScreenUiTest {
    private fun ComposeUiTest.lab(state: LabUiState, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<LabUiEvent> {
        val events = mutableListOf<LabUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                LabScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun ComposeUiTest.agentRun(state: AgentRunUiState, windowClass: AppWindowClass): MutableList<AgentRunUiEvent> {
        val events = mutableListOf<AgentRunUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                AgentRunScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun state(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    // region Lab

    @Test
    fun `the Lab shows the provider, the bundled run and no desktop tools on Android`() = runComposeUiTest {
        lab(LabPreviewData.replayOnly)

        onNodeWithContentDescription("AI provider").assert(state("Replay only · no API key"))
        onNodeWithTag(LabTags.run(LabPreviewData.bundledRun.id)).performScrollTo().assertIsDisplayed()
            .assert(state("Bug Hunter · Bug Found · Verified"))
        onNodeWithText("No runs of your own yet", substring = true).performScrollTo().assertIsDisplayed()
        onNodeWithTag(LabTags.TOOL_TELEMETRY).performScrollTo().assertIsDisplayed()
        assertEquals(0, onAllNodesWithTag(LabTags.TOOL_IMPORT).fetchSemanticsNodes().size, "Import is desktop only")
        onNodeWithText("Replay only: Start replays", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the desktop Lab shows its provider, own runs and the import tool`() = runComposeUiTest {
        lab(LabPreviewData.desktopCloud, AppWindowClass.Expanded)

        onNodeWithContentDescription("AI provider").assert(state("Anthropic · claude-sonnet-5-5"))
        onNodeWithText("De-identified sources").assertIsDisplayed()
        onNodeWithTag(LabTags.run(LabPreviewData.myRun.id)).performScrollTo().assert(state("Bug Hunter · Out of steps · Not replayed"))
        onNodeWithTag(LabTags.TOOL_IMPORT).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the Lab raises start, open run, settings and case selection events`() = runComposeUiTest {
        val events = lab(LabPreviewData.replayOnly)

        onNodeWithTag(LabTags.START_ADVERSARY).performScrollTo().performClick()
        onNodeWithTag(LabTags.run(LabPreviewData.bundledRun.id)).performScrollTo().performClick()
        onNodeWithTag(LabTags.OPEN_SETTINGS).performScrollTo().performClick()
        onNodeWithTag(LabTags.FOUNDRY).performScrollTo().assert(hasText("Open Variant Generator")).performClick()
        onNodeWithTag(LabTags.CASE_SELECTOR).performScrollTo().performClick()
        onNodeWithTag(LabTags.case("coins-greedy")).performClick()

        assertEquals(
            listOf(
                LabUiEvent.StartAdversary("longest-run"),
                LabUiEvent.OpenRun(LabPreviewData.bundledRun.id),
                LabUiEvent.OpenSettings,
                LabUiEvent.OpenFoundry,
                LabUiEvent.CaseSelected("coins-greedy"),
            ),
            events,
        )
    }

    @Test
    fun `Start is disabled with no cases installed`() = runComposeUiTest {
        lab(LabPreviewData.replayOnly.copy(cases = emptyList(), selectedCaseId = null))
        onNodeWithTag(LabTags.START_ADVERSARY).performScrollTo().assertIsNotEnabled()
        onNodeWithText("No puzzles installed").assertIsDisplayed()
    }

    // endregion

    // region StrategyGraphView

    @Test
    fun `the strategy graph describes the active node and progress`() = runComposeUiTest {
        setContent {
            AppTheme(isDarkMode = true) {
                StrategyGraphView(
                    activeNode = StrategyGraphNodes.RUN_TOOLS,
                    visitedNodes = setOf(StrategyGraphNodes.ASK_MODEL, StrategyGraphNodes.RUN_TOOLS, StrategyGraphNodes.RETURN_RESULTS),
                    running = true,
                    reduceMotion = true,
                )
            }
        }
        onNodeWithContentDescription("Koog strategy graph").assertIsDisplayed().assert(state("Active: Run tools · 3 of 5 nodes visited"))

        assertEquals("Completed · Finish", strategyGraphStateDescription(StrategyGraphNodes.FINISH, emptySet(), running = false))
        assertEquals("Idle · 0 of 5 nodes visited", strategyGraphStateDescription(null, emptySet(), running = false))
        assertEquals("Stopped at Nudge · 2 of 5 nodes visited", strategyGraphStateDescription(StrategyGraphNodes.NUDGE, setOf(StrategyGraphNodes.ASK_MODEL), running = false))
    }

    @Test
    fun `the strategy graph draws safely on 0 x 0 and tiny canvases, pulsing or not`() = runComposeUiTest {
        setContent {
            AppTheme(isDarkMode = true) {
                Column(Modifier.background(BenchTokens.Surface)) {
                    StrategyGraphView(StrategyGraphNodes.ASK_MODEL, setOf(StrategyGraphNodes.ASK_MODEL), running = true, modifier = Modifier.size(0.dp))
                    StrategyGraphView(StrategyGraphNodes.RUN_TOOLS, emptySet(), running = true, modifier = Modifier.size(6.dp, 3.dp))
                    StrategyGraphView(StrategyGraphNodes.FINISH, StrategyGraphNodes.all.toSet(), running = false, modifier = Modifier.size(40.dp, 24.dp))
                    StrategyGraphView(null, emptySet(), running = false, modifier = Modifier.size(1.dp, 400.dp))
                }
            }
        }
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        assertEquals(4, onAllNodesWithContentDescription("Koog strategy graph").fetchSemanticsNodes().size)
    }

    // endregion

    // region AgentRunScreen

    @Test
    fun `the expanded agent run shows the graph, the reproduction badge and the transcript`() = runComposeUiTest {
        val events = agentRun(AgentRunPreviewData.verifiedReplay, AppWindowClass.Expanded)

        onNodeWithContentDescription("Reproduction summary").assert(state("12 of 12 tool results reproduced"))
        onNodeWithContentDescription("Koog strategy graph").assert(state("Completed · Finish"))
        onNodeWithContentDescription("Agent run status").assert(state("Replay · Bug Found"))
        onNodeWithContentDescription("Probes tried").assert(state("6 inputs · 3 found the bug"))
        onNodeWithContentDescription("Agent transcript").performScrollToNode(hasText("#12 submit_witness"))
        onNodeWithText("#12 submit_witness").assertIsDisplayed()
        assertEquals(0, onAllNodesWithTag(AgentRunTags.EXPORT).fetchSemanticsNodes().size, "Export is desktop only")
        assertEquals(0, onAllNodesWithTag(AgentRunTags.RUN_LIVE).fetchSemanticsNodes().size, "no provider, no live run")

        onNodeWithTag(AgentRunTags.REPLAY).performScrollTo().performClick()
        onNodeWithTag(AgentRunTags.OPEN_WITNESS).performScrollTo().performClick()
        assertEquals(listOf(AgentRunUiEvent.Replay, AgentRunUiEvent.OpenWitness), events)
    }

    @Test
    fun `the compact agent run stacks everything in one column`() = runComposeUiTest {
        agentRun(AgentRunPreviewData.verifiedReplay, AppWindowClass.Compact)

        onNodeWithContentDescription("Reproduction summary").performScrollTo().assert(state("12 of 12 tool results reproduced"))
        onNodeWithContentDescription("Koog strategy graph").performScrollTo().assertIsDisplayed()
        onNodeWithText("#7 run_probe").performScrollTo().assertIsDisplayed()
        assertTrue(onAllNodesWithContentDescription("Agent transcript").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `a desktop stored run offers Export, Run live and its witness`() = runComposeUiTest {
        val events = agentRun(AgentRunPreviewData.desktopStored, AppWindowClass.Medium)

        onNodeWithContentDescription("Reproduction summary").assert(state("Not replayed yet. Replay checks every tool result."))
        onNodeWithTag(AgentRunTags.EXPORT).performScrollTo().performClick()
        onNodeWithTag(AgentRunTags.RUN_LIVE).performScrollTo().performClick()
        assertEquals(listOf(AgentRunUiEvent.ExportRecording, AgentRunUiEvent.RunLive), events)
    }

    @Test
    fun `a running replay offers Stop and a missing run shows its error`() = runComposeUiTest {
        var current by mutableStateOf(AgentRunPreviewData.replaying)
        val events = mutableListOf<AgentRunUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                AgentRunScreen(uiState = current, onUiEvent = { events += it }, windowClass = AppWindowClass.Expanded)
            }
        }
        onNodeWithContentDescription("Koog strategy graph").assert(state("Active: Run tools · 3 of 5 nodes visited"))
        onNodeWithContentDescription("Reproduction summary").assert(state("7 of 7 tool results reproduced"))
        onNodeWithTag(AgentRunTags.STOP).performClick()
        assertEquals(listOf<AgentRunUiEvent>(AgentRunUiEvent.Stop), events)

        current = AgentRunUiState(loading = false, error = "Agent run missing was not found.")
        waitForIdle()
        onNodeWithContentDescription("Agent run error").assertIsDisplayed()
        onNodeWithText("Agent run missing was not found.").assertIsDisplayed()
        assertEquals(0, onAllNodesWithTag(AgentRunTags.REPLAY).fetchSemanticsNodes().size)
        assertTrue(onAllNodesWithContentDescription("Agent transcript").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a Foundry run shows its variants card with expandable sources`() = runComposeUiTest {
        agentRun(AgentRunPreviewData.foundryRun, AppWindowClass.Expanded)

        onNodeWithContentDescription("Agent run status").assert(state("Stored run · Variants"))
        onNodeWithTag(AgentRunTags.VARIANTS).performScrollTo().assert(state("3 variants"))
        onNodeWithContentDescription("Variant Sort + merge").performScrollTo().assert(state("Version 0 · source hidden"))
        assertTrue(onAllNodesWithText("sortedByStart(intervals)", substring = true).fetchSemanticsNodes().isEmpty())
        onNodeWithTag(FoundryVariantTags.toggle(0)).performScrollTo().performClick()
        onNodeWithContentDescription("Variant Sort + merge").assert(state("Version 0 · source shown"))
        onNodeWithText("val sorted = sortedByStart(intervals)", substring = true).performScrollTo().assertIsDisplayed()
        onNodeWithTag(FoundryVariantTags.toggle(0)).performClick()
        onNodeWithContentDescription("Variant Sort + merge").assert(state("Version 0 · source hidden"))
    }

    @Test
    fun `runs of other agents show no Foundry variants card`() = runComposeUiTest {
        agentRun(AgentRunPreviewData.verifiedReplay, AppWindowClass.Compact)
        assertEquals(0, onAllNodesWithTag(AgentRunTags.VARIANTS).fetchSemanticsNodes().size)
    }

    // endregion
}
