package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.components.distill.DistillPreviewMatrix
import dev.counterproof.app.presentation.components.distill.KillMatrixView
import dev.counterproof.app.presentation.components.rulings.RULING_EXPECTED_TAG
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchInspectorSlots
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.InspectorTab
import dev.counterproof.app.presentation.screens.distill.DistillPreviewData
import dev.counterproof.app.presentation.screens.distill.DistillScreen
import dev.counterproof.app.presentation.screens.distill.DistillUiEvent
import dev.counterproof.app.presentation.screens.distill.DistillUiState
import dev.counterproof.app.presentation.screens.rulings.RulingsContent
import dev.counterproof.app.presentation.screens.rulings.RulingsPreviewData
import dev.counterproof.app.presentation.screens.rulings.RulingsScreen
import dev.counterproof.app.presentation.screens.rulings.RulingsUiEvent
import dev.counterproof.app.presentation.screens.rulings.RulingsUiState
import dev.counterproof.app.presentation.screens.rulings.RulingsView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Rulings and Distill screens, the class list, the kill matrix and the Bench's Arbitrate wiring, headlessly. */
@OptIn(ExperimentalTestApi::class)
class RulingsAndDistillUiTest {
    private fun ComposeUiTest.rulings(state: RulingsUiState, windowClass: AppWindowClass): MutableList<RulingsUiEvent> {
        val events = mutableListOf<RulingsUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                RulingsScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        waitForIdle()
        return events
    }

    private fun ComposeUiTest.distill(state: DistillUiState, windowClass: AppWindowClass): MutableList<DistillUiEvent> {
        val events = mutableListOf<DistillUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                DistillScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        waitForIdle()
        return events
    }

