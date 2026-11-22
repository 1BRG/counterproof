package dev.counterproof.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.DebriefSummaryUi
import dev.counterproof.app.presentation.screens.bench.InspectorTab
import dev.counterproof.app.presentation.screens.debrief.DebriefPreviewData
import dev.counterproof.app.presentation.screens.debrief.DebriefRulingUi
import dev.counterproof.app.presentation.screens.debrief.DebriefScreen
import dev.counterproof.app.presentation.screens.debrief.DebriefUiEvent
import dev.counterproof.app.presentation.screens.debrief.DebriefUiState
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pure Debrief overload from [DebriefPreviewData], and the Bench's Debrief and Seal wiring, rendered headlessly. */
@OptIn(ExperimentalTestApi::class)
class DebriefScreenUiTest {
    private fun ComposeUiTest.debrief(state: DebriefUiState = DebriefPreviewData.concluded, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<DebriefUiEvent> {
        val events = mutableListOf<DebriefUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                DebriefScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun ComposeUiTest.bench(state: BenchUiState, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<BenchUiEvent> {
        val events = mutableListOf<BenchUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                BenchScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private val concludedBench = BenchPreviewData.split.copy(
        lastSessionId = "s1",
        debrief = DebriefSummaryUi("s1", efficiency = 83, ratingBefore = 1500, ratingAfter = 1562, band = "Auditor"),
    )

    @Test
    fun `the debrief shows every grade, efficiency and the rigor change`() = runComposeUiTest {
        debrief()

        onNodeWithContentDescription("Rigor change").assertIsDisplayed()
        onNodeWithText("Your Rating 1500? → 1562?").assertIsDisplayed()
        onNodeWithText("+62 · Auditor").assertIsDisplayed()
        onNodeWithText("Efficiency 83").assertIsDisplayed()
        onNodeWithText("4 of 4 moves valid · par 6").assertIsDisplayed()
        onNodeWithText("Your counterexample [0, 0] · 2 elements · minimal").assertIsDisplayed()
        onNodeWithText("As small as the smallest known counterexample").performScrollTo().assertIsDisplayed()
        onNodeWithText("Puzzle Rating 950 → 938").performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Probe 4").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Witness"))
        onNodeWithContentDescription("Probe 3")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "NearMiss"))
        onNodeWithText("100% · could shrink by 78%").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `seal, replay, next case and distill emit their events, bout needs an opponent`() = runComposeUiTest {
        val events = debrief()

        onNodeWithText("Share Proof").performScrollTo().performClick()
        onNodeWithText("Replay").performScrollTo().performClick()
        onNodeWithText("Next Puzzle").performScrollTo().performClick()
        onNodeWithText("Export Tests").performScrollTo().assertIsEnabled().performClick()
        onNodeWithText("Bot Match").performScrollTo().assertIsNotEnabled()

        assertEquals(listOf(DebriefUiEvent.Seal, DebriefUiEvent.OpenReplay, DebriefUiEvent.NextCase, DebriefUiEvent.Distill), events)
    }

    @Test
    fun `bout names the suggested prober and starts`() = runComposeUiTest {
        val events = debrief(DebriefPreviewData.concluded.copy(boutOpponentId = "gradient", boutOpponentName = "Gradient"))

        onNodeWithText("Bot Match vs Gradient").performScrollTo().assertIsEnabled().performClick()

        assertEquals(listOf<DebriefUiEvent>(DebriefUiEvent.StartBout), events)
    }

    @Test
    fun `an arbitrate debrief lists its rulings and shows matched truth only when revealed`() = runComposeUiTest {
        val rulings = listOf(
            DebriefRulingUi("r1", "[[0, 1], [1, 2]]", "0,1,2,4,5 | 3,6", "Kept block 1", guardTexts = listOf("Block 2 violates Idempotent"), struckLanes = listOf(3, 6)),
            DebriefRulingUi("r2", "[[0, 0]]", "0,1 | 2", "Both Valid"),
        )
        var state by mutableStateOf(DebriefPreviewData.concluded.copy(claim = ClaimKind.ARBITRATE, rulings = rulings, caseClosed = false))
        setContent {
            AppTheme(isDarkMode = true) {
                DebriefScreen(uiState = state, onUiEvent = {}, windowClass = AppWindowClass.Compact)
            }
        }

        onNodeWithText("Votes (2)").performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Ruling 1").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Kept block 1"))
        onNodeWithText("⚠ Block 2 violates Idempotent", useUnmergedTree = true).assertExists()
        onNodeWithText("Whether each vote matched the known answer shows once the puzzle is solved.").performScrollTo().assertIsDisplayed()

