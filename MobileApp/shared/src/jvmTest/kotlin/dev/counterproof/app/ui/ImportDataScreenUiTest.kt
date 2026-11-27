package dev.counterproof.app.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.data.telemetry.ThesisSummary
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.importdata.CaseImportState
import dev.counterproof.app.presentation.screens.importdata.ImportDataPreviewData
import dev.counterproof.app.presentation.screens.importdata.ImportDataScreen
import dev.counterproof.app.presentation.screens.importdata.ImportDataTags
import dev.counterproof.app.presentation.screens.importdata.ImportDataUiEvent
import dev.counterproof.app.presentation.screens.importdata.ImportDataUiState
import dev.counterproof.app.presentation.screens.importdata.SummaryState
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pure Import & Thesis Export overload: the three cards, the per-line and per-file reports, and the Android notice. */
@OptIn(ExperimentalTestApi::class)
class ImportDataScreenUiTest {
    private fun ComposeUiTest.screen(state: ImportDataUiState, windowClass: AppWindowClass = AppWindowClass.Expanded): MutableList<ImportDataUiEvent> {
        val events = mutableListOf<ImportDataUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                ImportDataScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    @Test
    fun `the desktop layout shows the three cards and their buttons ask the screen to pick`() = runComposeUiTest {
        val events = screen(ImportDataPreviewData.idle)

        onNodeWithText("Puzzle Dataset (JSONL)").assertIsDisplayed()
        onNodeWithText("Multi-Device Telemetry (JSONL)").assertIsDisplayed()
        onNodeWithText("Thesis CSV Summary").assertIsDisplayed()
        onNodeWithText("412 own events · 0 imported events").assertIsDisplayed()
        onNodeWithTag(ImportDataTags.PICK_CASES).assertIsEnabled().performClick()
        onNodeWithTag(ImportDataTags.PICK_TELEMETRY).assertIsEnabled().performClick()
        onNodeWithTag(ImportDataTags.WRITE_SUMMARY).assertIsEnabled().performClick()

        assertEquals(listOf(ImportDataUiEvent.PickCases, ImportDataUiEvent.PickTelemetry, ImportDataUiEvent.PickSummaryFolder), events)
    }

    @Test
    fun `the case report lists accepted and rejected lines`() = runComposeUiTest {
        screen(ImportDataPreviewData.done, AppWindowClass.Compact)

        onNodeWithTag(ImportDataTags.CASE_STATUS).assertIsDisplayed()
        onNodeWithText("thesis-cases.jsonl: 2 accepted · 2 rejected").assertIsDisplayed()
        onNodeWithTag(ImportDataTags.caseLine(1)).assert(hasStateDescription("Accepted"))
        onNodeWithText("Line 1 · imp-abs-diff · Absolute difference").assertIsDisplayed()
        onNodeWithTag(ImportDataTags.caseLine(2)).assert(hasStateDescription("Rejected"))
        onNodeWithText("Line 2 · rejected (imp-wide): 8 code versions; at most 7").assertIsDisplayed()
    }

    @Test
    fun `the telemetry report shows each file and the totals`() = runComposeUiTest {
        screen(ImportDataPreviewData.done, AppWindowClass.Compact)

        onNodeWithTag(ImportDataTags.TELEMETRY_STATUS).performScrollTo()
        onNodeWithText("Total: 204 accepted · 12 duplicates · 1 rejected").assertIsDisplayed()
        onNodeWithTag(ImportDataTags.telemetryFile(1)).performScrollTo().assertIsDisplayed()
        onNodeWithText("counterproof-9b21d4c7-20261129-0910.jsonl").assertIsDisplayed()
        onNodeWithText("84 accepted · 12 duplicates · 1 rejected").assertIsDisplayed()
        onNodeWithText("line 7: unsupported version 2").assertIsDisplayed()
    }

    @Test
    fun `the summary confirms the folder and the rows of each CSV`() = runComposeUiTest {
        screen(ImportDataPreviewData.done)

        onNodeWithText("Wrote 6 CSVs to thesis-2026").performScrollTo().assertIsDisplayed()
        for (name in ThesisSummary.FILES) onNodeWithTag(ImportDataTags.summaryFile(name)).performScrollTo().assertIsDisplayed()
        onNodeWithText("38 rows").assertIsDisplayed()
        onNodeWithText("204 imported events", substring = true).assertIsDisplayed()
    }

    @Test
    fun `while a job runs every action is disabled, and failures are shown`() = runComposeUiTest {
        screen(ImportDataPreviewData.idle.copy(caseResult = CaseImportState.Working, summaryState = SummaryState.Failed("folder is read-only")))

        onNodeWithText("Checking puzzles…").assertIsDisplayed()
        onNodeWithTag(ImportDataTags.PICK_CASES).assertIsNotEnabled()
        onNodeWithTag(ImportDataTags.PICK_TELEMETRY).assertIsNotEnabled()
        onNodeWithTag(ImportDataTags.WRITE_SUMMARY).assertIsNotEnabled()
        onNodeWithText("Failed: folder is read-only").assertIsDisplayed()
    }

    @Test
    fun `off the desktop only the notice shows`() = runComposeUiTest {
        screen(ImportDataPreviewData.android, AppWindowClass.Compact)

        onNodeWithTag(ImportDataTags.DESKTOP_ONLY).assertIsDisplayed()
        onNodeWithText("Desktop only").assertIsDisplayed()
        onNodeWithTag(ImportDataTags.PICK_CASES).assertDoesNotExist()
        onNodeWithTag(ImportDataTags.WRITE_SUMMARY).assertDoesNotExist()
    }
}
