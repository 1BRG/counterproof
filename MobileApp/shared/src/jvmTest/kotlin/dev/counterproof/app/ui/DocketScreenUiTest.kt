package dev.counterproof.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.docket.ClaimFilter
import dev.counterproof.app.presentation.screens.docket.DocketPreviewData
import dev.counterproof.app.presentation.screens.docket.DocketScreen
import dev.counterproof.app.presentation.screens.docket.DocketSort
import dev.counterproof.app.presentation.screens.docket.DocketUiEvent
import dev.counterproof.app.presentation.screens.docket.DocketUiState
import dev.counterproof.app.presentation.screens.docket.StatusFilter
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure Puzzles overload from [DocketPreviewData] in its three layouts, rendered headlessly. */
@OptIn(ExperimentalTestApi::class)
class DocketScreenUiTest {
    private val races = mutableListOf<Pair<String, String>>()

    private fun ComposeUiTest.docket(state: DocketUiState = DocketPreviewData.docket, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<DocketUiEvent> {
        val events = mutableListOf<DocketUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                DocketScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass, onStartBotRace = { c, p -> races += c to p })
            }
        }
        return events
    }

    private fun state(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    private fun ComposeUiTest.pickFromMenu(pill: String, item: String) {
        onNodeWithText(pill).performScrollTo().performClick()
        waitForIdle()
        onNode(hasText(item) and hasAnyAncestor(isPopup())).performClick()
        waitForIdle()
    }

    @Test
    fun `compact shows the daily puzzle and the solved counter, and opens the daily puzzle on tap`() = runComposeUiTest {
        val events = docket()

        onNodeWithContentDescription("Daily Puzzle").assertIsDisplayed().assert(state("Longest increasing run"))
        onNodeWithText("3 of 8 solved").assertIsDisplayed()
        onNodeWithContentDescription("Daily Puzzle").performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.CaseOpened("longest-run")), events)
    }

    @Test
    fun `the compact filter bar raises mode, bug type, status and sort events from pills and menus`() = runComposeUiTest {
        val events = docket()

        onNodeWithText("Compare").performScrollTo().performClick()
        pickFromMenu("Bug Type", "Overflow")
        pickFromMenu("Status", "Solved")
        pickFromMenu("Sort: Default", "Difficulty ↑")
        pickFromMenu("Bug Type", "All bug types")
        assertEquals(
            listOf(
                DocketUiEvent.ClaimFilterChanged(ClaimFilter.Arbitrate),
                DocketUiEvent.FamilyFilterChanged("overflow"),
                DocketUiEvent.StatusFilterChanged(StatusFilter.Solved),
                DocketUiEvent.SortChanged(DocketSort.ResilienceAsc),
                DocketUiEvent.FamilyFilterChanged(null),
            ),
            events,
        )
    }

    @Test
    fun `compact puzzle cards show difficulty and the solved badge and open the puzzle`() = runComposeUiTest {
        val events = docket()

        onNodeWithContentDescription("Puzzle Integer mean").performScrollTo().assert(state("Solved")).assertIsDisplayed()
        onNodeWithText("✓ Solved · 74%").assertIsDisplayed()
        onNodeWithText("Difficulty 940").assertIsDisplayed()
        onNodeWithContentDescription("Puzzle Second-largest distinct value").performScrollTo().assert(state("Unsolved")).performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.CaseOpened("second-largest-equal")), events)
    }

    @Test
    fun `no band jargon reaches the cards`() = runComposeUiTest {
        docket(windowClass = AppWindowClass.Medium)
        for (word in listOf("Observer", "Tester", "Prober", "Auditor", "Refute", "Resilience")) {
            assertTrue(onAllNodesWithText(word, substring = true).fetchSemanticsNodes().isEmpty(), "\"$word\" is shown")
        }
    }

    @Test
    fun `medium grid opens a puzzle on tap`() = runComposeUiTest {
        val events = docket(windowClass = AppWindowClass.Medium)

        onNodeWithContentDescription("Puzzle Midpoint of a range").performScrollTo().performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.CaseOpened("midpoint-overflow")), events)
    }

    @Test
    fun `expanded selects into the preview pane and starts the puzzle from it`() = runComposeUiTest {
        val events = docket(windowClass = AppWindowClass.Expanded)

        onNodeWithContentDescription("Puzzle preview").assertIsDisplayed()
        onNodeWithText("Return the length of the longest strictly increasing run.").assertIsDisplayed()
        onNodeWithText("Par 5 tries").assertIsDisplayed()
        // Longest increasing run is solved: its Expected code is unlocked (Visible, no lock).
        onNodeWithContentDescription("Code Expected").assert(state("Visible"))
        onNodeWithContentDescription("Code Buggy Code").assert(state("Visible"))

        onNodeWithContentDescription("Puzzle Fewest coins").performScrollTo().performClick()
        onNodeWithText("Start Puzzle").performScrollTo().performClick()
        assertEquals(listOf(DocketUiEvent.CaseSelected("coins-greedy"), DocketUiEvent.CaseOpened("longest-run")), events)
    }

    @Test
    fun `the expanded preview offers the four local bots and races the picked one`() = runComposeUiTest {
        val events = docket(windowClass = AppWindowClass.Expanded)

        onNodeWithText("Match vs Bot").performScrollTo().assertIsDisplayed()
        for (bot in listOf("Scatter · 800", "Edgewalker · 1150", "Saboteur · 1300", "Gradient · 1500")) {
            onNodeWithText(bot).performScrollTo().assertIsDisplayed()
        }
        onNodeWithText("Edgewalker · 1150").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        onNodeWithText("Play Edgewalker").performScrollTo().performClick()
        onNodeWithText("Saboteur · 1300").performScrollTo().performClick()
        onNodeWithText("Saboteur · 1300").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        onNodeWithText("Play Saboteur").performScrollTo().performClick()

        assertEquals(listOf("longest-run" to "edgewalker", "longest-run" to "saboteur"), races)
        assertTrue(events.isEmpty(), "racing a bot is not a docket event: $events")
    }

    @Test
    fun `a compare and vote preview has no bot race`() = runComposeUiTest {
        val docket = DocketPreviewData.docket
        val compare = docket.preview!!.case.copy(claim = ClaimKind.ARBITRATE)
        docket(docket.copy(preview = docket.preview!!.copy(case = compare)), AppWindowClass.Expanded)

        onNodeWithText("Start Puzzle").performScrollTo().assertIsDisplayed()
        onNodeWithText("Match vs Bot").assertDoesNotExist()
        onNodeWithText("Play Edgewalker").assertDoesNotExist()
    }

    @Test
    fun `an empty filtered list offers clear filters`() = runComposeUiTest {
        val events = docket(DocketPreviewData.filteredEmpty)

        onNodeWithText("No puzzle matches these filters.").assertIsDisplayed()
        onNodeWithText("Clear").assertExists()
        onNodeWithText("Clear filters").performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.ClearFilters), events)
    }
}
