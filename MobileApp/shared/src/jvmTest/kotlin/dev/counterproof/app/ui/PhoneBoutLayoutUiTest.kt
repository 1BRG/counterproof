package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.ClosenessStrip
import dev.counterproof.app.presentation.screens.bench.INPUT_STAGE_TAG
import dev.counterproof.app.presentation.screens.bench.SOLVE_CTA_TAG
import dev.counterproof.app.presentation.screens.bench.closenessPercent
import dev.counterproof.app.presentation.screens.bout.BoutPreviewData
import dev.counterproof.app.presentation.screens.bout.BoutScreen
import dev.counterproof.app.presentation.screens.bout.BoutUiEvent
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The phone (360 × 640) invalid-input closeness row and the Stress Test match layout. */
@OptIn(ExperimentalTestApi::class)
class PhoneBoutLayoutUiTest {
    @Test
    fun `a long invalid-input reason wraps in full and hides the stale percent on a 360 by 640 phone`() = runComposeUiTest {
        val reason = "weights and values must have the same length"
        val state = BenchPreviewData.gauge.copy(contractMessage = reason)
        setContent {
            CounterproofPreviewTheme {
                Box(Modifier.width(360.dp).height(640.dp)) {
                    ClosenessStrip(state, detailed = false, showOutputs = true)
                }
            }
        }

        val text = "Invalid input · $reason"
        val node = onNodeWithText(text).assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        assertFalse(layout.hasVisualOverflow, "the reason is never cut off")
        assertFalse(layout.isLineEllipsized(layout.lineCount - 1), "the reason is never ellipsized")
        assertEquals(text, layout.layoutInput.text.text)
        onNodeWithText("${state.closenessPercent}%").assertDoesNotExist()
    }

    @Test
    fun `a stress test match on a 360 by 640 phone runs from the dock and keeps the input stage usable`() = runComposeUiTest {
        val bench = BenchPreviewData.gauge.copy(case = BenchPreviewData.gauge.case!!.copy(claim = ClaimKind.STRESS))
        val events = mutableListOf<BoutUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                Box(Modifier.width(360.dp).height(640.dp)) {
                    BoutScreen(uiState = BoutPreviewData.live.copy(bench = bench), onUiEvent = { events += it }, windowClass = AppWindowClass.Compact)
                }
            }
        }

        // The match's dock always runs the input: a Stress Test never points at the Benchmark mid-match.
        onNodeWithText("Open Benchmark").assertDoesNotExist()
        val cta = onNodeWithTag(SOLVE_CTA_TAG).assertIsDisplayed().assert(hasText("Run"))
        assertTrue(cta.getUnclippedBoundsInRoot().bottom <= 640.dp, "the dock is pinned inside the window")
        cta.performClick()
        assertTrue(events.any { it == BoutUiEvent.Bench(BenchUiEvent.RunPressed) })

        // The slim opponent bar sits above the input stage, which keeps a usable height.
        val opponent = onNodeWithContentDescription("Opponent").assertIsDisplayed().getUnclippedBoundsInRoot()
        val stage = onNodeWithTag(INPUT_STAGE_TAG).getUnclippedBoundsInRoot()
        assertTrue(opponent.height <= 48.dp, "the opponent bar is one slim row (${opponent.height})")
        assertTrue(opponent.bottom <= stage.top, "the opponent bar never overlaps the input stage")
        assertTrue(stage.height >= 180.dp, "the input stage keeps a usable height (${stage.height})")
    }
}
