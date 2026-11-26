package dev.counterproof.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.ledger.LedgerPreviewData
import dev.counterproof.app.presentation.screens.ledger.LedgerScreen
import dev.counterproof.app.presentation.screens.ledger.LedgerUiEvent
import dev.counterproof.app.presentation.screens.ledger.LedgerUiState
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pure Ledger overload from [LedgerPreviewData], rendered headlessly: chart semantics, family tiles and row events. */
@OptIn(ExperimentalTestApi::class)
class LedgerScreenUiTest {
    private fun ComposeUiTest.ledger(state: LedgerUiState = LedgerPreviewData.ledger, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<LedgerUiEvent> {
        val events = mutableListOf<LedgerUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                LedgerScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun state(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    @Test
    fun `rating chart describes a multi-point history`() = runComposeUiTest {
        ledger()

        onNodeWithContentDescription("Current Rigor").assertIsDisplayed().assert(state("1702? · RD 187 · Auditor"))
        onNodeWithContentDescription("Rigor rating chart").assertIsDisplayed().assert(state("Rigor 1702?, RD 187, Auditor band, 5 points"))
        onNodeWithText("3 of 8 puzzles solved").assertIsDisplayed()
    }

    @Test
    fun `rating chart with no history shows the starting band and a note`() = runComposeUiTest {
        ledger(LedgerPreviewData.newPlayer)

        onNodeWithContentDescription("Rigor rating chart").assert(state("Rigor 1500?, RD 350, Auditor band, 0 points"))
        onNodeWithText("Solve a puzzle to plot your rating history").assertIsDisplayed()
        onNodeWithText("Finished sessions appear here.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `rating chart with one point`() = runComposeUiTest {
        ledger(LedgerPreviewData.onePoint)

        onNodeWithContentDescription("Rigor rating chart").assert(state("Rigor 1562?, RD 290, Auditor band, 1 point"))
        onNodeWithText("Solve a puzzle to plot your rating history").assertDoesNotExist()
    }

    @Test
    fun `family grid shows played and unprobed families`() = runComposeUiTest {
        ledger()

        onNodeWithContentDescription("Fault family breakdown").performScrollTo()
        onNodeWithContentDescription("Duplicates").performScrollTo().assert(state("2 of 2 won · mean Efficiency 82"))
        onNodeWithContentDescription("Overflow").performScrollTo().assert(state("0 of 1 won"))
        onNodeWithContentDescription("Partial fix").performScrollTo().assert(state("Not yet probed")).assertIsDisplayed()
    }

    @Test
    fun `session, capsule and import rows raise their events`() = runComposeUiTest {
        val events = ledger()

        onNodeWithContentDescription("Session Longest increasing run").performScrollTo().assert(state("Bug Found")).performClick()
        onNodeWithContentDescription("Capsule Longest increasing run").performScrollTo().assert(state("Verified here")).performClick()
        onNodeWithText("Import proof card").performScrollTo().performClick()
        assertEquals(listOf(LedgerUiEvent.OpenDebrief("s5"), LedgerUiEvent.OpenCapsule("cap1"), LedgerUiEvent.ImportCapsule), events)
    }

    @Test
    fun `expanded puts the record beside the shelves`() = runComposeUiTest {
        val events = ledger(windowClass = AppWindowClass.Expanded)

        onNodeWithContentDescription("Rigor rating chart").assertIsDisplayed()
        onNodeWithContentDescription("Session Integer mean").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Capsule Integer mean").performScrollTo().assert(state("Not verified here"))
        assertEquals(listOf<LedgerUiEvent>(LedgerUiEvent.OpenDebrief("s3")), events)
    }
}