        state = state.copy(caseClosed = true, rulings = rulings.mapIndexed { i, r -> if (i == 0) r.copy(matchedTruth = true) else r })
        waitForIdle()
        onNodeWithContentDescription("Ruling 1").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Kept block 1 · Matched the known answer"))
        onNodeWithContentDescription("Ruling 2")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Both Valid"))
    }

    @Test
    fun `a session closed without probes says rigor is unchanged and cannot be sealed`() = runComposeUiTest {
        debrief(DebriefPreviewData.abandoned)

        onNodeWithText("Rating unchanged: no move was made").assertIsDisplayed()
        onNodeWithText("No Efficiency: the run ended without a move").assertIsDisplayed()
        onNodeWithText("Share Proof").performScrollTo().assertIsNotEnabled()
        onNodeWithText("Replay").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `the expanded debrief puts the summary beside the grades`() = runComposeUiTest {
        debrief(windowClass = AppWindowClass.Expanded)

        onNodeWithText("Your Rating 1500? → 1562?").assertIsDisplayed()
        onNodeWithText("Moves").assertIsDisplayed()
        onNodeWithContentDescription("Probe 1").assertIsDisplayed()
    }

    @Test
    fun `loading shows the loading line`() = runComposeUiTest {
        debrief(DebriefPreviewData.loading)
        onNodeWithText("Loading the review…").assertIsDisplayed()
    }

    @Test
    fun `the bench dock shows the concluded session and reopens its debrief`() = runComposeUiTest {
        val events = bench(concludedBench)

        // Once the run is concluded the dock's one filled CTA becomes Run Review.
        onNodeWithText("Run Input").assertDoesNotExist()
        onNodeWithText("Run Review").assertIsEnabled().performClick()

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.OpenDebrief(AppWindowClass.Compact)), events)
    }

    @Test
    fun `seal is enabled with a stored witness, by button and by the S key`() = runComposeUiTest {
        val events = bench(BenchPreviewData.split)
        waitForIdle()

        onRoot().performKeyInput { pressKey(Key.S) }
        // On a phone Share Proof lives in the overflow menu.
        onNodeWithContentDescription("More actions").performClick()
        onNodeWithText("Share Proof").assertIsEnabled().performClick()

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.SealPressed(AppWindowClass.Compact), BenchUiEvent.SealPressed(AppWindowClass.Compact)), events)
    }

    @Test
    fun `ctrl+o asks to import a capsule`() = runComposeUiTest {
        val events = bench(BenchPreviewData.split, AppWindowClass.Expanded)
        waitForIdle()

        onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.O) } }

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.ImportCapsule), events)
    }

    @Test
    fun `the expanded inspector shows the debrief and capsule tabs`() = runComposeUiTest {
        var state by mutableStateOf(concludedBench.copy(inspector = InspectorTab.Debrief))
        val events = mutableListOf<BenchUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                BenchScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Expanded)
            }
        }

        // Without live panels (no Koin in a pure test) the Review tab shows the session's summary.
        assertEquals(1, onAllNodesWithContentDescription("Debrief summary").fetchSemanticsNodes().size)

        state = concludedBench.copy(inspector = InspectorTab.Capsule)
        waitForIdle()
        onNodeWithContentDescription("Capsule pending").assertIsDisplayed()
        onNodeWithText("Import a Proof Card").performClick()
        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.ImportCapsule), events)
    }
}
