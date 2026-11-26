package dev.counterproof.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.docket.ClaimFilter
import dev.counterproof.app.presentation.screens.docket.DocketPreviewData
import dev.counterproof.app.presentation.screens.docket.DocketScreen
import dev.counterproof.app.presentation.screens.docket.DocketSort
import dev.counterproof.app.presentation.screens.docket.DocketUiEvent
import dev.counterproof.app.presentation.screens.docket.DocketUiState
import dev.counterproof.app.presentation.screens.docket.StatusFilter
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pure Docket overload from [DocketPreviewData] in its three layouts, rendered headlessly. */
@OptIn(ExperimentalTestApi::class)
class DocketScreenUiTest {
    private fun ComposeUiTest.docket(state: DocketUiState = DocketPreviewData.docket, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<DocketUiEvent> {
        val events = mutableListOf<DocketUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                DocketScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun state(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    @Test
    fun `compact shows the daily case and opens it on tap`() = runComposeUiTest {
        val events = docket()

        onNodeWithContentDescription("Daily Case").assertIsDisplayed().assert(state("Longest increasing run"))
        onNodeWithText("3 of 8 solved · 8 shown").assertIsDisplayed()
        onNodeWithContentDescription("Daily Case").performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.CaseOpened("longest-run")), events)
    }

    @Test
    fun `filter chips raise claim, family, status and sort events`() = runComposeUiTest {
        val events = docket()

        onNodeWithText("Arbitrate").performScrollTo().performClick()
        onNodeWithText("Overflow").performScrollTo().performClick()
        onNodeWithText("Solved").performScrollTo().performClick()
        onNodeWithText("Sort: default").performScrollTo().performClick()
        onNodeWithText("All bug types").performScrollTo().performClick()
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
    fun `compact case rows show solved state and open the case`() = runComposeUiTest {
        val events = docket()

        onNodeWithContentDescription("Case Integer mean").performScrollTo().assert(state("Solved")).assertIsDisplayed()
        onNodeWithText("Solved · best 74% efficiency").assertIsDisplayed()
        onNodeWithContentDescription("Case Second-largest distinct value").performScrollTo().assert(state("Unsolved")).performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.CaseOpened("second-largest-equal")), events)
    }

    @Test
    fun `medium grid opens a case on tap`() = runComposeUiTest {
        val events = docket(windowClass = AppWindowClass.Medium)

        onNodeWithContentDescription("Case Midpoint of a range").performScrollTo().performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.CaseOpened("midpoint-overflow")), events)
    }

    @Test
    fun `expanded selects into the preview pane and opens from it`() = runComposeUiTest {
        val events = docket(windowClass = AppWindowClass.Expanded)

        onNodeWithContentDescription("Case preview").assertIsDisplayed()
        onNodeWithText("Return the length of the longest strictly increasing run.").assertIsDisplayed()
        onNodeWithText("Par 5 tries").assertIsDisplayed()
        onNodeWithContentDescription("Lane Reference").assert(state("Sealed"))
        onNodeWithContentDescription("Lane Suspect").assert(state("Open"))

        onNodeWithContentDescription("Case Fewest coins").performScrollTo().performClick()
        onNodeWithText("Open in Solve").performScrollTo().performClick()
        assertEquals(listOf(DocketUiEvent.CaseSelected("coins-greedy"), DocketUiEvent.CaseOpened("longest-run")), events)
    }

    @Test
    fun `an empty filtered list offers clear filters`() = runComposeUiTest {
        val events = docket(DocketPreviewData.filteredEmpty)

        onNodeWithText("No puzzle matches these filters.").assertIsDisplayed()
        val clear = onAllNodesWithText("Clear filters")
        assertEquals(2, clear.fetchSemanticsNodes().size, "one in the chip row, one under the note")
        clear[1].performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.ClearFilters), events)
    }
}
