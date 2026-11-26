package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.domain.usecase.ArbitrateDecision
import dev.counterproof.app.presentation.components.rulings.RULING_CARD_TAG
import dev.counterproof.app.presentation.components.rulings.RULING_DECK_TAG
import dev.counterproof.app.presentation.components.rulings.RULING_EXPECTED_TAG
import dev.counterproof.app.presentation.components.rulings.RulingCardUi
import dev.counterproof.app.presentation.components.rulings.RulingDeck
import dev.counterproof.app.presentation.components.rulings.RulingSwipe
import dev.counterproof.app.presentation.components.rulings.RulingsPreviewCards
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The ruling deck rendered headlessly (blueprint Section 7.2): two-block swipes left / right / up / down, spring-back,
 * the button-only three-block card, the A / D / W / S keys and the guard badge.
 */
@OptIn(ExperimentalTestApi::class)
class RulingDeckUiTest {
    /** A deck whose front card leaves once decided (as the ViewModel does), recording each decision. */
    private fun ComposeUiTest.deck(vararg cards: RulingCardUi, reduceMotion: Boolean = false): MutableList<Pair<Int, ArbitrateDecision>> {
        val decisions = mutableListOf<Pair<Int, ArbitrateDecision>>()
        var queue by mutableStateOf(cards.toList())
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.size(width = 420.dp, height = 900.dp)) {
                    RulingDeck(
                        cards = queue,
                        lanes = RulingsPreviewCards.lanes,
                        onDecide = { id, d ->
                            decisions += id to d
                            queue = queue.filter { it.classId != id }
                        },
                        reduceMotion = reduceMotion,
                    )
                }
            }
        }
        waitForIdle()
        return decisions
    }

    private val two = RulingsPreviewCards.touching

    @Test
    fun `swiping a two-block card left keeps the left block`() = runComposeUiTest {
        val decisions = deck(two)
        onNodeWithTag(RULING_CARD_TAG).performTouchInput { swipeLeft() }
        waitForIdle()
        assertEquals(listOf<Pair<Int, ArbitrateDecision>>(two.classId to ArbitrateDecision.Block(0)), decisions)
    }

    @Test
    fun `swiping right keeps the right block`() = runComposeUiTest {
        val decisions = deck(two)
        onNodeWithTag(RULING_CARD_TAG).performTouchInput { swipeRight() }
        waitForIdle()
        assertEquals(listOf<Pair<Int, ArbitrateDecision>>(two.classId to ArbitrateDecision.Block(1)), decisions)
    }

    @Test
    fun `swiping up means both acceptable and down means neither`() = runComposeUiTest {
        val decisions = deck(two, RulingsPreviewCards.majorityWrong)
        onNodeWithTag(RULING_CARD_TAG).performTouchInput { swipeUp() }
        waitForIdle()
        onNodeWithTag(RULING_CARD_TAG).performTouchInput { swipeDown() }
        waitForIdle()
        assertEquals(
            listOf(two.classId to ArbitrateDecision.BothAcceptable, RulingsPreviewCards.majorityWrong.classId to ArbitrateDecision.Neither(null)),
            decisions,
        )
    }

    @Test
    fun `a short slow drag springs back without a decision`() = runComposeUiTest {
        val decisions = deck(two)
        onNodeWithTag(RULING_CARD_TAG).performTouchInput { swipe(center, center + Offset(40f, 10f), durationMillis = 800) }
        waitForIdle()
        assertTrue(decisions.isEmpty())
        onNodeWithTag(RULING_CARD_TAG).assertIsDisplayed()
    }

    @Test
    fun `a three-block card does not swipe and its blocks are buttons`() = runComposeUiTest {
        val three = RulingsPreviewCards.threeBlocks
        val decisions = deck(three)
        onNodeWithTag(RULING_CARD_TAG).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "3 blocks"))
        onNodeWithTag(RULING_CARD_TAG).performTouchInput { swipeLeft() }
        waitForIdle()
        assertTrue(decisions.isEmpty(), "no swipe with three blocks")

        onNodeWithContentDescription("Block 3").performScrollTo().performClick()
        waitForIdle()
        assertEquals(listOf<Pair<Int, ArbitrateDecision>>(three.classId to ArbitrateDecision.Block(2)), decisions)
    }

    @Test
    fun `explicit buttons decide every block, both acceptable, neither and neither with an expected output`() = runComposeUiTest {
        val decisions = deck(two, two.copy(classId = 11), two.copy(classId = 12), two.copy(classId = 13), reduceMotion = true)
        onNodeWithText("Keep 2 (D)").performClick()
        waitForIdle()
        onNodeWithText("Both acceptable (W)").performClick()
        waitForIdle()
        onNodeWithText("Neither (S)").performClick()
        waitForIdle()
        onNodeWithText("Neither, expected…").performClick()
        onNodeWithTag(RULING_EXPECTED_TAG).performTextInput("[[0, 2]]")
        onNodeWithText("Vote neither").performClick()
        waitForIdle()

        assertEquals(
            listOf(
                two.classId to ArbitrateDecision.Block(1),
                11 to ArbitrateDecision.BothAcceptable,
                12 to ArbitrateDecision.Neither(null),
                13 to ArbitrateDecision.Neither("[[0, 2]]"),
            ),
            decisions,
        )
    }

    @Test
    fun `the A, D, W and S keys rule on the front card`() = runComposeUiTest {
        val decisions = deck(two, RulingsPreviewCards.majorityWrong, two.copy(classId = 21), two.copy(classId = 22))
        for (key in listOf(Key.A, Key.D, Key.W, Key.S)) {
            onRoot().performKeyInput { pressKey(key) }
            waitForIdle()
        }
        assertEquals(
            listOf(
                two.classId to ArbitrateDecision.Block(0),
                RulingsPreviewCards.majorityWrong.classId to ArbitrateDecision.Block(1),
                21 to ArbitrateDecision.BothAcceptable,
                22 to ArbitrateDecision.Neither(null),
            ),
            decisions,
        )
    }

    @Test
    fun `keys are ignored while typing an expected output`() = runComposeUiTest {
        val decisions = deck(two)
        onNodeWithText("Neither, expected…").performClick()
        onNodeWithTag(RULING_EXPECTED_TAG).performClick()
        onNodeWithTag(RULING_EXPECTED_TAG).performTextInput("as")
        onNodeWithTag(RULING_EXPECTED_TAG).performKeyInput { pressKey(Key.S) }
        waitForIdle()
        assertTrue(decisions.isEmpty(), "typing S is not a ruling")
    }

    /** Audit of Epic 8: a field that leaves while focused reports no focus change, so the deck must reset `typing`. */
    @Test
    fun `deciding while the expected field has focus gives the keys back to the next card`() = runComposeUiTest {
        val decisions = deck(two, two.copy(classId = 31), reduceMotion = true)
        onNodeWithText("Neither, expected…").performClick()
        onNodeWithTag(RULING_EXPECTED_TAG).performClick()
        onNodeWithTag(RULING_EXPECTED_TAG).performTextInput("x")
        onNodeWithText("Keep 1 (A)").performClick()
        waitForIdle()

        onNodeWithTag(RULING_DECK_TAG).requestFocus()
        onRoot().performKeyInput { pressKey(Key.D) }
        waitForIdle()

        assertEquals(listOf<Pair<Int, ArbitrateDecision>>(two.classId to ArbitrateDecision.Block(0), 31 to ArbitrateDecision.Block(1)), decisions)
    }

    @Test
    fun `the guard badge names the violated guard and the clean block is suggested`() = runComposeUiTest {
        deck(two)
        onNodeWithContentDescription("Block 2").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Violates Idempotent"))
        onNodeWithContentDescription("Block 1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "majority · suggested"))
        onNodeWithTag(RULING_CARD_TAG).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 blocks · suggested block 1 · swipeable"))
    }

    @Test
    fun `a guard broken by the majority reads as such`() = runComposeUiTest {
        deck(RulingsPreviewCards.majorityWrong)
        onNodeWithContentDescription("Block 1").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "majority · Majority (5 lanes) violates Order-insensitive"),
        )
        onNodeWithContentDescription("Block 2").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "suggested"))
    }

    @Test
    fun `release thresholds follow the blueprint`() {
        val fling = 2000f
        assertEquals(ArbitrateDecision.Block(0), RulingSwipe.decisionFor(-0.36f * 400, 0f, 0f, 400f, 600f, fling))
        assertNull(RulingSwipe.decisionFor(-0.34f * 400, 0f, 0f, 400f, 600f, fling))
        assertEquals(ArbitrateDecision.Block(1), RulingSwipe.decisionFor(20f, 0f, 2100f, 400f, 600f, fling), "a fast fling")
        assertNull(RulingSwipe.decisionFor(20f, 0f, -2100f, 400f, 600f, fling), "a fling against the drag")
        assertEquals(ArbitrateDecision.BothAcceptable, RulingSwipe.decisionFor(0f, -0.31f * 600, 0f, 400f, 600f, fling))
        assertEquals(ArbitrateDecision.Neither(null), RulingSwipe.decisionFor(10f, 0.31f * 600, 0f, 400f, 600f, fling))
        assertNull(RulingSwipe.decisionFor(0f, 0.29f * 600, 0f, 400f, 600f, fling))
    }
}
