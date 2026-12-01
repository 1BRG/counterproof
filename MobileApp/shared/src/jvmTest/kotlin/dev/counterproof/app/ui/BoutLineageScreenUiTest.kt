package dev.counterproof.app.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.LaneUi
import dev.counterproof.app.presentation.screens.bout.BoutPreviewData
import dev.counterproof.app.presentation.screens.bout.BoutScreen
import dev.counterproof.app.presentation.screens.bout.BoutUiEvent
import dev.counterproof.app.presentation.screens.bout.BoutUiState
import dev.counterproof.app.presentation.screens.lineage.LineagePreviewData
import dev.counterproof.app.presentation.screens.lineage.LineageScreen
import dev.counterproof.app.presentation.screens.lineage.LineageUiEvent
import dev.counterproof.app.presentation.screens.lineage.LineageUiState
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure Bout and Lineage overloads and the Bench's Lineage dock row, rendered headlessly. */
@OptIn(ExperimentalTestApi::class)
class BoutLineageScreenUiTest {
    private fun ComposeUiTest.bout(state: BoutUiState, windowClass: AppWindowClass = AppWindowClass.Compact): MutableList<BoutUiEvent> {
        val events = mutableListOf<BoutUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                BoutScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        return events
    }

    private fun ComposeUiTest.lineage(state: LineageUiState): MutableList<LineageUiEvent> {
        val events = mutableListOf<LineageUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                LineageScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
            }
        }
        return events
    }

    private fun ComposeUiTest.bench(state: BenchUiState): MutableList<BenchUiEvent> {
        val events = mutableListOf<BenchUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                BenchScreen(uiState = state, onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
            }
        }
        return events
    }

    @Test
    fun `a live match on phone folds the opponent into one bar and keeps the latest move in its spoken state`() = runComposeUiTest {
        val events = bout(BoutPreviewData.live)

        onNodeWithContentDescription("Opponent").assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                "Gradient waiting for your move · Turn 3 · 2 tries · best 72% · Latest move: climb a[1] +1 · Your turn: press Run to answer",
            ),
        )
        onNodeWithText("Turn 3 · 2 tries").assertIsDisplayed()
        onNodeWithText("Latest move: climb a[1] +1 · Your turn: press Run to answer").assertDoesNotExist()
        onNodeWithContentDescription("Opponent proximity").assertIsDisplayed()
        onNodeWithText("Forfeit").performClick()

        assertEquals(listOf<BoutUiEvent>(BoutUiEvent.Forfeit), events)
    }

    @Test
    fun `a live match shows the turn-based opponent strip over the bench and forfeits`() = runComposeUiTest {
        val events = bout(BoutPreviewData.live, AppWindowClass.Medium)

        onNodeWithContentDescription("Opponent")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Gradient waiting for your move · Turn 3 · 2 tries · best 72%"))
        onNodeWithText("Gradient").assertIsDisplayed()
        onNodeWithText("1500").assertIsDisplayed()
        onNodeWithText("Turn 3 · 2 tries").assertIsDisplayed()
        onNodeWithText("Latest move: climb a[1] +1 · Your turn: press Run to answer").assertIsDisplayed()
        onNodeWithContentDescription("Opponent proximity").assertIsDisplayed()
        onNodeWithText("Forfeit").performClick()
        // The person's Bench still works underneath: a Run is a wrapped Bench event.
        onNodeWithText("Run").performClick()

        assertEquals(BoutUiEvent.Forfeit, events.first())
        assertTrue(events.any { it == BoutUiEvent.Bench(BenchUiEvent.RunPressed) })
    }

    @Test
    fun `a settled match shows the result card with view results and done`() = runComposeUiTest {
        val events = bout(BoutPreviewData.won)

        onNodeWithContentDescription("Match result")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "You won in 4 tries · You 4 tries · Gradient 3 tries · Rating 1500 → 1611"))
        onNodeWithText("Forfeit").assertDoesNotExist()
        onNodeWithText("View Results").performClick()
        onNodeWithText("Done").performClick()

        assertEquals(listOf(BoutUiEvent.OpenDebrief, BoutUiEvent.Back), events)
    }

    @Test
    fun `a lost bout on expanded names the prober and has no debrief without a session`() = runComposeUiTest {
        bout(BoutPreviewData.lost.copy(sessionId = null), AppWindowClass.Expanded)

        onNodeWithText("Gradient won in 2 tries").assertIsDisplayed()
        // The Inspector has a "Results" tab too: the result's button is the one with the Button role.
        onNode(hasText("View Results") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertIsNotEnabled()
    }

    @Test
    fun `the lineage ladder shows each pair and selecting one emits its index`() = runComposeUiTest {
        val events = lineage(LineagePreviewData.ladder)

        onNodeWithContentDescription("Lineage progress").assertIsDisplayed()
        onNodeWithText("1 of 2 pairs separated").assertIsDisplayed()
        onNodeWithText("Find input").assertExists()
        onNodeWithText("✓ Separated").assertExists()
        onNodeWithContentDescription("Pair 1")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "S1 zero seed → S2 prefix only · Told apart by [-1]"))
        onNodeWithContentDescription("Pair 2").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "S2 prefix only → S3 Kadane · Not told apart yet · In Solve"))
            .performClick()

        assertEquals(listOf<LineageUiEvent>(LineageUiEvent.PairSelected(1)), events)
    }

    @Test
    fun `a lineage case on the bench offers open lineage with its focused pair`() = runComposeUiTest {
        val lanes = listOf("S1 zero seed", "S2 prefix only", "S3 Kadane").mapIndexed { i, label ->
            LaneUi(i, label, LaneRole.REVISION, sealed = false, visible = i > 0)
        }
        val state = BenchPreviewData.gauge.copy(
            case = BenchPreviewData.gauge.case!!.copy(claim = ClaimKind.LINEAGE),
            lanes = lanes,
            selectedLane = 1,
            lineagePair = 1,
        )
        val events = bench(state)

        onNodeWithContentDescription("Version History")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Pair S2 prefix only → S3 Kadane"))
        // The version ladder is one tap away in the ⋯ menu (and from the pair strip itself).
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("View Version Ladder").performClick()

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.OpenLineage), events)
    }
}
