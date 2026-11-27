package dev.counterproof.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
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
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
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
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The pure Lab and agent run overloads, and the live strategy graph's semantics and tiny-canvas safety. */
@OptIn(ExperimentalTestApi::class)
class LabAndAgentRunScreenUiTest {
    private fun ComposeUiTest.lab(state: LabUiState, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<LabUiEvent> {
        val events = mutableListOf<LabUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                LabScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun ComposeUiTest.agentRun(state: AgentRunUiState, windowClass: AppWindowClass): MutableList<AgentRunUiEvent> {
        val events = mutableListOf<AgentRunUiEvent>()
        setContent {
            CounterproofPreviewTheme {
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

        onNodeWithContentDescription("AI provider").assert(state("Offline Replay Only"))
        onNodeWithTag(LabTags.run(LabPreviewData.bundledRun.id)).performScrollTo().assertIsDisplayed()
            .assert(state("Bug Hunter AI · Bug Found · Verified"))
        onNodeWithText("No runs of your own yet", substring = true).performScrollTo().assertIsDisplayed()
        onNodeWithTag(LabTags.TOOL_TELEMETRY).performScrollTo().assertIsDisplayed()
        assertEquals(0, onAllNodesWithTag(LabTags.TOOL_IMPORT).fetchSemanticsNodes().size, "Import is desktop only")
        onNodeWithText("Replay only: Start replays", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the desktop Lab shows its provider, own runs and the import tool`() = runComposeUiTest {
        lab(LabPreviewData.desktopCloud, AppWindowClass.Expanded)

        onNodeWithContentDescription("AI provider").assert(state("Anthropic · claude-sonnet-5-5"))
        onNodeWithText("Code redacted").assertIsDisplayed()
        onNodeWithTag(LabTags.run(LabPreviewData.myRun.id)).performScrollTo().assert(state("Bug Hunter AI · Budget spent · Not replayed"))
        onNodeWithTag(LabTags.TOOL_IMPORT).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the Lab raises start, open run, settings and case selection events`() = runComposeUiTest {
        val events = lab(LabPreviewData.replayOnly)

        onNodeWithTag(LabTags.START_ADVERSARY).performScrollTo().performClick()
        onNodeWithTag(LabTags.run(LabPreviewData.bundledRun.id)).performScrollTo().performClick()
        onNodeWithTag(LabTags.OPEN_SETTINGS).performScrollTo().performClick()
        onNodeWithTag(LabTags.FOUNDRY).performScrollTo().assert(hasText("Open Puzzle Creator")).performClick()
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

    @Test
    fun `the AI Lab shows a Code redacted pill and no Settings button`() = runComposeUiTest {
        val events = lab(LabPreviewData.desktopCloud, AppWindowClass.Expanded)

        onNodeWithText("AI Lab").assertIsDisplayed()
        onNodeWithText("Code redacted").assertIsDisplayed()
        onNodeWithText("Bug Hunter AI").assertIsDisplayed()
        onNodeWithText("Puzzle Creator").assertIsDisplayed()
        onNodeWithTag(LabTags.START_ADVERSARY).assert(hasText("Start Bug Hunter"))
        // Settings lives in the rail and the phone gear: no duplicate inside AI Lab, and a configured pill is not a link.
        assertEquals(0, onAllNodesWithTag(LabTags.TOOL_SETTINGS).fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithTag(LabTags.OPEN_SETTINGS).fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText("Settings").fetchSemanticsNodes().size)
        onNodeWithTag(LabTags.TOOL_TELEMETRY).performScrollTo().assert(hasText("Diagnostics & Telemetry")).performClick()
        assertEquals(listOf<LabUiEvent>(LabUiEvent.OpenTelemetry), events)
    }

    /** A 1024 dp desktop window less a 240 dp rail leaves ~784 dp: the header pills stay whole and on screen. */
    @Test
    fun `the provider and Code redacted pills never clip on a narrow desktop window`() = runComposeUiTest {
        val width = 784.dp
        val longModel = LabPreviewData.desktopCloud.let { it.copy(provider = it.provider.copy(modelLabel = "claude-sonnet-5-5-20261101-extended-thinking-preview")) }
        setContent {
            CounterproofPreviewTheme {
                Box(Modifier.width(width)) {
                    LabScreen(uiState = longModel, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
                }
            }
        }
        for (node in listOf(onNodeWithText("Code redacted"), onNodeWithText("AI Lab"))) {
            node.assertIsDisplayed()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.right <= with(density) { width.toPx() } + 0.5f, "$bounds overflows $width")
            val layout = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            val text = layout.single()
            // Whole: not ellipsized and laid out at its full intrinsic width (didOverflowWidth trips on sub-pixel letter spacing).
            assertFalse(text.isLineEllipsized(0), "${text.layoutInput.text} is ellipsized")
            assertTrue(text.size.width + 1 >= text.multiParagraph.maxIntrinsicWidth, "${text.layoutInput.text} is squeezed: ${text.size} in $bounds")
        }
        onNodeWithContentDescription("AI provider").assertIsDisplayed()
    }

    @Test
    fun `an unconfigured provider pill opens Settings and shows no redaction pill`() = runComposeUiTest {
        val events = lab(LabPreviewData.replayOnly, AppWindowClass.Expanded)

        assertEquals(0, onAllNodesWithText("Code redacted").fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText("Settings").fetchSemanticsNodes().size)
        onNodeWithTag(LabTags.OPEN_SETTINGS).assert(hasContentDescription("AI provider")).performClick()
        assertEquals(listOf<LabUiEvent>(LabUiEvent.OpenSettings), events)
    }

    // endregion

    // region StrategyGraphView

    @Test
    fun `the strategy graph describes the active node and progress`() = runComposeUiTest {
        setContent {
            CounterproofPreviewTheme {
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
            CounterproofPreviewTheme {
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
        onNodeWithContentDescription("Inputs tried").assert(state("6 inputs · 3 found the bug"))
        onNodeWithContentDescription("Agent transcript").performScrollToNode(hasContentDescription("Tool call 12"))
        onNodeWithContentDescription("Tool call 12").assertIsDisplayed().assert(state("Submitted Counterexample · [0, 0]"))
        assertEquals(0, onAllNodesWithTag(AgentRunTags.EXPORT).fetchSemanticsNodes().size, "Export is desktop only")
        assertEquals(0, onAllNodesWithTag(AgentRunTags.RUN_LIVE).fetchSemanticsNodes().size, "no provider, no live run")

        onNodeWithTag(AgentRunTags.REPLAY).performScrollTo().performClick()
        // The single warm-white action lives in the header.
        onNodeWithTag(AgentRunTags.OPEN_WITNESS).assert(hasText("Open Counterexample")).performClick()
        assertEquals(listOf(AgentRunUiEvent.Replay, AgentRunUiEvent.OpenWitness), events)
    }

    @Test
    fun `the compact agent run stacks everything in one column`() = runComposeUiTest {
        agentRun(AgentRunPreviewData.verifiedReplay, AppWindowClass.Compact)

        onNodeWithContentDescription("Reproduction summary").performScrollTo().assert(state("12 of 12 tool results reproduced"))
        onNodeWithContentDescription("Koog strategy graph").performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Tool call 7").performScrollTo().assertIsDisplayed().assert(state("Ran Input · [4, 4, 4, 1]"))
        assertTrue(onAllNodesWithContentDescription("Agent transcript").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `a desktop stored run offers Export, Run live and its witness`() = runComposeUiTest {
        val events = agentRun(AgentRunPreviewData.desktopStored, AppWindowClass.Medium)

        onNodeWithContentDescription("Reproduction summary").assert(state("Not replayed yet. Replay checks every tool result."))
        onNodeWithTag(AgentRunTags.EXPORT).assert(hasText("Export JSON")).performClick()
        onNodeWithTag(AgentRunTags.RUN_LIVE).performScrollTo().performClick()
        assertEquals(listOf(AgentRunUiEvent.ExportRecording, AgentRunUiEvent.RunLive), events)
    }

    @Test
    fun `a running replay offers Stop and a missing run shows its error`() = runComposeUiTest {
        var current by mutableStateOf(AgentRunPreviewData.replaying)
        val events = mutableListOf<AgentRunUiEvent>()
        setContent {
            CounterproofPreviewTheme {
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

        onNodeWithContentDescription("Agent run status").assert(state("Saved run · Generated"))
        onNodeWithTag(AgentRunTags.VARIANTS).performScrollTo().assert(state("Puzzle Creator options · 3"))
        onNodeWithContentDescription("Generated option Sort + merge").performScrollTo().assert(state("Option A · code hidden"))
        assertTrue(onAllNodesWithText("sortedByStart(intervals)", substring = true).fetchSemanticsNodes().isEmpty())
        onNodeWithTag(FoundryVariantTags.toggle(0)).performScrollTo().performClick()
        onNodeWithContentDescription("Generated option Sort + merge").assert(state("Option A · code shown"))
        onNodeWithText("val sorted = sortedByStart(intervals)", substring = true).performScrollTo().assertIsDisplayed()
        onNodeWithTag(FoundryVariantTags.toggle(0)).performClick()
        onNodeWithContentDescription("Generated option Sort + merge").assert(state("Option A · code hidden"))
    }

    @Test
    fun `the transcript reads as formatted cards with an opt-in Raw disclosure`() = runComposeUiTest {
        agentRun(AgentRunPreviewData.verifiedReplay, AppWindowClass.Compact)

        // Tool names and JSON never show by default.
        for (raw in listOf("run_probe", "submit_witness", "apply_brush", "{\"probe\"")) {
            assertEquals(0, onAllNodesWithText(raw, substring = true).fetchSemanticsNodes().size, raw)
        }
        onNodeWithText("Applied Preset").performScrollTo().assertIsDisplayed()
        onNodeWithText("Plateaus · n = 4").assertIsDisplayed()
        onNodeWithText("Buggy: 3 · Mismatch").performScrollTo().assertIsDisplayed()
        onNodeWithText("Model · Turn 1").performScrollTo().assertIsDisplayed()

        onNodeWithTag(AgentRunTags.raw(6)).performScrollTo().assert(hasText("Raw ▾")).performClick()
        onNodeWithContentDescription("Raw tool call 6").performScrollTo().assertIsDisplayed()
        onNodeWithText("apply_brush", substring = true).assertIsDisplayed()
        onNodeWithTag(AgentRunTags.raw(6)).assert(hasText("Raw ▴")).performClick()
        onNodeWithContentDescription("Raw tool call 6").assertDoesNotExist()
    }

    @Test
    fun `a raw google rate-limit dump shows as a calm notice with opt-in details`() = runComposeUiTest {
        agentRun(AgentRunPreviewData.rateLimited, AppWindowClass.Expanded)

        onNodeWithContentDescription("Agent run error")
            .assertIsDisplayed()
            .assert(state("API rate limit reached · Provider asked to wait 10s — tap Run Live to retry."))
        assertEquals(0, onAllNodesWithText("RESOURCE_EXHAUSTED", substring = true).fetchSemanticsNodes().size)
        onNodeWithTag(AgentRunTags.ERROR_DETAILS).assert(hasText("Details ▾")).performClick()
        onNodeWithText("RESOURCE_EXHAUSTED", substring = true).assertIsDisplayed()
    }

    @Test
    fun `runs of other agents show no Foundry variants card`() = runComposeUiTest {
        agentRun(AgentRunPreviewData.verifiedReplay, AppWindowClass.Compact)
        assertEquals(0, onAllNodesWithTag(AgentRunTags.VARIANTS).fetchSemanticsNodes().size)
    }

    // endregion
}
