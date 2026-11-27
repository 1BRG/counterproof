package dev.counterproof.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.settings.ApiKeyUi
import dev.counterproof.app.presentation.screens.settings.SettingsPreviewData
import dev.counterproof.app.presentation.screens.settings.SettingsScreen
import dev.counterproof.app.presentation.screens.settings.SettingsTags
import dev.counterproof.app.presentation.screens.settings.SettingsUiEvent
import dev.counterproof.app.presentation.screens.settings.SettingsUiState
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure Settings overload: provider chips, masked keys, the desktop-only Ollama panel and the delete confirmation. */
@OptIn(ExperimentalTestApi::class)
class SettingsScreenUiTest {
    private fun ComposeUiTest.settings(state: SettingsUiState, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<SettingsUiEvent> {
        val events = mutableListOf<SettingsUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                SettingsScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    @Test
    fun `choosing a provider raises its event`() = runComposeUiTest {
        val events = settings(SettingsUiState(loading = false))

        onNodeWithText("Without a provider", substring = true).assertIsDisplayed()
        onNodeWithTag(SettingsTags.provider(AiProviderKind.OPENAI)).performClick()
        onNodeWithTag(SettingsTags.provider(AiProviderKind.GOOGLE)).performClick()

        assertEquals(
            listOf<SettingsUiEvent>(SettingsUiEvent.ProviderChanged(AiProviderKind.OPENAI), SettingsUiEvent.ProviderChanged(AiProviderKind.GOOGLE)),
            events,
        )
    }

    @Test
    fun `the cloud panel offers the november 2026 models and picks one`() = runComposeUiTest {
        val events = settings(SettingsPreviewData.cloud)

        assertTrue(onAllNodesWithText("claude-sonnet-5-5").fetchSemanticsNodes().isNotEmpty())
        assertEquals(0, onAllNodesWithText("claude-sonnet-4-5").fetchSemanticsNodes().size)
        onNodeWithText("claude-opus-5-5").performScrollTo().performClick()
        onNodeWithText("claude-fable-5-2").performScrollTo().assertIsDisplayed()

        assertTrue(SettingsUiEvent.ModelChanged("claude-opus-5-5") in events, events.toString())
    }

    @Test
    fun `android hides ollama while desktop shows its address, test and models`() = runComposeUiTest {
        var desktop by mutableStateOf(false)
        val events = mutableListOf<SettingsUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                SettingsScreen(
                    uiState = if (desktop) SettingsPreviewData.ollama else SettingsPreviewData.cloud,
                    onUiEvent = { events += it },
                    windowClass = AppWindowClass.Compact,
                )
            }
        }

        assertEquals(0, onAllNodesWithText("Ollama (local)").fetchSemanticsNodes().size)
        onNodeWithText("Ollama runs on desktop only.").assertIsDisplayed()

        desktop = true
        waitForIdle()
        onNodeWithText("Ollama (local)").assertIsDisplayed()
        onNodeWithTag(SettingsTags.OLLAMA_SECTION).assertIsDisplayed()
        onNodeWithTag(SettingsTags.BASE_URL_FIELD).assertIsDisplayed()
        onNodeWithText("Connected: 2 models installed").performScrollTo().assertIsDisplayed()
        onNodeWithText("Test connection").performScrollTo().performClick()
        onNodeWithText("qwen2.5-coder:32b").performScrollTo().performClick()

        assertTrue(SettingsUiEvent.TestOllamaConnection in events)
        assertTrue(SettingsUiEvent.ModelChanged("qwen2.5-coder:32b") in events)
    }

    @Test
    fun `a stored key shows only masked and a new key is sent once, then cleared from the field`() = runComposeUiTest {
        val events = settings(SettingsPreviewData.cloud)

        onNodeWithContentDescription("API key").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "••••1234"))
        onNodeWithText("Stored key: ••••1234").assertIsDisplayed()
        onNodeWithText("Save key").assertIsNotEnabled()

        onNodeWithTag(SettingsTags.KEY_FIELD).performTextInput("sk-ant-new-key-9876")
        onNodeWithText("Save key").performClick()
        onNodeWithText("Clear").performClick()
        onNodeWithText("Save key").assertIsNotEnabled()

        assertEquals(
            listOf<SettingsUiEvent>(
                SettingsUiEvent.SaveApiKey(AiProviderKind.ANTHROPIC, "sk-ant-new-key-9876"),
                SettingsUiEvent.ClearApiKey(AiProviderKind.ANTHROPIC),
            ),
            events,
        )
        assertEquals(0, onAllNodesWithText("sk-ant-new-key-9876").fetchSemanticsNodes().size)
    }

    @Test
    fun `a provider without a key says not set and cannot clear`() = runComposeUiTest {
        settings(SettingsPreviewData.cloud.copy(provider = AiProviderKind.OPENAI, keys = AiProviderKind.cloud.map { ApiKeyUi(it, null) }))

        onNodeWithText("Stored key: Not set").assertIsDisplayed()
        onNodeWithText("Clear").assertIsNotEnabled()
    }

    @Test
    fun `delete all data asks for confirmation`() = runComposeUiTest {
        var state by mutableStateOf(SettingsPreviewData.cloud)
        val events = mutableListOf<SettingsUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                SettingsScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Medium)
            }
        }

        onNodeWithText("Delete all data").performScrollTo().performClick()
        assertEquals(listOf<SettingsUiEvent>(SettingsUiEvent.RequestDeleteAllData), events)
        assertEquals(0, onAllNodesWithText("Delete all data?").fetchSemanticsNodes().size)

        state = state.copy(confirmDelete = true)
        waitForIdle()
        onNodeWithText("Delete all data?").assertIsDisplayed()
        onNodeWithText("Cancel").performClick()
        onNodeWithText("Delete").performClick()

        assertEquals(
            listOf(SettingsUiEvent.RequestDeleteAllData, SettingsUiEvent.DismissDeleteAllData, SettingsUiEvent.ConfirmDeleteAllData),
            events,
        )
    }

    @Test
    fun `bench preferences raise their events`() = runComposeUiTest {
        val events = settings(SettingsPreviewData.ollama)

        onNodeWithText("Haptics").performScrollTo().performClick()
        onNodeWithText("Reduce motion").performScrollTo().performClick()
        onNodeWithContentDescription("More workers").performScrollTo().performClick()
        onNodeWithContentDescription("Search workers").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "4"))
        onNodeWithTag(SettingsTags.SEED_FIELD).performScrollTo().performTextInput("7")

        assertEquals(SettingsUiEvent.HapticsToggled(false), events[0])
        assertEquals(SettingsUiEvent.ReduceMotionToggled(true), events[1])
        assertEquals(SettingsUiEvent.FuzzWorkersChanged(5), events[2])
        assertTrue(events.last() is SettingsUiEvent.SessionSeedChanged)
    }
}
