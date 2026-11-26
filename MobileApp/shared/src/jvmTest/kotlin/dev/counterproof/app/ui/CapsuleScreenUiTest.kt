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
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.capsule.CapsulePreviewData
import dev.counterproof.app.presentation.screens.capsule.CapsuleScreen
import dev.counterproof.app.presentation.screens.capsule.CapsuleUiEvent
import dev.counterproof.app.presentation.screens.capsule.CapsuleUiState
import dev.counterproof.app.presentation.screens.capsule.IMPORT_FIELD_TAG
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pure Capsule overload from [CapsulePreviewData]: the seal glyph, the card's checks, unseal and import. */
@OptIn(ExperimentalTestApi::class)
class CapsuleScreenUiTest {
    private fun ComposeUiTest.capsule(state: CapsuleUiState, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<CapsuleUiEvent> {
        val events = mutableListOf<CapsuleUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                CapsuleScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private val rings = CapsulePreviewData.verifiedCard.glyph.rings

    @Test
    fun `a verified capsule shows its glyph, hash, origin and both checks`() = runComposeUiTest {
        capsule(CapsulePreviewData.verified)

        onNodeWithContentDescription("Seal glyph")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Verified · $rings rings"))
        onNodeWithText(CapsulePreviewData.verifiedCard.hashText).assertIsDisplayed()
        onNodeWithText("Saved on Android").assertIsDisplayed()
        onNodeWithContentDescription("Local verification").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Reproduced on this device: identical 37 steps across 2 code versions"),
        )
        onNodeWithContentDescription("Cross-platform verification").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Matches the proof recorded on the other platform"),
        )
    }

    @Test
    fun `a mismatch draws the dashed ring state and names the failing field`() = runComposeUiTest {
        capsule(CapsulePreviewData.mismatch)

        onNodeWithContentDescription("Seal glyph")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Mismatch · $rings rings"))
        onNodeWithText("Imported").assertIsDisplayed()
        onNodeWithContentDescription("Local verification").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Mismatch: lane 1 steps expected 19, got 21"),
        )
        onNodeWithContentDescription("Cross-platform verification").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "No proof from the other platform to compare"),
        )
    }

    @Test
    fun `verifying draws no verification ring and disables verify`() = runComposeUiTest {
        capsule(CapsulePreviewData.running)

        onNodeWithContentDescription("Seal glyph")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Verifying · $rings rings"))
        onNodeWithText("Verifying on this device…").assertIsDisplayed()
        onNodeWithText("Verify").performScrollTo().assertIsNotEnabled()
        assertEquals(CapsuleVerifyStatus.Running, CapsulePreviewData.running.card?.verify)
    }

    @Test
    fun `a sealed lane stays collapsed until unsealed`() = runComposeUiTest {
        var state by mutableStateOf(CapsulePreviewData.verified)
        val events = mutableListOf<CapsuleUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                CapsuleScreen(uiState = state, onUiEvent = { e ->
                    events += e
                    if (e is CapsuleUiEvent.ToggleUnseal) {
                        val card = state.card!!
                        state = state.copy(card = card.copy(lanes = card.lanes.map { if (it.index == e.lane) it.copy(expanded = !it.expanded) else it }))
                    }
                }, windowClass = AppWindowClass.Compact)
            }
        }

        onNodeWithContentDescription("Lane Reference source").assertDoesNotExist()
        onNodeWithText("Reveal code").performScrollTo().performClick()
        onNodeWithContentDescription("Lane Reference source").performScrollTo().assertIsDisplayed()
        onNodeWithText("Hide again").performScrollTo().performClick()
        onNodeWithContentDescription("Lane Reference source").assertDoesNotExist()

        assertEquals(listOf<CapsuleUiEvent>(CapsuleUiEvent.ToggleUnseal(1), CapsuleUiEvent.ToggleUnseal(1)), events)
    }

    @Test
    fun `verify, share, save and open on bench emit their events`() = runComposeUiTest {
        val events = capsule(CapsulePreviewData.verified)

        onNodeWithText("Verify").performScrollTo().performClick()
        onNodeWithText("Share").performScrollTo().performClick()
        onNodeWithText("Save .cproof").performScrollTo().performClick()
        onNodeWithText("Open in Solve").performScrollTo().performClick()
        onNodeWithText("Import another proof card").performScrollTo().performClick()

        assertEquals(
            listOf(CapsuleUiEvent.Verify, CapsuleUiEvent.Share, CapsuleUiEvent.SaveFile, CapsuleUiEvent.OpenOnBench, CapsuleUiEvent.ImportAnother),
            events,
        )
    }

    @Test
    fun `pasting a token and verifying imports it, and a file can be opened`() = runComposeUiTest {
        var state by mutableStateOf(CapsulePreviewData.import)
        val events = mutableListOf<CapsuleUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                CapsuleScreen(uiState = state, onUiEvent = { e ->
                    events += e
                    if (e is CapsuleUiEvent.ImportTextChanged) state = state.copy(importText = e.text)
                }, windowClass = AppWindowClass.Compact)
            }
        }

        onNodeWithContentDescription("Import capsule").assertIsDisplayed()
        onNodeWithTag(IMPORT_FIELD_TAG).performTextInput("cp1.abc.01234567")
        onNodeWithText("Verify").performClick()
        onNodeWithText("Open .cproof file").performClick()

        assertEquals(
            listOf(CapsuleUiEvent.ImportTextChanged("cp1.abc.01234567"), CapsuleUiEvent.ImportToken("cp1.abc.01234567"), CapsuleUiEvent.OpenFile),
            events,
        )
    }

    @Test
    fun `a rejected import shows the exact reason`() = runComposeUiTest {
        capsule(CapsulePreviewData.importRejected)

        onNodeWithContentDescription("Import error").assertIsDisplayed()
        onNodeWithText("The capsule is damaged (checksum mismatch).").assertIsDisplayed()
    }

    @Test
    fun `the expanded layout keeps the card readable`() = runComposeUiTest {
        capsule(CapsulePreviewData.verified, AppWindowClass.Expanded)

        onNodeWithContentDescription("Seal glyph").assertIsDisplayed()
        // The toolbar title and the card title.
        assertEquals(2, onAllNodesWithText("Longest increasing run").fetchSemanticsNodes().size)
    }
}
