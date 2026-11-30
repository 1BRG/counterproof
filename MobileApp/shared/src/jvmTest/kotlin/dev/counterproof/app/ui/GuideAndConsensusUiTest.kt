package dev.counterproof.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.fuzz.StopReason
import dev.counterproof.app.presentation.components.distill.DISTILL_CONSENSUS_TAG
import dev.counterproof.app.presentation.components.guide.GuideSheet
import dev.counterproof.app.presentation.components.guide.GuideTab
import dev.counterproof.app.presentation.components.guide.GuideTags
import dev.counterproof.app.presentation.components.guide.TourKind
import dev.counterproof.app.presentation.components.rulings.GuardAlertUi
import dev.counterproof.app.presentation.components.rulings.RULING_CONSENSUS_TAG
import dev.counterproof.app.presentation.components.rulings.RulingsPreviewCards
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.distill.DistillPreviewData
import dev.counterproof.app.presentation.screens.distill.DistillScreen
import dev.counterproof.app.presentation.screens.distill.DistillUiEvent
import dev.counterproof.app.presentation.screens.distill.DistillUiState
import dev.counterproof.app.presentation.screens.rulings.FuzzStatusUi
import dev.counterproof.app.presentation.screens.rulings.RulingsPreviewData
import dev.counterproof.app.presentation.screens.rulings.RulingsScreen
import dev.counterproof.app.presentation.screens.rulings.RulingsUiEvent
import dev.counterproof.app.presentation.screens.rulings.RulingsUiState
import kotlin.test.Test
import kotlin.test.assertEquals

/** The tabbed How It Works guide sheet and the Compare & Vote 0-disagreement consensus, headlessly. */
@OptIn(ExperimentalTestApi::class)
class GuideAndConsensusUiTest {
    private class GuideCalls {
        var dismissed = 0
        var replays = 0
        val tours = mutableListOf<TourKind>()
        val selected = mutableListOf<GuideTab>()
    }

    /** The sheet with its tab hoisted here, as the app root hoists it in its `GuideController`. */
    private fun ComposeUiTest.guide(windowClass: AppWindowClass, isDesktop: Boolean, initial: GuideTab = GuideTab.Overview): GuideCalls {
        val calls = GuideCalls()
        setContent {
            var tab by remember { mutableStateOf(initial) }
            AppTheme(isDarkMode = true) {
                GuideSheet(
                    onDismiss = { calls.dismissed++ },
                    onReplayTour = { calls.replays++ },
                    windowClass = windowClass,
                    isDesktop = isDesktop,
                    versionInfo = "9.9.9",
                    onStartTour = { calls.tours += it },
                    activeTab = tab,
                    onSelectTab = {
                        calls.selected += it
                        tab = it
                    },
                )
            }
        }
        waitForIdle()
        return calls
    }

    private fun ComposeUiTest.select(tab: GuideTab) {
        onNodeWithTag(GuideTags.tab(tab)).performScrollTo().performClick()
        waitForIdle()
    }

    /** Each tab's mini-cards (the Desktop shortcuts are tested on their own). */
    private val cards: Map<GuideTab, List<String>> = mapOf(
        GuideTab.Overview to listOf(GuideTags.LOOP, GuideTags.MODES),
        GuideTab.SolveTrace to listOf(GuideTags.ANATOMY, GuideTags.SHRINK, GuideTags.TRACE),
        GuideTab.PuzzlesBots to listOf(GuideTags.PUZZLE_CARD, GuideTags.BOTS, GuideTags.MATCH),
        GuideTab.ProgressProofs to listOf(GuideTags.RATING, GuideTags.PROOF_CARD, GuideTags.SUITES),
        GuideTab.AiLab to listOf(GuideTags.AI, GuideTags.REPLAYS, GuideTags.PROVIDERS),
    )

    // ── Guide ──────────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the desktop guide opens on the overview with its tabs, loop, modes and shortcuts`() = runComposeUiTest {
        guide(AppWindowClass.Expanded, isDesktop = true)

