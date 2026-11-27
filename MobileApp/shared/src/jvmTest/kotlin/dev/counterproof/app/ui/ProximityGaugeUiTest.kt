package dev.counterproof.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.presentation.components.bench.ProximityGauge
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Gauge's semantics are its test surface: progress for the proximity, state description for the gate caption. */
@OptIn(ExperimentalTestApi::class)
class ProximityGaugeUiTest {
    private val gauge = hasContentDescription("Closeness")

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
            .assert(state("Checkpoint 2 of 2 · line 5 · a[i] == a[i - 1]"))
        onNodeWithText("Checkpoint 2 of 2 · line 5 · a[i] == a[i - 1]").assertIsDisplayed()
    }

    @Test
    fun `a sealed gate reads hidden and offers a reveal`() = runComposeUiTest {
        var reveals = 0
        setContent {
            AppTheme(isDarkMode = true) {
                ProximityGauge({ 0.5f }, 0, 3, null, TargetKind.Authored, split = false, coarse = false, onRevealGate = { reveals++ })
            }
        }

        onNode(gauge).assert(state("Checkpoint 1 of 3 · hidden")).assert(progress(0.5f))
        onNodeWithText("Hint").performClick()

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
        onNodeWithText("Hint").assertDoesNotExist()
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
}