    @Test
    fun `compact rulings show the fuzz strip and the deck, and switch to the class list`() = runComposeUiTest {
        val events = rulings(RulingsPreviewData.touching, AppWindowClass.Compact)

        onNodeWithContentDescription("Fuzz status")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Fuzzing · 12,480 executions · 4,160/s · coverage 312 · 3 open"))
        onNodeWithContentDescription("Ruling deck").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "3 open classes"))
        onNodeWithContentDescription("Ruling card").assertIsDisplayed()
        onNodeWithText("Pause comparing (F)").performClick()
        onNodeWithText("Mismatches (4)").performClick()
        onRoot().performKeyInput { pressKey(Key.F) }

        assertEquals(listOf(RulingsUiEvent.ToggleFuzz, RulingsUiEvent.ViewSelected(RulingsView.Classes), RulingsUiEvent.ToggleFuzz), events)
    }

    @Test
    fun `the class list opens an open class and leaves ruled ones alone`() = runComposeUiTest {
        val events = rulings(RulingsPreviewData.touching.copy(view = RulingsView.Classes), AppWindowClass.Compact)

        onNodeWithContentDescription("Class list").assertIsDisplayed()
        onNodeWithContentDescription("Class 3").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Open"))
        onNodeWithContentDescription("Class 1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Ruled · Kept block 1"))
        onNodeWithContentDescription("Class 5").performClick()
        onNodeWithContentDescription("Class 1").performClick()

        assertEquals(listOf<RulingsUiEvent>(RulingsUiEvent.OpenClass(5)), events)
    }

    @Test
    fun `expanded rulings put the deck beside the class list with the lanes, and a button decides`() = runComposeUiTest {
        val events = rulings(RulingsPreviewData.touching, AppWindowClass.Expanded)

        onNodeWithContentDescription("Ruling card").assertIsDisplayed()
        onNodeWithContentDescription("Class list").assertIsDisplayed()
        onNodeWithText("Still in").assertIsDisplayed()
        onNodeWithText("Mismatches (4)").assertIsDisplayed()
        onNodeWithText("Keep 1 (A)").performClick()
        waitForIdle()

        assertEquals(listOf<RulingsUiEvent>(RulingsUiEvent.Decide(3, ArbitrateDecision.Block(0))), events)
    }

    @Test
    fun `a complete arbitration shows the survivors, the revealed truth, distill and reset`() = runComposeUiTest {
        val events = rulings(RulingsPreviewData.complete, AppWindowClass.Expanded)

        onNodeWithContentDescription("Arbitration complete").assertIsDisplayed()
        onNodeWithText("Known answer: L0, L1 correct", useUnmergedTree = true).assertExists()
        onNodeWithText("2 of 2 votes matched the known answer", useUnmergedTree = true).assertExists()
        onNodeWithContentDescription("Class 1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Ruled · Kept block 1 · Matched the known answer"))
        onNode(hasText("Export Tests") and hasAnyAncestor(hasContentDescription("Arbitration complete"))).performClick()
        onNodeWithText("Reset").performClick()

        assertEquals(listOf(RulingsUiEvent.Distill, RulingsUiEvent.ResetArbitration), events)
    }

    @Test
    fun `the inline distill copies, saves and closes`() = runComposeUiTest {
        val events = rulings(RulingsPreviewData.distilled, AppWindowClass.Compact)

        onNodeWithContentDescription("Kill matrix").assertIsDisplayed()
        onNodeWithText("Copy").performClick()
        onNodeWithText("Save .kt").performClick()
        onNodeWithText("Close").performClick()

        assertEquals(listOf(RulingsUiEvent.CopySuite, RulingsUiEvent.SaveSuite, RulingsUiEvent.CloseDistill), events)
    }

    @Test
    fun `the kill matrix describes its picks`() = runComposeUiTest {
        val matrix = DistillPreviewMatrix.merge
        setContent { AppTheme(isDarkMode = true) { Column { KillMatrixView(matrix, reduceMotion = true) } } }

        assertEquals("4 of 6 tests selected · 9 of 9 obligations covered · 0 uncoverable", matrix.stateText)
        onNodeWithContentDescription("Kill matrix").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, matrix.stateText))
        assertTrue(onAllNodesWithTextCount("Showing") == 0, "nothing is cut off")
        onNodeWithText("Replay").performClick()
        waitForIdle()
    }

    @Test
    fun `the kill matrix draws at most 40 by 60 cells and counts the rest`() = runComposeUiTest {
        val matrix = DistillPreviewMatrix.large
        setContent { AppTheme(isDarkMode = true) { Column { KillMatrixView(matrix, reduceMotion = false) } } }

        onNodeWithText("Showing 40 of 55 tests and 60 of 80 checks").assertIsDisplayed()
        onNodeWithContentDescription("Kill matrix").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, matrix.stateText))
    }

    @Test
    fun `distill copies and saves, and a stored suite offers re-distill`() = runComposeUiTest {
        val events = distill(DistillPreviewData.stored.copy(reduceMotion = true), AppWindowClass.Compact)

        onNodeWithText("4 tests from 6 candidates · 9 checks · 0 not coverable").assertIsDisplayed()
        onNodeWithText("Copy").performClick()
        onNodeWithText("Save .kt").performClick()
        onNodeWithText("Export again").performClick()
        onNodeWithContentDescription("Kotlin test source").performScrollTo().assertIsDisplayed()

        assertEquals(listOf(DistillUiEvent.Copy, DistillUiEvent.SaveFile, DistillUiEvent.Redistill), events)
    }

    @Test
    fun `expanded distill puts the matrix beside the source`() = runComposeUiTest {
        distill(DistillPreviewData.merge.copy(reduceMotion = true), AppWindowClass.Expanded)

        onNodeWithContentDescription("Kill matrix").assertIsDisplayed()
        onNodeWithContentDescription("Kotlin test source").assertIsDisplayed()
        onNodeWithText("Export again").assertDoesNotExist()
    }

    @Test
    fun `an arbitrate bench offers open rulings and the F key, and leaves S and D to the expanded deck`() = runComposeUiTest {
        val arbitrate = BenchPreviewData.split.copy(case = BenchPreviewData.split.case!!.copy(claim = ClaimKind.ARBITRATE))
        var state: BenchUiState by mutableStateOf(arbitrate)
        var windowClass by mutableStateOf(AppWindowClass.Compact)
        val events = mutableListOf<BenchUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                BenchScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        waitForIdle()

        onNodeWithText("Open Vote").performClick()
        onRoot().performKeyInput { pressKey(Key.F) }
        assertEquals(listOf(BenchUiEvent.OpenRulings(AppWindowClass.Compact), BenchUiEvent.ToggleFuzz(AppWindowClass.Compact)), events)

        events.clear()
        state = arbitrate.copy(inspector = InspectorTab.Rulings)
        windowClass = AppWindowClass.Expanded
        waitForIdle()
        onRoot().performKeyInput { pressKey(Key.S) }
        onRoot().performKeyInput { pressKey(Key.D) }
        assertTrue(events.none { it is BenchUiEvent.SealPressed || it is BenchUiEvent.TraceJumpToSplit }, "S and D belong to the deck: $events")
    }

    /**
     * Audit of Epic 8: the Bench key map runs in the preview pass, before the focused field. Typing an expected output in
     * the Expanded Inspector must not run, reduce, seal, fuzz, toggle lanes or rule.
     */
    @Test
    fun `typing an expected output in the expanded inspector fires no bench shortcut and no ruling`() = runComposeUiTest {
        val arbitrate = BenchPreviewData.split.copy(case = BenchPreviewData.split.case!!.copy(claim = ClaimKind.ARBITRATE), inspector = InspectorTab.Rulings)
        val events = mutableListOf<BenchUiEvent>()
        val rulingEvents = mutableListOf<RulingsUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                BenchScreen(
                    uiState = arbitrate,
                    onUiEvent = { events += it },
                    windowClass = AppWindowClass.Expanded,
                    inspectorSlots = BenchInspectorSlots(
                        rulings = { RulingsContent(RulingsPreviewData.touching, { rulingEvents += it }, AppWindowClass.Compact, fuzzKey = false) },
                    ),
                )
            }
        }
        waitForIdle()

        // Semantics actions: the narrow Inspector may lay the buttons out below the test window.
        onNodeWithText("Neither, expected…").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        onNodeWithTag(RULING_EXPECTED_TAG).requestFocus()
        waitForIdle()
        onNodeWithTag(RULING_EXPECTED_TAG).assertIsFocused()
        onNodeWithTag(RULING_EXPECTED_TAG).performKeyInput {
            for (key in listOf(Key.R, Key.F, Key.Spacebar, Key.One, Key.S, Key.D, Key.A, Key.W, Key.J, Key.B, Key.X)) pressKey(key)
        }
        waitForIdle()

        assertEquals(emptyList(), events, "no Bench shortcut while typing")
        assertTrue(rulingEvents.none { it is RulingsUiEvent.Decide }, "no ruling while typing: $rulingEvents")
    }

    private fun ComposeUiTest.onAllNodesWithTextCount(prefix: String): Int = onAllNodes(hasText(prefix, substring = true)).fetchSemanticsNodes().size
}
