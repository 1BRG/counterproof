package dev.counterproof.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.presentation.components.agent.FoundryVariantTags
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.foundry.FoundryParamKind
import dev.counterproof.app.presentation.screens.foundry.FoundryPreset
import dev.counterproof.app.presentation.screens.foundry.FoundryPreviewData
import dev.counterproof.app.presentation.screens.foundry.FoundryScreen
import dev.counterproof.app.presentation.screens.foundry.FoundryTags
import dev.counterproof.app.presentation.screens.foundry.FoundryUiEvent
import dev.counterproof.app.presentation.screens.foundry.FoundryUiState
import dev.counterproof.app.presentation.screens.lab.LabPreviewData
import dev.counterproof.app.presentation.screens.lab.LabScreen
import dev.counterproof.app.presentation.screens.lab.LabTags
import dev.counterproof.app.presentation.screens.lab.LabUiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure Foundry overload on Compact and Expanded: the form, the strategy graph, variant cards and Save. */
@OptIn(ExperimentalTestApi::class)
class FoundryScreenUiTest {
    private fun ComposeUiTest.foundry(state: FoundryUiState, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<FoundryUiEvent> {
        val events = mutableListOf<FoundryUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                FoundryScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun state(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test
    fun `the compact form shows the merge preset and raises its editing events`() = runComposeUiTest {
        val events = foundry(FoundryPreviewData.idle)

        onNodeWithTag(FoundryTags.preset(FoundryPreset.MergeIntervals)).assertIsSelected()
        onNodeWithText("Offline Replay Only").assertIsDisplayed()
        onNodeWithTag(FoundryTags.TITLE).performScrollTo().assert(hasText("Merge intervals"))
        onNodeWithTag(FoundryTags.paramKind(0, FoundryParamKind.Intervals)).performScrollTo().assertIsSelected()
        onNodeWithTag(FoundryTags.returnType(KiteType.ListOf(KiteType.Interval))).performScrollTo().assertIsSelected()
        onNodeWithTag(FoundryTags.removeParam(0)).performScrollTo().assertIsNotEnabled()
        onNodeWithContentDescription("Option count").performScrollTo().assert(state("4 options"))
        onNodeWithContentDescription("Koog strategy graph").performScrollTo().assert(state("Idle · 0 of 5 nodes visited"))
        onNodeWithContentDescription("Puzzle Creator status").performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Generated options").performScrollTo().assert(state("Generated options · 0"))
        onNodeWithContentDescription("Save as puzzle").performScrollTo().assertIsNotEnabled()
        assertEquals(0, onAllNodesWithTag(FoundryTags.VIEW_RUN).fetchSemanticsNodes().size)

        onNodeWithTag(FoundryTags.preset(FoundryPreset.DedupKeepOrder)).performScrollTo().performClick()
        onNodeWithTag(FoundryTags.TITLE).performScrollTo().performTextReplacement("Merge closed intervals")
        onNodeWithTag(FoundryTags.paramKind(0, FoundryParamKind.IntArray)).performScrollTo().performClick()
        onNodeWithTag(FoundryTags.ADD_PARAM).performScrollTo().performClick()
        onNodeWithTag(FoundryTags.returnType(KiteType.Int)).performScrollTo().performClick()
        onNodeWithTag(FoundryTags.COUNT_UP).performScrollTo().performClick()
        onNodeWithTag(FoundryTags.START).performScrollTo().assertIsEnabled().performClick()

        // The state here is fixed, so the field may also re-emit its unchanged value: check the edit, then the rest.
        assertEquals(FoundryUiEvent.TitleChanged("Merge closed intervals"), events.first { it is FoundryUiEvent.TitleChanged })
        assertEquals(
            listOf(
                FoundryUiEvent.PresetSelected(FoundryPreset.DedupKeepOrder),
                FoundryUiEvent.ParamKindChanged(0, FoundryParamKind.IntArray),
                FoundryUiEvent.AddParam,
                FoundryUiEvent.ReturnTypeChanged(KiteType.Int),
                FoundryUiEvent.CountChanged(5),
                FoundryUiEvent.Start,
            ),
            events.filterNot { it is FoundryUiEvent.TitleChanged },
        )
    }

    @Test
    fun `a running Foundry offers Stop, locks the form and keeps Save disabled`() = runComposeUiTest {
        val events = foundry(FoundryPreviewData.running, AppWindowClass.Medium)

        onNodeWithContentDescription("Koog strategy graph").assert(state("Active: Run tools · 3 of 5 nodes visited"))
        onNodeWithContentDescription("Puzzle Creator status").assert(state("Writing options · 2 of 4 submitted"))
        onNodeWithTag(FoundryTags.TITLE).performScrollTo().assertIsNotEnabled()
        onNodeWithTag(FoundryTags.COUNT_UP).performScrollTo().assertIsNotEnabled()
        onNodeWithContentDescription("Save as puzzle").performScrollTo().assertIsNotEnabled()
        assertEquals(0, onAllNodesWithTag(FoundryTags.START).fetchSemanticsNodes().size)
        onNodeWithText("Submitted Option · Accepted as Option A").performScrollTo().assertIsDisplayed()
        onNodeWithTag(FoundryTags.STOP).performScrollTo().performClick()
        assertEquals(listOf<FoundryUiEvent>(FoundryUiEvent.Stop), events)
    }

    @Test
    fun `the expanded finished run shows variant cards that expand, Save and View run`() = runComposeUiTest {
        val events = foundry(FoundryPreviewData.finished, AppWindowClass.Expanded)

        onNodeWithContentDescription("Koog strategy graph").assert(state("Completed · Finish"))
        onNodeWithContentDescription("Puzzle Creator status").assert(state("Done · 3 options submitted"))
        onNodeWithContentDescription("Generated options").assert(state("Generated options · 3"))
        onNodeWithContentDescription("Generated option Sort + merge").performScrollTo().assert(state("Option A · code shown"))
        onNodeWithText("val sorted = sortedByStart(intervals)", substring = true).performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Generated option Strict overlap").performScrollTo().assert(state("Option B · code hidden"))
        assertTrue(onAllNodesWithText("if (iv.start < curEnd)", substring = true).fetchSemanticsNodes().isEmpty())

        onNodeWithTag(FoundryVariantTags.toggle(1)).performScrollTo().performClick()
        onNodeWithContentDescription("Save as puzzle").performScrollTo().assertIsEnabled().performClick()
        onNodeWithTag(FoundryTags.VIEW_RUN).performScrollTo().performClick()
        assertEquals(listOf(FoundryUiEvent.ToggleVariant(1), FoundryUiEvent.SaveAsCase, FoundryUiEvent.OpenRunDetail), events)
    }

    @Test
    fun `a saved case offers Open saved case`() = runComposeUiTest {
        val events = foundry(FoundryPreviewData.finished.copy(savedCaseId = "foundry-merge-intervals-3f9a1c"))
        onNodeWithTag(FoundryTags.OPEN_CASE).performScrollTo().performClick()
        assertEquals(listOf<FoundryUiEvent>(FoundryUiEvent.OpenSavedCase), events)
    }

    @Test
    fun `a contract error is shown under the contract editor`() = runComposeUiTest {
        foundry(FoundryPreviewData.contractError)
        onNodeWithText("but the schema calls it 'intervals'", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `the Lab's Open Foundry button raises OpenFoundry`() = runComposeUiTest {
        val events = mutableListOf<LabUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                LabScreen(uiState = LabPreviewData.replayOnly, onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
            }
        }
        onNodeWithTag(LabTags.FOUNDRY).performScrollTo().assert(hasText("Open Puzzle Creator")).performClick()
        assertEquals(listOf<LabUiEvent>(LabUiEvent.OpenFoundry), events)
    }
}