        onNodeWithText("How Counterproof Works").assertIsDisplayed()
        onNodeWithTag(GuideTags.TABS).assertIsDisplayed()
        val labels = listOf(
            GuideTab.Overview to "Overview",
            GuideTab.SolveTrace to "Solve & Trace",
            GuideTab.PuzzlesBots to "Puzzles & Bots",
            GuideTab.ProgressProofs to "Progress & Proofs",
            GuideTab.AiLab to "AI Lab",
        )
        for ((tab, label) in labels) onNodeWithTag(GuideTags.tab(tab)).assertExists().assert(hasText(label))
        onNodeWithTag(GuideTags.tab(GuideTab.Overview)).assertIsSelected()
        onNodeWithTag(GuideTags.REPLAY_TOUR).assertIsDisplayed()
        onNodeWithTag(GuideTags.TOUR_TAB).assertIsDisplayed().assert(hasText("Replay Guided Tour"))
        for (tag in listOf(GuideTags.LOOP, GuideTags.MODES, GuideTags.SHORTCUTS, GuideTags.FOOTER)) {
            onNodeWithTag(tag).performScrollTo().assertExists()
        }
        for (text in listOf("1. Build", "2. Probe", "3. Prove", "[3, 9, 4]", "88% close", "[0, 0] · .cproof", "Find the Bug", "Compare & Vote", "Stress Test", "Version History")) {
            onNodeWithText(text).assertExists()
        }
        onNodeWithText("0 means all agree", substring = true).assertExists()
        onNodeWithText("Counterproof 9.9.9 · Kite VM v1").assertExists()
    }

    @Test
    fun `the phone guide hides the desktop shortcuts`() = runComposeUiTest {
        guide(AppWindowClass.Compact, isDesktop = true)

        onNodeWithTag(GuideTags.MODES).performScrollTo().assertExists()
        onNodeWithTag(GuideTags.SHORTCUTS).assertDoesNotExist()
    }

    @Test
    fun `android never shows the desktop shortcuts`() = runComposeUiTest {
        guide(AppWindowClass.Expanded, isDesktop = false)

        onNodeWithTag(GuideTags.LOOP).assertExists()
        onNodeWithTag(GuideTags.SHORTCUTS).assertDoesNotExist()
    }

    @Test
    fun `the overview tour is the quick overview, and Esc and close dismiss`() = runComposeUiTest {
        val calls = guide(AppWindowClass.Expanded, isDesktop = true)

        onNodeWithTag(GuideTags.SHEET).performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag(GuideTags.REPLAY_TOUR).performClick()
        onNodeWithTag(GuideTags.CLOSE).performClick()
        waitForIdle()

        assertEquals(listOf(TourKind.QuickOverview), calls.tours)
        assertEquals(2, calls.dismissed)
    }

    @Test
    fun `every tab renders its mini-cards and starts its own tour`() = runComposeUiTest {
        val calls = guide(AppWindowClass.Expanded, isDesktop = true)

        for (tab in GuideTab.entries) {
            select(tab)
            onNodeWithTag(GuideTags.tab(tab)).assertIsSelected()
            onNodeWithTag(GuideTags.content(tab)).assertExists()
            onNodeWithTag(GuideTags.PURPOSE).assertIsDisplayed()
            for (tag in cards.getValue(tab)) onNodeWithTag(tag).performScrollTo().assertExists()
            if (tab != GuideTab.Overview) {
                onNodeWithTag(GuideTags.REPLAY_TOUR).assertDoesNotExist()
                onNodeWithTag(GuideTags.SHORTCUTS).assertDoesNotExist()
            }
            onNodeWithTag(GuideTags.TOUR_TAB).performScrollTo().performClick()
            waitForIdle()
        }

        assertEquals<List<GuideTab>>(GuideTab.entries.toList(), calls.selected)
        assertEquals(GuideTab.entries.map { it.tourKind }, calls.tours)
        assertEquals(0, calls.replays)
    }

    @Test
    fun `puzzles and bots shows the badge key and the four real bots`() = runComposeUiTest {
        guide(AppWindowClass.Compact, isDesktop = false, initial = GuideTab.PuzzlesBots)

        onNodeWithTag(GuideTags.TOUR_TAB).assert(hasText("Tour Puzzles & Bots"))
        for (text in listOf("Duplicates", "Difficulty 938", "Par 5 tries")) onNodeWithText(text).performScrollTo().assertExists()
        for (bot in listOf("Scatter · 800", "Edgewalker · 1150", "Saboteur · 1300", "Gradient · 1500")) {
            onNodeWithText(bot).performScrollTo().assertIsDisplayed()
        }
        onNodeWithText("First to split wins").performScrollTo().assertExists()
    }

    @Test
    fun `solve and trace shows a whole counterproof with the real output pills`() = runComposeUiTest {
        guide(AppWindowClass.Compact, isDesktop = false, initial = GuideTab.SolveTrace)

        onNodeWithText("// bug: >= counts ties", substring = true).assertExists()
        onNodeWithText("Input: [0, 0]").assertExists()
        onNodeWithContentDescription("Buggy: 2").assertExists()
        onNodeWithContentDescription("Expected: 1").assertExists()
        onNodeWithText("✓ Bug Found").assertExists()
        onNodeWithText("✓ Minimal").performScrollTo().assertExists()
        onNodeWithText("Output flipped: 2 → 1").performScrollTo().assertExists()
    }

    @Test
    fun `progress and ai lab show the proof card and the offline replay`() = runComposeUiTest {
        guide(AppWindowClass.Compact, isDesktop = false, initial = GuideTab.ProgressProofs)

        onNodeWithContentDescription("Proof glyph").performScrollTo().assertExists()
        onNodeWithText("✓ Verified Offline").performScrollTo().assertExists()
        onNodeWithText("MergeIntervalsTest.kt").performScrollTo().assertExists()
        onNodeWithTag(GuideTags.SHORTCUTS).assertDoesNotExist()

        select(GuideTab.AiLab)
        for (text in listOf("Bug Hunter", "Explainer", "Puzzle Creator", "✓ Reproduced", "Counterproof Server (No Key)", "BYO Key / Ollama", "Code redacted")) {
            onNodeWithText(text).performScrollTo().assertExists()
        }
    }

    @Test
    fun `switching tabs scrolls the guide back to the top`() = runComposeUiTest {
        guide(AppWindowClass.Compact, isDesktop = false)

        onNodeWithTag(GuideTags.FOOTER).performScrollTo()
        select(GuideTab.AiLab)

        onNodeWithTag(GuideTags.TOUR_TAB).assertIsDisplayed().assert(hasText("Tour the AI Lab"))
    }

    // ── Compare & Vote consensus ───────────────────────────────────────────────────────────────────────────────

    /** The search ran 12,480 inputs over five options and found nothing: no card, no class, no guard alert. */
    private val agreed: RulingsUiState = RulingsPreviewData.touching.copy(
        fuzz = FuzzStatusUi(running = false, executions = 12_480, finished = StopReason.Stable),
        cards = emptyList(),
        classes = emptyList(),
        guardAlerts = emptyList(),
        lanes = RulingsPreviewCards.lanes,
    )

    private fun ComposeUiTest.rulings(state: RulingsUiState, windowClass: AppWindowClass): MutableList<RulingsUiEvent> {
        val events = mutableListOf<RulingsUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                RulingsScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        waitForIdle()
        return events
    }

    @Test
    fun `a search with no disagreement shows the all options agreed card`() = runComposeUiTest {
        val events = rulings(agreed, AppWindowClass.Compact)
        val k = RulingsPreviewCards.lanes.size

        onNodeWithTag(RULING_CONSENSUS_TAG).assertIsDisplayed()
        onNodeWithContentDescription("Vote deck").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "All options agreed"))
        onNodeWithText("12,480 inputs tested across $k implementations · 0 disagreements · 0 guard violations.", useUnmergedTree = true).assertExists()
        onNodeWithText("Keep searching (F)", useUnmergedTree = true).performClick()

        assertEquals(listOf<RulingsUiEvent>(RulingsUiEvent.ToggleFuzz), events)
    }

    @Test
    fun `a search not started yet says so instead of claiming agreement`() = runComposeUiTest {
        rulings(agreed.copy(fuzz = FuzzStatusUi()), AppWindowClass.Compact)

        onNodeWithTag(RULING_CONSENSUS_TAG).assertDoesNotExist()
        onNodeWithText("Not started yet. Start the search to find where the options disagree.").assertIsDisplayed()
    }

    @Test
    fun `a guard violation is not a consensus`() = runComposeUiTest {
        rulings(agreed.copy(guardAlerts = listOf(GuardAlertUi(guard = "sorted", detail = "out of order", probeText = "[[2, 3], [0, 1]]"))), AppWindowClass.Compact)

        onNodeWithTag(RULING_CONSENSUS_TAG).assertDoesNotExist()
    }

    @Test
    fun `a finished consensus offers reset instead of searching on`() = runComposeUiTest {
        val events = rulings(agreed.copy(complete = true, summary = RulingsPreviewData.complete.summary), AppWindowClass.Expanded)

        onNodeWithTag(RULING_CONSENSUS_TAG).assertIsDisplayed()
        onNodeWithContentDescription("Voting complete").assertDoesNotExist()
        onNode(hasText("Keep searching (F)") and hasClickAction(), useUnmergedTree = true).assertDoesNotExist()
        onNodeWithText("Reset", useUnmergedTree = true).performClick()

        assertEquals(listOf<RulingsUiEvent>(RulingsUiEvent.ResetArbitration), events)
    }

    // ── Export Tests consensus ─────────────────────────────────────────────────────────────────────────────────

    private fun ComposeUiTest.distill(state: DistillUiState, windowClass: AppWindowClass): MutableList<DistillUiEvent> {
        val events = mutableListOf<DistillUiEvent>()
        setContent {
            AppTheme(isDarkMode = true) {
                DistillScreen(uiState = state, onUiEvent = { events += it }, windowClass = windowClass)
            }
        }
        waitForIdle()
        return events
    }

    private val emptySuite = DistillPreviewData.merge.copy(
        matrix = DistillPreviewData.merge.matrix?.copy(rowLabels = emptyList(), columnLabels = emptyList(), cover = emptyList(), steps = emptyList(), selected = emptyList()),
        source = "// Distilled by Counterproof from 0 discriminating probes. Case: merge-intervals.\n\nclass MergeIntervalsDistilledTest {\n}\n",
        testCount = 0,
        obligationCount = 0,
        candidateCount = 3,
        reduceMotion = true,
    )

    @Test
    fun `a suite with no tests shows the consensus panel and disables copy and save`() = runComposeUiTest {
        val events = distill(emptySuite, AppWindowClass.Expanded)

        onNodeWithTag(DISTILL_CONSENSUS_TAG).assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "All options agreed"))
        onNodeWithContentDescription("Kill matrix").assertDoesNotExist()
        onNodeWithText("Copy").assertIsNotEnabled()
        onNodeWithText("Save .kt").assertIsNotEnabled()
        onNodeWithText("Copy").performClick()
        onNodeWithText("Save .kt").performClick()

        assertEquals(emptyList(), events)
    }

    @Test
    fun `open clauses only says so in the panel`() = runComposeUiTest {
        val source = "// Distilled by Counterproof from 0 discriminating probes. Case: merge-intervals.\n\nclass MergeIntervalsDistilledTest {\n" +
            "    // OPEN CLAUSE: lanes disagree here and you ruled both acceptable.\n    // solve(listOf(Interval(0, 1))) -> [[0, 1]]  or  []\n}\n"
        distill(emptySuite.copy(source = source), AppWindowClass.Compact)

        onNodeWithTag(DISTILL_CONSENSUS_TAG).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Open clauses only"))
    }

    @Test
    fun `a normal suite keeps the coverage grid and its exports`() = runComposeUiTest {
        distill(DistillPreviewData.merge.copy(reduceMotion = true), AppWindowClass.Expanded)

        onNodeWithTag(DISTILL_CONSENSUS_TAG).assertDoesNotExist()
        onNodeWithContentDescription("Kill matrix").assertExists()
    }
}
