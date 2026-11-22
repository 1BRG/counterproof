package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.presentation.components.bench.GaugeOrientation
import dev.counterproof.app.presentation.components.bench.ProximityGauge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Gauge's semantics are its test surface: progress for the proximity, state description for the gate caption. */
@OptIn(ExperimentalTestApi::class)
class ProximityGaugeUiTest {
    private val gauge = hasContentDescription("Eval Bar")

    private fun progress(value: Float) = SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(value, 0f..1f))

    private fun state(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test
    fun `progress semantics carry the proximity and the state the gate caption`() = runComposeUiTest {
        setContent {
            AppTheme(isDarkMode = true) {
                ProximityGauge({ 0.88f }, 1, 2, "a[i] == a[i - 1]", TargetKind.Authored, split = false, coarse = false, onRevealGate = null, gateLine = 5)
            }
        }

        onNode(gauge).assertIsDisplayed()
            .assert(progress(0.88f))
            .assert(state("Condition 2 of 2 · line 5 · a[i] == a[i - 1]"))
        onNodeWithText("Condition 2 of 2 · line 5 · a[i] == a[i - 1]").assertIsDisplayed()
    }

    @Test
    fun `a sealed gate reads hidden and offers a reveal`() = runComposeUiTest {
        var reveals = 0
        setContent {
            AppTheme(isDarkMode = true) {
                ProximityGauge({ 0.5f }, 0, 3, null, TargetKind.Authored, split = false, coarse = false, onRevealGate = { reveals++ })
            }
        }

        onNode(gauge).assert(state("Condition 1 of 3 · hidden")).assert(progress(0.5f))
        onNodeWithText("Reveal").performClick()

        assertEquals(1, reveals)
    }

    @Test
    fun `a split reads as a split at full proximity`() = runComposeUiTest {
        setContent {
            AppTheme(isDarkMode = true) {
                ProximityGauge({ 1f }, 2, 2, "a[i] == a[i - 1]", TargetKind.Authored, split = true, coarse = false, onRevealGate = {})
            }
        }

        onNode(gauge).assert(progress(1f)).assert(state("Bug Found · the outputs differ"))
        onNodeWithText("Reveal").assertDoesNotExist()
    }

    @Test
    fun `an invalid probe shows distance to validity with the failing rule`() = runComposeUiTest {
        setContent {
            AppTheme(isDarkMode = true) {
                ProximityGauge({ 0.25f }, 0, 1, "values must be within -1000..1000", TargetKind.Contract, split = false, coarse = true, onRevealGate = null)
            }
        }

        onNode(gauge).assert(progress(0.25f)).assert(state("Invalid input · values must be within -1000..1000"))
        onNodeWithText("coarse").assertIsDisplayed()
    }

    @Test
    fun `a new reading updates the semantics without a new composable`() = runComposeUiTest {
        var proximity by mutableFloatStateOf(0.2f)
        setContent {
            AppTheme(isDarkMode = true) {
                ProximityGauge({ proximity }, 0, 2, "x > 0", TargetKind.Frontier, split = false, coarse = false, onRevealGate = null, reduceMotion = true)
            }
        }
        onNode(gauge).assert(progress(0.2f))

        proximity = 0.7f
        waitForIdle()

        onNode(gauge).assert(progress(0.7f))
    }

    @Test
    fun `the vertical rail keeps the same semantics, stays slim and fills its height`() = runComposeUiTest {
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.height(400.dp)) {
                    ProximityGauge(
                        { 0.88f }, 1, 2, "a[i] == a[i - 1]", TargetKind.Authored, split = false, coarse = false, onRevealGate = {},
                        gateLine = 5, orientation = GaugeOrientation.Vertical,
                    )
                }
            }
        }

        val rail = onNode(gauge).assertIsDisplayed()
            .assert(progress(0.88f))
            .assert(state("Condition 2 of 2 · line 5 · a[i] == a[i - 1]"))
            .getUnclippedBoundsInRoot()
        assertTrue(rail.width <= 24.dp, "the rail is slim (${rail.width})")
        assertTrue(rail.height >= 300.dp, "the rail fills its parent's height (${rail.height})")
        onNodeWithText("88%").assertIsDisplayed()
        // The vertical rail leaves the reveal to the Hint button.
        onNodeWithText("Reveal").assertDoesNotExist()
    }
}
