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
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.ledger.LedgerPreviewData
import dev.counterproof.app.presentation.screens.ledger.LedgerScreen
import dev.counterproof.app.presentation.screens.ledger.LedgerUiEvent
import dev.counterproof.app.presentation.screens.ledger.LedgerUiState
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure Progress overload from [LedgerPreviewData], rendered headlessly: hero rating, chart, mastery and shelves. */
@OptIn(ExperimentalTestApi::class)
class LedgerScreenUiTest {
    private fun ComposeUiTest.ledger(state: LedgerUiState = LedgerPreviewData.ledger, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<LedgerUiEvent> {
        val events = mutableListOf<LedgerUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                LedgerScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun state(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    /** No text node anywhere ends in a bare `?` rating such as `1702?`. */
    private fun ComposeUiTest.assertNoQuestionRatings() {
        for (rating in listOf("1702?", "1500?", "1562?")) {
            assertTrue(onAllNodesWithText(rating, substring = true).fetchSemanticsNodes().isEmpty(), "found $rating")
        }
    }

    @Test
    fun `the hero shows the bare rating with a Provisional pill and the curve`() = runComposeUiTest {
        ledger()

        onNodeWithContentDescription("Current rating").assertIsDisplayed().assert(state("1702 · Provisional · ±187"))
        onNodeWithText("1702").assertIsDisplayed()
        onNodeWithText("Provisional").assertIsDisplayed()
        onNodeWithText("Provisional until ±110 (now ±187)").assertIsDisplayed()
        onNodeWithText("3 of 8 puzzles solved").assertIsDisplayed()
        onNodeWithContentDescription("Rating chart").assertIsDisplayed().assert(state("Rating 1702, provisional, ±187, 5 points"))
        assertNoQuestionRatings()
    }

    @Test
    fun `rating chart with no history shows the starting band and a note`() = runComposeUiTest {
        ledger(LedgerPreviewData.newPlayer)

        onNodeWithContentDescription("Rating chart").assert(state("Rating 1500, provisional, ±350, 0 points"))
        onNodeWithText("Solve a puzzle to plot your rating history").assertIsDisplayed()
        onNodeWithText("Finished sessions appear here.").performScrollTo().assertIsDisplayed()
        assertNoQuestionRatings()
    }

    @Test
    fun `rating chart with one point`() = runComposeUiTest {
        ledger(LedgerPreviewData.onePoint)

        onNodeWithContentDescription("Rating chart").assert(state("Rating 1562, provisional, ±290, 1 point"))
        onNodeWithText("Solve a puzzle to plot your rating history").assertDoesNotExist()
    }

    @Test
    fun `bug type mastery shows efficiency in plain words and Not started`() = runComposeUiTest {
        ledger()

        onNodeWithText("4 of 14 explored").performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Bug type mastery").performScrollTo()
        onNodeWithContentDescription("Duplicates").performScrollTo().assert(state("2 of 2 solved · 82% efficiency"))
        onNodeWithText("2/2 · 82% efficiency").assertIsDisplayed()
        onNodeWithContentDescription("Overflow").performScrollTo().assert(state("0 of 1 solved"))
        onNodeWithContentDescription("Partial fix").performScrollTo().assert(state("Not started")).assertIsDisplayed()
        assertTrue(onAllNodesWithText("Not yet probed").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `session, proof card and import rows raise their events`() = runComposeUiTest {
        val events = ledger()

        onNodeWithContentDescription("Session Longest increasing run").performScrollTo().assert(state("Solved")).performClick()
        onNodeWithText("Solved · 83% efficiency").assertIsDisplayed()
        onNodeWithText("+52").assertIsDisplayed()
        onNodeWithContentDescription("Proof card Longest increasing run").performScrollTo().assert(state("Verified here")).performClick()
        onNodeWithText("+ Import Proof").performClick()
        assertEquals(listOf(LedgerUiEvent.OpenDebrief("s5"), LedgerUiEvent.OpenCapsule("cap1"), LedgerUiEvent.ImportCapsule), events)
    }

    @Test
    fun `expanded puts mastery beside the proof cards, suites and sessions`() = runComposeUiTest {
        val events = ledger(windowClass = AppWindowClass.Expanded)

        onNodeWithContentDescription("Rating chart").assertIsDisplayed()
        onNodeWithText("MergeIntervalsTest.kt").performScrollTo().assertIsDisplayed()
        onNodeWithText("3 checks · 100% covered").assertIsDisplayed()
        onNodeWithContentDescription("Test suite Merge intervals").performClick()
        onNodeWithContentDescription("Session Integer mean").performScrollTo().assertIsDisplayed().performClick()
        onNodeWithContentDescription("Proof card Integer mean").performScrollTo().assert(state("Not verified here"))
        assertEquals(listOf(LedgerUiEvent.OpenSuite("suite1"), LedgerUiEvent.OpenDebrief("s3")), events)
    }
}
