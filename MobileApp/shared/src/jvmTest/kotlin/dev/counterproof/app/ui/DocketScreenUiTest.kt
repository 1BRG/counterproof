package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.docket.ClaimFilter
import dev.counterproof.app.presentation.screens.docket.DocketPreviewData
import dev.counterproof.app.presentation.screens.docket.DocketScreen
import dev.counterproof.app.presentation.screens.docket.DocketSort
import dev.counterproof.app.presentation.screens.docket.DocketTags
import dev.counterproof.app.presentation.screens.docket.DocketUiEvent
import dev.counterproof.app.presentation.screens.docket.DocketUiState
import dev.counterproof.app.presentation.screens.docket.StatusFilter
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The pure Puzzles overload from [DocketPreviewData] in its three layouts, rendered headlessly. */
@OptIn(ExperimentalTestApi::class)
class DocketScreenUiTest {
    private val races = mutableListOf<Pair<String, String>>()

    private fun ComposeUiTest.docket(state: DocketUiState = DocketPreviewData.docket, windowClass: AppWindowClass = AppWindowClass.Compact, phone: Boolean = false): MutableList<DocketUiEvent> {
        val events = mutableListOf<DocketUiEvent>()
        setContent {
            CounterproofPreviewTheme {
                val screen = @Composable {
                    DocketScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass, onStartBotRace = { c, p -> races += c to p })
                }
                if (phone) Box(Modifier.size(360.dp, 640.dp)) { screen() } else screen()
            }
        }
        return events
    }

    /**
     * The single-line text under this (unmerged) node shows in full: one line, no ellipsis, nothing past the line end,
     * and its node at least as wide as the text's intrinsic width.
     */
    private fun SemanticsNodeInteraction.assertTextNotClipped(): SemanticsNodeInteraction {
        val node = fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        val text = layout.layoutInput.text.text
        val needed = layout.multiParagraph.intrinsics.maxIntrinsicWidth
        assertTrue(
            layout.lineCount == 1 && !layout.isLineEllipsized(0) && layout.getLineEnd(0) == text.length && node.size.width + 0.5f >= needed,
            "\"$text\" is clipped: node ${node.size.width} px for $needed px of text, ${layout.lineCount} line(s)",
        )
        return this
    }

    private fun state(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    private fun ComposeUiTest.pickFromMenu(pill: String, item: String) {
        onNodeWithText(pill).performScrollTo().performClick()
        waitForIdle()
        onNode(hasText(item) and hasAnyAncestor(isPopup())).performClick()
        waitForIdle()
    }

    @Test
    fun `compact shows the daily puzzle and the solved counter, and opens the daily puzzle on tap`() = runComposeUiTest {
        val events = docket()

        onNodeWithContentDescription("Daily Puzzle").assertIsDisplayed().assert(state("Longest increasing run"))
        onNodeWithText("3 of 8 solved").assertIsDisplayed()
        onNodeWithContentDescription("Daily Puzzle").performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.CaseOpened("longest-run")), events)
    }

    @Test
    fun `the compact filter bar raises mode, bug type, status and sort events from pills and menus`() = runComposeUiTest {
        val events = docket()

        onNodeWithText("Compare").performScrollTo().performClick()
        pickFromMenu("Bug Type", "Overflow")
        pickFromMenu("Status", "Solved")
        pickFromMenu("Sort: Default", "Difficulty ↑")
        pickFromMenu("Bug Type", "All bug types")
        assertEquals(
            listOf(
                DocketUiEvent.ClaimFilterChanged(ClaimFilter.Arbitrate),
                DocketUiEvent.FamilyFilterChanged("overflow"),
                DocketUiEvent.StatusFilterChanged(StatusFilter.Solved),
                DocketUiEvent.SortChanged(DocketSort.ResilienceAsc),
                DocketUiEvent.FamilyFilterChanged(null),
            ),
            events,
        )
    }

    @Test
    fun `compact puzzle cards show difficulty and the solved badge and open the puzzle`() = runComposeUiTest {
        val events = docket()

        onNodeWithContentDescription("Puzzle Integer mean").performScrollTo().assert(state("Solved")).assertIsDisplayed()
        onNodeWithText("✓ Solved · 74%").assertIsDisplayed()
        onNodeWithText("Difficulty 940").assertIsDisplayed()
        onNodeWithContentDescription("Puzzle Second-largest distinct value").performScrollTo().assert(state("Unsolved")).performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.CaseOpened("second-largest-equal")), events)
    }

    @Test
    fun `no band jargon reaches the cards`() = runComposeUiTest {
        docket(windowClass = AppWindowClass.Medium)
        for (word in listOf("Observer", "Tester", "Prober", "Auditor", "Refute", "Resilience")) {
            assertTrue(onAllNodesWithText(word, substring = true).fetchSemanticsNodes().isEmpty(), "\"$word\" is shown")
        }
    }

    @Test
    fun `medium grid opens a puzzle on tap`() = runComposeUiTest {
        val events = docket(windowClass = AppWindowClass.Medium)

        onNodeWithContentDescription("Puzzle Midpoint of a range").performScrollTo().performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.CaseOpened("midpoint-overflow")), events)
    }

    @Test
    fun `expanded selects into the preview pane and starts the puzzle from it`() = runComposeUiTest {
        val events = docket(windowClass = AppWindowClass.Expanded)

        onNodeWithContentDescription("Puzzle preview").assertIsDisplayed()
        onNodeWithText("Return the length of the longest strictly increasing run.").assertIsDisplayed()
        onNodeWithText("Par 5 tries").assertIsDisplayed()
        // Longest increasing run is solved: its Expected code is unlocked (Visible, no lock).
        onNodeWithContentDescription("Code Expected").assert(state("Visible"))
        onNodeWithContentDescription("Code Buggy Code").assert(state("Visible"))

        onNodeWithContentDescription("Puzzle Fewest coins").performScrollTo().performClick()
        onNodeWithText("Start Puzzle").performScrollTo().performClick()
        assertEquals(listOf(DocketUiEvent.CaseSelected("coins-greedy"), DocketUiEvent.CaseOpened("longest-run")), events)
    }

    @Test
    fun `the expanded preview offers the four local bots and races the picked one`() = runComposeUiTest {
        val events = docket(windowClass = AppWindowClass.Expanded)

        onNodeWithText("Match vs Bot").performScrollTo().assertIsDisplayed()
        for (bot in listOf("Scatter · 800", "Edgewalker · 1150", "Saboteur · 1300", "Gradient · 1500")) {
            onNodeWithText(bot).performScrollTo().assertIsDisplayed()
        }
        onNodeWithText("Edgewalker · 1150").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        onNodeWithText("Play Edgewalker").performScrollTo().performClick()
        onNodeWithText("Saboteur · 1300").performScrollTo().performClick()
        onNodeWithText("Saboteur · 1300").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        onNodeWithText("Play Saboteur").performScrollTo().performClick()

        assertEquals(listOf("longest-run" to "edgewalker", "longest-run" to "saboteur"), races)
        assertTrue(events.isEmpty(), "racing a bot is not a docket event: $events")
    }

    @Test
    fun `a compare and vote preview has no bot race`() = runComposeUiTest {
        val docket = DocketPreviewData.docket
        val compare = docket.preview!!.case.copy(claim = ClaimKind.ARBITRATE)
        docket(docket.copy(preview = docket.preview!!.copy(case = compare)), AppWindowClass.Expanded)

        onNodeWithText("Start Puzzle").performScrollTo().assertIsDisplayed()
        onNodeWithText("Match vs Bot").assertDoesNotExist()
        onNodeWithText("Play Edgewalker").assertDoesNotExist()
    }

    @Test
    fun `an empty filtered list offers clear filters`() = runComposeUiTest {
        val events = docket(DocketPreviewData.filteredEmpty)

        onNodeWithText("No puzzle matches these filters.").assertIsDisplayed()
        onNodeWithText("Clear").assertExists()
        onNodeWithText("Clear filters").performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.ClearFilters), events)
    }

    @Test
    fun `a 360 dp phone card offers vs Bot, unfolds the four bots and starts the picked match`() = runComposeUiTest {
        val events = docket(phone = true)

        val pill = onNodeWithTag(DocketTags.vsBot("mean-empty")).performScrollTo().assertIsDisplayed()
        val pillBounds = pill.getBoundsInRoot()
        assertTrue(pillBounds.left >= 0.dp && pillBounds.right <= 360.dp, "the vs Bot pill at $pillBounds leaves the 360 dp phone")
        onNode(hasText("vs Bot") and hasAnyAncestor(hasTestTag(DocketTags.vsBot("mean-empty"))), useUnmergedTree = true).assertTextNotClipped()
        onNodeWithTag(DocketTags.BOT_PICKER).assertDoesNotExist()

        pill.performClick()
        waitForIdle()
        onNodeWithTag(DocketTags.BOT_PICKER).performScrollTo().assertIsDisplayed()
        onNodeWithText("Match vs Bot").assertExists()
        for (bot in listOf("Scatter · 800", "Edgewalker · 1150", "Saboteur · 1300", "Gradient · 1500")) {
            onNodeWithText(bot).performScrollTo().assertIsDisplayed()
            onNode(hasText(bot) and hasAnyAncestor(hasTestTag(DocketTags.BOT_PICKER)), useUnmergedTree = true).assertTextNotClipped()
        }
        onNodeWithText("Saboteur · 1300").performScrollTo().performClick()
        onNodeWithText("Play Saboteur").performScrollTo().performClick()
        waitForIdle()

        assertEquals(listOf("mean-empty" to "saboteur"), races)
        assertTrue(events.isEmpty(), "a bot match never opens the puzzle: $events")
        onNodeWithTag(DocketTags.BOT_PICKER).assertDoesNotExist()
    }

    @Test
    fun `the daily card has its own vs Bot, a second tap folds the picker, and a card tap still opens the puzzle`() = runComposeUiTest {
        val events = docket(phone = true)

        onNodeWithTag(DocketTags.vsBot("longest-run")).assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithTag(DocketTags.BOT_PICKER).performScrollTo().assertIsDisplayed()
        onNodeWithText("Play Edgewalker").performScrollTo().performClick()
        assertEquals(listOf("longest-run" to "edgewalker"), races)

        onNodeWithTag(DocketTags.vsBot("max-zero-seed")).performScrollTo().performClick()
        waitForIdle()
        onNodeWithTag(DocketTags.BOT_PICKER).assertExists()
        onNodeWithTag(DocketTags.vsBot("max-zero-seed")).performClick()
        waitForIdle()
        onNodeWithTag(DocketTags.BOT_PICKER).assertDoesNotExist()

        onNodeWithContentDescription("Puzzle Maximum of an array").performScrollTo().performClick()
        assertEquals(listOf<DocketUiEvent>(DocketUiEvent.CaseOpened("max-zero-seed")), events)
    }

    @Test
    fun `vs Bot follows the preview pane's eligibility and stays off expanded`() = runComposeUiTest {
        val docket = DocketPreviewData.docket
        val cases = docket.cases.map { if (it.id == "coins-greedy") it.copy(claim = ClaimKind.ARBITRATE) else it }
        var windowClass by mutableStateOf(AppWindowClass.Medium)
        setContent {
            CounterproofPreviewTheme {
                DocketScreen(uiState = docket.copy(cases = cases), onUiEvent = {}, windowClass = windowClass, onStartBotRace = { c, p -> races += c to p })
            }
        }
        onNodeWithTag(DocketTags.vsBot("sum-int")).performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Puzzle Fewest coins").performScrollTo()
        onNodeWithTag(DocketTags.vsBot("coins-greedy")).assertDoesNotExist()

        windowClass = AppWindowClass.Expanded
        waitForIdle()
        assertTrue(onAllNodesWithText("vs Bot").fetchSemanticsNodes().isEmpty(), "Expanded keeps the bot match in the preview pane")
    }

    @Test
    fun `a 360 dp phone hides vs Bot on a Stress Test puzzle but keeps it on Find the Bug and Version History`() = runComposeUiTest {
        val docket = DocketPreviewData.docket
        // The first three cards under the Daily Puzzle: Find the Bug, Stress Test, Version History.
        val claims = mapOf("mean-empty" to ClaimKind.STRESS, "second-largest-equal" to ClaimKind.LINEAGE)
        val cases = docket.cases.map { c -> claims[c.id]?.let { c.copy(claim = it) } ?: c }
        docket(docket.copy(cases = cases), phone = true)

        onNodeWithTag(DocketTags.vsBot("max-zero-seed")).performScrollTo().assertIsDisplayed()
        onNodeWithContentDescription("Puzzle Integer mean").performScrollTo().assertIsDisplayed()
        onNodeWithTag(DocketTags.vsBot("mean-empty")).assertDoesNotExist()
        onNodeWithTag(DocketTags.vsBot("second-largest-equal")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `a stress daily card has no vs Bot on a phone`() = runComposeUiTest {
        val docket = DocketPreviewData.docket
        val stressDaily = docket.daily!!.copy(claim = ClaimKind.STRESS)
        docket(docket.copy(daily = stressDaily), phone = true)

        onNodeWithContentDescription("Daily Puzzle").assertIsDisplayed()
        onNodeWithTag(DocketTags.vsBot("longest-run")).assertDoesNotExist()
        onNodeWithTag(DocketTags.vsBot("mean-empty")).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `an expanded Stress Test preview has no bot picker while Find the Bug keeps it`() = runComposeUiTest {
        val docket = DocketPreviewData.docket
        var state by mutableStateOf(docket.copy(preview = docket.preview!!.copy(case = docket.preview!!.case.copy(claim = ClaimKind.STRESS))))
        setContent {
            CounterproofPreviewTheme {
                DocketScreen(uiState = state, onUiEvent = {}, windowClass = AppWindowClass.Expanded, onStartBotRace = { c, p -> races += c to p })
            }
        }
        onNodeWithText("Start Puzzle").performScrollTo().assertIsDisplayed()
        onNodeWithText("Match vs Bot").assertDoesNotExist()
        onNodeWithText("Play Edgewalker").assertDoesNotExist()

        state = docket
        waitForIdle()
        onNodeWithText("Match vs Bot").performScrollTo().assertIsDisplayed()
        onNodeWithText("Play Edgewalker").performScrollTo().assertIsDisplayed()
    }
}
