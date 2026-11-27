package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.counterproof.app.presentation.components.studio.SpecCard
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test

/** North Star Phase 5: long specs collapse to three lines behind `Show more`; short ones show no toggle at all. */
@OptIn(ExperimentalTestApi::class)
class SpecCardUiTest {
    @Test
    fun `a short spec shows no toggle`() = runComposeUiTest {
        setContent { CounterproofPreviewTheme { Box(Modifier.width(360.dp)) { SpecCard("Return true if the graph is a tree.", compact = true) } } }

        onNodeWithText("Return true if the graph is a tree.").assertIsDisplayed()
        onNodeWithText("Show more").assertDoesNotExist()
    }

    @Test
    fun `a long spec collapses behind show more and expands to show less`() = runComposeUiTest {
        val long = List(8) { "Sentence ${it + 1} of a long multi-paragraph puzzle statement that wraps across lines." }.joinToString(" ")
        setContent { CounterproofPreviewTheme { Box(Modifier.width(360.dp)) { SpecCard(long, compact = true) } } }

        onNodeWithText("Show more").assertIsDisplayed().performClick()
        onNodeWithText("Show less").assertIsDisplayed().performClick()
        onNodeWithText("Show more").assertIsDisplayed()
    }
}
