package dev.counterproof.app.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.presentation.components.studio.PrimaryCtaKey
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchInspectorSlots
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import dev.counterproof.app.presentation.screens.bench.InspectorTab
import dev.counterproof.app.presentation.screens.bench.SOLVE_CTA_TAG
import dev.counterproof.app.presentation.screens.bout.BoutPreviewData
import dev.counterproof.app.presentation.screens.bout.BoutScreen
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test

/**
 * North Star Phase 5: one warm-white primary CTA per viewport. The Solve dock's CTA demotes to a tonal pill when a
 * settled match shows `Done`, or the Desktop drawer shows Results (`Next Puzzle`) or Proof (`Save .cproof File`).
 */
@OptIn(ExperimentalTestApi::class)
class SingleCtaUiTest {
    private val isPrimary = SemanticsMatcher.keyIsDefined(PrimaryCtaKey)

    private fun ComposeUiTest.assertSinglePrimary(text: String) {
        onAllNodes(isPrimary).assertCountEquals(1)
        onNode(isPrimary).assert(hasText(text))
    }

    private fun ComposeUiTest.assertDockDemoted() {
        onAllNodesWithTag(SOLVE_CTA_TAG).assertCountEquals(1)
        onNodeWithTag(SOLVE_CTA_TAG).assert(!isPrimary)
    }

    @Test
    fun `a live match keeps the solve dock run as its single primary`() = runComposeUiTest {
        setContent { CounterproofPreviewTheme { BoutScreen(uiState = BoutPreviewData.live, onUiEvent = {}, windowClass = AppWindowClass.Compact) } }

        assertSinglePrimary("Run")
    }

    @Test
    fun `a settled match on phone leaves done as the single primary`() = runComposeUiTest {
        setContent { CounterproofPreviewTheme { BoutScreen(uiState = BoutPreviewData.won, onUiEvent = {}, windowClass = AppWindowClass.Compact) } }

        assertSinglePrimary("Done")
        assertDockDemoted()
    }

    @Test
    fun `a settled match on desktop leaves done as the single primary`() = runComposeUiTest {
        setContent { CounterproofPreviewTheme { BoutScreen(uiState = BoutPreviewData.lost, onUiEvent = {}, windowClass = AppWindowClass.Expanded) } }

        assertSinglePrimary("Done")
        assertDockDemoted()
    }

    private fun ComposeUiTest.desktopSolve(state: BenchUiState) {
        val slots = BenchInspectorSlots(
            debrief = { PrimaryPillButton("Next Puzzle", onClick = {}) },
            capsule = { PrimaryPillButton("Save .cproof File", onClick = {}) },
        )
        setContent {
            CounterproofPreviewTheme {
                BenchScreen(uiState = state, onUiEvent = {}, windowClass = AppWindowClass.Expanded, inspectorSlots = slots)
            }
        }
    }

    @Test
    fun `the desktop drawer on results leaves next puzzle as the single primary`() = runComposeUiTest {
        desktopSolve(BenchPreviewData.split.copy(lastSessionId = "s1", inspector = InspectorTab.Debrief))

        assertSinglePrimary("Next Puzzle")
        assertDockDemoted()
    }

    @Test
    fun `the desktop drawer on proof leaves save cproof file as the single primary`() = runComposeUiTest {
        desktopSolve(BenchPreviewData.split.copy(lastSessionId = "s1", lastCapsuleId = "c1", inspector = InspectorTab.Capsule))

        assertSinglePrimary("Save .cproof File")
        assertDockDemoted()
    }

    @Test
    fun `the desktop drawer on trace keeps the solve cta primary`() = runComposeUiTest {
        desktopSolve(BenchPreviewData.split.copy(lastSessionId = "s1", inspector = InspectorTab.Trace))

        assertSinglePrimary("Save Proof")
    }
}
