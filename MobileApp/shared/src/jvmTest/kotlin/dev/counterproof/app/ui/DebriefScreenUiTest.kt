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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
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
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The pure Debrief overload from [DebriefPreviewData], and the Bench's Debrief and Seal wiring, rendered headlessly. */
@OptIn(ExperimentalTestApi::class)
class DebriefScreenUiTest {
    private fun ComposeUiTest.debrief(state: DebriefUiState = DebriefPreviewData.concluded, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<DebriefUiEvent> {
        val events = mutableListOf<DebriefUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                DebriefScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun ComposeUiTest.bench(state: BenchUiState, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<BenchUiEvent> {
        val events = mutableListOf<BenchUiEvent>()
        setContent {
            CounterproofPreviewTheme {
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
    fun `results show the headline, stat pills, the counterexample and every try in plain words`() = runComposeUiTest {
        debrief()

        onNodeWithText("✓ Bug Found").assertIsDisplayed()
        onNodeWithText("Bug found in 4 tries").assertIsDisplayed()
        onNodeWithContentDescription("Rating change").assertIsDisplayed()
        onNodeWithText("Rating 1500 → 1562").assertIsDisplayed()
        onNodeWithText("+62").assertIsDisplayed()
        onNodeWithText("Provisional").assertIsDisplayed()
        onNodeWithText("83% efficiency").assertIsDisplayed()
        onNodeWithText("Par 6 tries").assertIsDisplayed()
        onNodeWithText("4 of 4 tries valid · par 6").assertIsDisplayed()
        onNodeWithContentDescription("Counterexample").performScrollTo().assertIsDisplayed()
        onNodeWithText("Matches optimal").assertIsDisplayed()
        onNodeWithText("2 elements · minimal").assertIsDisplayed()
        onNodeWithText("Puzzle difficulty 950 → 938").performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Try 4").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Counterexample"))
        onNodeWithContentDescription("Try 3")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Near Miss"))
        onNodeWithText("100% close · shrinkable by 78%").performScrollTo().assertIsDisplayed()
        // Never a bare `?` rating, never a raw enum grade.
        for (raw in listOf("1562?", "1500?", "NearMiss", "MinimalWitness")) {
            assertEquals(0, onAllNodesWithText(raw, substring = true).fetchSemanticsNodes().size, raw)
        }
    }

    @Test
    fun `one warm-white Next Puzzle over the earned tonal actions`() = runComposeUiTest {
        val events = debrief()

        onNodeWithText("Save Proof").performScrollTo().performClick()
        onNodeWithText("Open Trace").performScrollTo().performClick()
        onNodeWithText("Next Puzzle").performScrollTo().performClick()
        onNodeWithText("Export Tests").performScrollTo().assertIsEnabled().performClick()
        // No suggested bot: no race action.
        onNodeWithText("Race a Bot").assertDoesNotExist()

        assertEquals(listOf(DebriefUiEvent.Seal, DebriefUiEvent.OpenReplay, DebriefUiEvent.NextCase, DebriefUiEvent.Distill), events)
    }

    @Test
    fun `race a bot appears with a suggested bot and starts`() = runComposeUiTest {
        val events = debrief(DebriefPreviewData.concluded.copy(boutOpponentId = "gradient", boutOpponentName = "Gradient"))

        onNodeWithText("Race a Bot").performScrollTo().assertIsEnabled().performClick()

        assertEquals(listOf<DebriefUiEvent>(DebriefUiEvent.StartBout), events)
    }

    @Test
    fun `a compare and vote session lists its votes and shows matched answers only when revealed`() = runComposeUiTest {
        val rulings = listOf(
            DebriefRulingUi("r1", "[[0, 1], [1, 2]]", "0,1,2,4,5 | 3,6", "Kept block 1", guardTexts = listOf("Block 2 violates Idempotent"), struckLanes = listOf(3, 6)),
            DebriefRulingUi("r2", "[[0, 0]]", "0,1 | 2", "Both acceptable"),
        )
        var state by mutableStateOf(DebriefPreviewData.concluded.copy(claim = ClaimKind.ARBITRATE, rulings = rulings, caseClosed = false))
        setContent {
            CounterproofPreviewTheme {
                DebriefScreen(uiState = state, onUiEvent = {}, windowClass = AppWindowClass.Compact)
            }
        }

        onNodeWithText("VOTES (2)").performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Vote 1").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Kept block 1"))
        onNodeWithText("Kept block 1 · ruled out Option D, Option G", useUnmergedTree = true).assertExists()
        onNodeWithText("⚠ Block 2 violates Idempotent", useUnmergedTree = true).assertExists()
        onNodeWithText("Whether each vote matched the answer key shows once the puzzle is solved.").performScrollTo().assertIsDisplayed()

        state = state.copy(caseClosed = true, rulings = rulings.mapIndexed { i, r -> if (i == 0) r.copy(matchedTruth = true) else r })
        waitForIdle()
        onNodeWithContentDescription("Vote 1").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Kept block 1 · Matched the answer key"))
        onNodeWithContentDescription("Vote 2")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Both acceptable"))
    }

    @Test
    fun `a skipped session says rating is unchanged and offers no proof or trace`() = runComposeUiTest {
        debrief(DebriefPreviewData.abandoned)

        onNodeWithText("Session skipped").assertIsDisplayed()
        onNodeWithText("Session summary").assertIsDisplayed()
        onNodeWithText("Rating unchanged: no input was tried").assertIsDisplayed()
        onNodeWithText("No efficiency: the session ended without an input").assertIsDisplayed()
        onNodeWithText("Save Proof").assertDoesNotExist()
        onNodeWithText("Open Trace").assertDoesNotExist()
        onNodeWithText("Next Puzzle").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `the expanded results put the summary beside the tries`() = runComposeUiTest {
        debrief(windowClass = AppWindowClass.Expanded)

        onNodeWithText("Rating 1500 → 1562").assertIsDisplayed()
        onNodeWithText("TRIES").assertIsDisplayed()
        onNodeWithContentDescription("Try 1").assertIsDisplayed()
    }

    @Test
    fun `loading shows the loading line`() = runComposeUiTest {
        debrief(DebriefPreviewData.loading)
        onNodeWithText("Loading your results…").assertIsDisplayed()
    }

    @Test
    fun `the bench dock shows the concluded session and reopens its debrief`() = runComposeUiTest {
        val events = bench(concludedBench)

        // The concluded session's numbers sit beside "Bug found!" in the closeness status; the dock earns a tonal Results.
        onNodeWithText("Efficiency 83 · Rating 1500 → 1562 · Auditor", substring = true).assertIsDisplayed()
        onNodeWithText("Results").performClick()

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.OpenDebrief(AppWindowClass.Compact)), events)
    }

    @Test
    fun `seal is enabled with a stored witness, by button and by the S key`() = runComposeUiTest {
        val events = bench(BenchPreviewData.split)
        waitForIdle()

        onNodeWithText("Save Proof").assertIsEnabled().performClick()
        onRoot().performKeyInput { pressKey(Key.S) }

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
            CounterproofPreviewTheme {
                BenchScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Expanded)
            }
        }

        // Without live panels (no Koin in a pure test) the drawer's Results tab shows the session's summary.
        assertEquals(1, onAllNodesWithContentDescription("Results summary").fetchSemanticsNodes().size)

        state = concludedBench.copy(inspector = InspectorTab.Capsule)
        waitForIdle()
        onNodeWithContentDescription("Proof pending").assertIsDisplayed()
        onNodeWithText("Import a proof card").performClick()
        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.ImportCapsule), events)
    }
}
