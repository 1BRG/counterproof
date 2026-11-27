package dev.counterproof.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.telemetry.TelemetryConsentContent
import dev.counterproof.app.presentation.screens.telemetry.TelemetryConsentUiEvent
import dev.counterproof.app.presentation.screens.telemetry.TelemetryExportState
import dev.counterproof.app.presentation.screens.telemetry.TelemetryPreviewData
import dev.counterproof.app.presentation.screens.telemetry.TelemetryScreen
import dev.counterproof.app.presentation.screens.telemetry.TelemetryTags
import dev.counterproof.app.presentation.screens.telemetry.TelemetryUiEvent
import dev.counterproof.app.presentation.screens.telemetry.TelemetryUiState
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pure Telemetry overload (switch, raw rows, export and share, Delete all) and the consent sheet's content. */
@OptIn(ExperimentalTestApi::class)
class TelemetryScreenUiTest {
    private fun ComposeUiTest.telemetry(state: TelemetryUiState, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<TelemetryUiEvent> {
        val events = mutableListOf<TelemetryUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                TelemetryScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    @Test
    fun `the switch shows the recording participant and toggles`() = runComposeUiTest {
        val events = telemetry(TelemetryPreviewData.recording)

        onNodeWithTag(TelemetryTags.OPT_IN).assertIsOn()
        onNodeWithText("Recording as participant 3f6c1e0a").assertIsDisplayed()
        onNodeWithTag(TelemetryTags.OPT_IN).performClick()

        assertEquals(listOf<TelemetryUiEvent>(TelemetryUiEvent.ToggleOptIn(false)), events)
    }

    @Test
    fun `off and empty, the screen says nothing is recorded and exports are disabled`() = runComposeUiTest {
        val events = telemetry(TelemetryPreviewData.off)

        onNodeWithTag(TelemetryTags.OPT_IN).assertIsOff()
        onNodeWithText("Off: nothing is recorded.").assertIsDisplayed()
        onNodeWithText("No events. Turn on recording", substring = true).performScrollTo().assertIsDisplayed()
        onNodeWithTag(TelemetryTags.EXPORT_PENDING).performScrollTo().assertIsNotEnabled()
        onNodeWithTag(TelemetryTags.EXPORT_ALL).assertIsNotEnabled()
        onNodeWithTag(TelemetryTags.DELETE_ALL).assertIsNotEnabled()
        onNodeWithTag(TelemetryTags.OPT_IN).performClick()

        assertEquals(listOf<TelemetryUiEvent>(TelemetryUiEvent.ToggleOptIn(true)), events)
    }

    @Test
    fun `raw rows show seq, type, time, case and payload`() = runComposeUiTest {
        telemetry(TelemetryPreviewData.recording)

        onNodeWithText("4 stored · 3 not exported").assertIsDisplayed()
        onNodeWithText("probe.committed 2").assertIsDisplayed()
        onNodeWithTag(TelemetryTags.row(4)).performScrollTo().assertIsDisplayed()
        onNodeWithText("2026-11-28T14:03:11Z").assertIsDisplayed()
        onNodeWithText("""{"optIn":true}""").performScrollTo().assertIsDisplayed()
        onNodeWithText("The latest 4 of 4, newest first").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `desktop exports pending and all, Android also shares`() = runComposeUiTest {
        var events = mutableListOf<TelemetryUiEvent>()
        var state by mutableStateOf(TelemetryPreviewData.recording.copy(isDesktop = true))
        setContent {
            CounterproofPreviewTheme {
                TelemetryScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Expanded)
            }
        }
        onNodeWithTag(TelemetryTags.SHARE).assertDoesNotExist()
        onNodeWithTag(TelemetryTags.EXPORT_PENDING).performScrollTo().assertIsEnabled().performClick()
        onNodeWithTag(TelemetryTags.EXPORT_ALL).performClick()
        assertEquals(listOf<TelemetryUiEvent>(TelemetryUiEvent.Export(onlyPending = true), TelemetryUiEvent.Export(onlyPending = false)), events)

        events = mutableListOf()
        state = TelemetryPreviewData.recording.copy(isDesktop = false, exportState = TelemetryExportState.Saved("counterproof-3f6c1e0a-20261128-1403.jsonl", 3))
        waitForIdle()
        onNodeWithTag(TelemetryTags.SHARE).performScrollTo().performClick()
        assertEquals(listOf<TelemetryUiEvent>(TelemetryUiEvent.Share), events)
        onNodeWithText("Saved 3 events to counterproof-3f6c1e0a-20261128-1403.jsonl").assertIsDisplayed()
    }

    @Test
    fun `delete all asks for confirmation`() = runComposeUiTest {
        var events = mutableListOf<TelemetryUiEvent>()
        var state by mutableStateOf(TelemetryPreviewData.recording)
        setContent {
            CounterproofPreviewTheme {
                TelemetryScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
            }
        }
        onNodeWithTag(TelemetryTags.DELETE_ALL).performScrollTo().performClick()
        assertEquals(listOf<TelemetryUiEvent>(TelemetryUiEvent.DeleteAll), events)

        events = mutableListOf()
        state = state.copy(confirmDelete = true)
        waitForIdle()
        onNodeWithText("Delete all telemetry?").assertIsDisplayed()
        onNodeWithText("Cancel").performClick()
        onNodeWithText("Delete").performClick()
        assertEquals(listOf(TelemetryUiEvent.DismissDeleteAll, TelemetryUiEvent.ConfirmDeleteAll), events)
    }

    @Test
    fun `the consent sheet shows the verbatim text and both choices`() = runComposeUiTest {
        val events = mutableListOf<TelemetryConsentUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                TelemetryConsentContent(onUiEvent = { events += it })
            }
        }
        onNodeWithText(
            "Counterproof can record how you solve: the inputs you build, timings, grades and votes. It never records API keys or " +
                "anything outside the app. Data stays on this device until you export it yourself. It supports a university thesis on how people find bugs.",
        ).assertIsDisplayed()
        onNodeWithTag(TelemetryTags.CONSENT_ACCEPT).assertIsDisplayed()
        onNodeWithText("Record my sessions").assertIsDisplayed()
        onNodeWithText("Not now").performClick()
        onNodeWithTag(TelemetryTags.CONSENT_ACCEPT).performClick()

        assertEquals(listOf(TelemetryConsentUiEvent.Decline, TelemetryConsentUiEvent.Accept), events)
    }
}
