package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.presentation.components.guide.GuideActions
import dev.counterproof.app.presentation.components.guide.GuideTab
import dev.counterproof.app.presentation.components.guide.GuideTags
import dev.counterproof.app.presentation.components.guide.LocalGuideActions
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalPhoneSettingsAction
import dev.counterproof.app.presentation.navigation.NavChromeTags
import dev.counterproof.app.presentation.screens.docket.DocketPreviewData
import dev.counterproof.app.presentation.screens.docket.DocketScreen
import dev.counterproof.app.presentation.screens.lab.LabPreviewData
import dev.counterproof.app.presentation.screens.lab.LabScreen
import dev.counterproof.app.presentation.screens.ledger.LedgerPreviewData
import dev.counterproof.app.presentation.screens.ledger.LedgerScreen
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The page `?` buttons on Puzzles, Progress and AI Lab: each opens the How It Works guide on its own tab. */
@OptIn(ExperimentalTestApi::class)
class TourAndGuideUiTest {

    /** Mounts [content] in a [width] × [height] window under recording [GuideActions] (and the phone ⚙ when [phoneSettings]). */
    private fun ComposeUiTest.page(width: Dp, height: Dp, phoneSettings: Boolean = false, content: @Composable () -> Unit): MutableList<GuideTab> {
        val opened = mutableListOf<GuideTab>()
        val actions = GuideActions(openGuide = {}, replayTour = {}, openGuideTab = { opened += it })
        setContent {
            CounterproofPreviewTheme {
                CompositionLocalProvider(LocalGuideActions provides actions, LocalPhoneSettingsAction provides if (phoneSettings) ({}) else null) {
                    Box(Modifier.size(width, height)) { content() }
                }
            }
        }
        waitForIdle()
        return opened
    }

    private fun ComposeUiTest.tapPageHelp() {
        onNodeWithTag(GuideTags.PAGE_HELP).assertIsDisplayed().performClick()
        waitForIdle()
    }

    /** Laid out whole: inside [width], not ellipsized, and at its full intrinsic width. */
    private fun ComposeUiTest.assertWhole(node: SemanticsNodeInteraction, width: Dp) {
        node.assertIsDisplayed()
        val bounds = node.fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.right <= with(density) { width.toPx() } + 0.5f, "$bounds overflows $width")
        val layout = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        val text = layout.single()
        assertFalse(text.isLineEllipsized(0), "${text.layoutInput.text} is ellipsized")
        assertTrue(text.size.width + 1 >= text.multiParagraph.maxIntrinsicWidth, "${text.layoutInput.text} is squeezed: ${text.size} in $bounds")
    }

    @Test
    fun `the puzzles header opens the guide on puzzles and bots`() = runComposeUiTest {
        val opened = page(360.dp, 640.dp) {
            DocketScreen(uiState = DocketPreviewData.docket, onUiEvent = {}, windowClass = AppWindowClass.Compact)
        }

        onNodeWithContentDescription("Page guide").assertExists()
        tapPageHelp()

        assertEquals(listOf(GuideTab.PuzzlesBots), opened)
    }

    @Test
    fun `the progress header fits a 360 by 640 phone with import, the page guide and settings`() = runComposeUiTest {
        val opened = page(360.dp, 640.dp, phoneSettings = true) {
            LedgerScreen(uiState = LedgerPreviewData.ledger, onUiEvent = {}, windowClass = AppWindowClass.Compact)
        }

        assertWhole(onNodeWithText("Progress"), 360.dp)
        assertWhole(onNodeWithText("+ Import Proof"), 360.dp)
        onNodeWithTag(NavChromeTags.PHONE_SETTINGS).assertIsDisplayed()
        tapPageHelp()

        assertEquals(listOf(GuideTab.ProgressProofs), opened)
    }

    @Test
    fun `the progress header on desktop opens progress and proofs too`() = runComposeUiTest {
        val opened = page(1200.dp, 800.dp) {
            LedgerScreen(uiState = LedgerPreviewData.ledger, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
        }

        tapPageHelp()

        assertEquals(listOf(GuideTab.ProgressProofs), opened)
    }

    @Test
    fun `the phone ai lab header puts the page guide before settings`() = runComposeUiTest {
        val opened = page(360.dp, 640.dp, phoneSettings = true) {
            LabScreen(uiState = LabPreviewData.replayOnly, onUiEvent = {}, windowClass = AppWindowClass.Compact)
        }

        val settings = onNodeWithTag(NavChromeTags.PHONE_SETTINGS).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val help = onNodeWithTag(GuideTags.PAGE_HELP).fetchSemanticsNode().boundsInRoot
        assertTrue(help.right <= settings.left + 0.5f, "the ? sits left of ⚙: $help vs $settings")
        assertWhole(onNodeWithText("AI Lab"), 360.dp)
        tapPageHelp()

        assertEquals(listOf(GuideTab.AiLab), opened)
    }

    @Test
    fun `the expanded ai lab shows the page guide beside the provider status`() = runComposeUiTest {
        val opened = page(1200.dp, 800.dp) {
            LabScreen(uiState = LabPreviewData.desktopCloud, onUiEvent = {}, windowClass = AppWindowClass.Expanded)
        }

        val provider = onNodeWithContentDescription("AI provider").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val help = onNodeWithTag(GuideTags.PAGE_HELP).fetchSemanticsNode().boundsInRoot
        assertTrue(help.left >= provider.right, "the ? sits right of the provider status: $help vs $provider")
        tapPageHelp()

        assertEquals(listOf(GuideTab.AiLab), opened)
    }
}
