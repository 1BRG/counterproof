package dev.counterproof.app.example

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.screens.bench.BenchScreen
import dev.counterproof.app.presentation.screens.bench.BenchUiEvent
import dev.counterproof.app.presentation.screens.bench.BenchUiState
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Template for verifying a REAL app screen headlessly — copy this shape for new screens
 * (Epic 5 turns it into `BenchScreenUiTest`).
 *
 * How it works: every screen has a **pure overload** taking `uiState` + `onUiEvent` instead of a
 * ViewModel, so a test can render it with no Koin, no ViewModel and no device. Queries go through
 * Compose's semantics tree (the same data a screen reader uses), so `onNodeWithText("Close case")`
 * matches real rendered text rather than a pixel guess.
 *
 * Run: `./gradlew :shared:jvmTest` — part of the PR gate.
 *
 * This covers behaviour. For *visual* checks (layout, spacing, theming) add a `@Preview` — it is
 * snapshotted automatically by `PreviewScreenshotTest`.
 */
@OptIn(ExperimentalTestApi::class)
class SampleComposeUiTest {
    @Test
    fun `empty bench shows the no-case state`() = runComposeUiTest {
        setContent {
            AppTheme {
                BenchScreen(uiState = BenchUiState(), onUiEvent = {})
            }
        }

        onNodeWithText("No case open").assertIsDisplayed()
    }

    @Test
    fun `clicking close case emits OnCloseCase`() = runComposeUiTest {
        val events = mutableListOf<BenchUiEvent>()

        setContent {
            AppTheme {
                BenchScreen(uiState = BenchUiState(openCaseId = "R01"), onUiEvent = { events += it })
            }
        }

        onNodeWithText("Case R01").assertIsDisplayed()
        onNodeWithText("Close case").performClick()

        assertEquals(listOf<BenchUiEvent>(BenchUiEvent.OnCloseCase), events)
    }
}
