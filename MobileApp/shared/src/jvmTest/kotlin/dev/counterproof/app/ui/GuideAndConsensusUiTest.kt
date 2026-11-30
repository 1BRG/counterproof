package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.fuzz.StopReason
import dev.counterproof.app.presentation.components.distill.DISTILL_CONSENSUS_TAG
import dev.counterproof.app.presentation.components.guide.GuideActions
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.GuideSheet
import dev.counterproof.app.presentation.components.guide.GuideTab
import dev.counterproof.app.presentation.components.guide.GuideTags
import dev.counterproof.app.presentation.components.guide.LocalGuideActions
import dev.counterproof.app.presentation.components.guide.TourKind
import dev.counterproof.app.presentation.components.rulings.GuardAlertUi
import dev.counterproof.app.presentation.components.rulings.RULING_CONSENSUS_TAG
import dev.counterproof.app.presentation.components.rulings.RulingsPreviewCards
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.screens.agentrun.AgentRunPreviewData
import dev.counterproof.app.presentation.screens.agentrun.AgentRunScreen
import dev.counterproof.app.presentation.screens.capsule.CapsulePreviewData
import dev.counterproof.app.presentation.screens.capsule.CapsuleScreen
import dev.counterproof.app.presentation.screens.debrief.DebriefPreviewData
import dev.counterproof.app.presentation.screens.debrief.DebriefScreen
import dev.counterproof.app.presentation.screens.distill.DistillPreviewData
import dev.counterproof.app.presentation.screens.distill.DistillScreen
import dev.counterproof.app.presentation.screens.distill.DistillUiEvent
import dev.counterproof.app.presentation.screens.distill.DistillUiState
import dev.counterproof.app.presentation.screens.docket.DocketPreviewData
import dev.counterproof.app.presentation.screens.docket.DocketScreen
import dev.counterproof.app.presentation.screens.foundry.FoundryPreviewData
import dev.counterproof.app.presentation.screens.foundry.FoundryScreen
import dev.counterproof.app.presentation.screens.lab.LabPreviewData
import dev.counterproof.app.presentation.screens.lab.LabScreen
import dev.counterproof.app.presentation.screens.ledger.LedgerPreviewData
import dev.counterproof.app.presentation.screens.ledger.LedgerScreen
import dev.counterproof.app.presentation.screens.rulings.FuzzStatusUi
import dev.counterproof.app.presentation.screens.rulings.RulingsPreviewData
import dev.counterproof.app.presentation.screens.rulings.RulingsScreen
import dev.counterproof.app.presentation.screens.rulings.RulingsUiEvent
import dev.counterproof.app.presentation.screens.rulings.RulingsUiState
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The tabbed, paged How It Works guide sheet and the Compare & Vote 0-disagreement consensus, headlessly. */
@OptIn(ExperimentalTestApi::class)
class GuideAndConsensusUiTest {
    private class GuideCalls {
        var dismissed = 0
        var replays = 0
        val tours = mutableListOf<TourKind>()
        val selected = mutableListOf<GuideTab>()
        val pages = mutableListOf<GuidePage>()
    }

    /**
     * The sheet with its page hoisted here, as the app root hoists it in its `GuideController`. [canTour] and
     * [tourKind] stand in for the root's `canTourNow` and `tourKindFor` of the active page.
     */
    private fun ComposeUiTest.guide(
        windowClass: AppWindowClass,
        isDesktop: Boolean,
        initial: GuidePage = GuidePage.Overview,
        canTour: (GuidePage) -> Boolean = { true },
        tourKind: (GuidePage) -> TourKind = { it.defaultTourKind },
    ): GuideCalls {
        val calls = GuideCalls()
        setContent {
            var page by remember { mutableStateOf(initial) }
            AppTheme(isDarkMode = true) {
                GuideSheet(
                    onDismiss = { calls.dismissed++ },
                    onReplayTour = { calls.replays++ },
                    windowClass = windowClass,
                    isDesktop = isDesktop,
                    versionInfo = "9.9.9",
                    onStartTour = { calls.tours += it },
                    activePage = page,
                    onSelectTab = {
                        calls.selected += it
                        page = it.pages.first()
                    },
                    onSelectPage = {
                        calls.pages += it
                        page = it
                    },
                    canTourActivePage = canTour(page),
                    activePageTourKind = tourKind(page),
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

    private fun ComposeUiTest.selectPage(page: GuidePage) {
        onNodeWithTag(GuideTags.page(page)).performScrollTo().performClick()
        waitForIdle()
    }

    /** Each page's mini-cards (the Desktop shortcuts and the Trace keycap are tested on their own). */
    private val cards: Map<GuidePage, List<String>> = mapOf(
        GuidePage.Overview to listOf(GuideTags.LOOP, GuideTags.MODES),
        GuidePage.Solve to listOf(GuideTags.ANATOMY, GuideTags.SHRINK, GuideTags.TRACE),
        GuidePage.Trace to listOf(GuideTags.TIMELINE, GuideTags.TRACE),
        GuidePage.CompareVote to listOf(GuideTags.VOTE_CARD, GuideTags.CONSENSUS),
        GuidePage.ExportTests to listOf(GuideTags.SUITES, GuideTags.TEST_PREVIEW),
        GuidePage.StressTest to listOf(GuideTags.BLOWUP),
        GuidePage.Versions to listOf(GuideTags.LADDER),
        GuidePage.Puzzles to listOf(GuideTags.PUZZLE_CARD, GuideTags.BOTS, GuideTags.MATCH),
        GuidePage.MatchBot to listOf(GuideTags.BOTS, GuideTags.MATCH),
        GuidePage.Progress to listOf(GuideTags.RATING, GuideTags.PROOF_CARD, GuideTags.SUITES),
        GuidePage.Results to listOf(GuideTags.RESULTS),
        GuidePage.ProofCard to listOf(GuideTags.PROOF_CARD, GuideTags.CROSS_PLATFORM),
        GuidePage.AiLab to listOf(GuideTags.AI, GuideTags.REPLAYS, GuideTags.PROVIDERS),
        GuidePage.AgentRun to listOf(GuideTags.STRATEGY),
        GuidePage.PuzzleCreator to listOf(GuideTags.CREATOR_FLOW),
        GuidePage.Diagnostics to listOf(GuideTags.DIAGNOSTICS),
    )

    private fun ComposeUiTest.assertCards(page: GuidePage) {
        onNodeWithTag(GuideTags.content(page)).assertExists()
        for (tag in cards.getValue(page)) onNodeWithTag(tag).performScrollTo().assertExists()
    }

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
        onNodeWithTag(GuideTags.PAGES).assertDoesNotExist()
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
    fun `every tab opens on its first page and starts that page's tour`() = runComposeUiTest {
        val calls = guide(AppWindowClass.Expanded, isDesktop = true)

        for (tab in GuideTab.entries) {
            select(tab)
            val page = tab.pages.first()
            onNodeWithTag(GuideTags.tab(tab)).assertIsSelected()
            onNodeWithTag(GuideTags.PURPOSE).assertIsDisplayed()
            assertCards(page)
            if (tab != GuideTab.Overview) {
                onNodeWithTag(GuideTags.page(page)).assertIsSelected()
                onNodeWithTag(GuideTags.REPLAY_TOUR).assertDoesNotExist()
                onNodeWithTag(GuideTags.SHORTCUTS).assertDoesNotExist()
                onNodeWithTag(GuideTags.TOUR_TAB).performScrollTo().assert(hasText("Tour This Page"))
            }
            onNodeWithTag(GuideTags.TOUR_TAB).performScrollTo().performClick()
            waitForIdle()
        }

        assertEquals<List<GuideTab>>(GuideTab.entries.toList(), calls.selected)
        assertEquals(GuideTab.entries.map { it.tourKind }, calls.tours)
        assertEquals(0, calls.replays)
    }

    @Test
    fun `every sub-page renders its pill, its mini-cards and its own tour`() = runComposeUiTest {
        val calls = guide(AppWindowClass.Expanded, isDesktop = true)
        val subPages = GuideTab.entries.flatMap { it.pages.drop(1) }

        for (page in subPages) {
            select(page.tab)
            onNodeWithTag(GuideTags.PAGES).assertIsDisplayed()
            selectPage(page)
            onNodeWithTag(GuideTags.tab(page.tab)).assertIsSelected()
            onNodeWithTag(GuideTags.page(page)).assertIsSelected()
            onNodeWithTag(GuideTags.page(page.tab.pages.first())).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
            assertCards(page)
            onNodeWithTag(GuideTags.TOUR_TAB).performScrollTo().assert(hasText("Tour This Page")).performClick()
            waitForIdle()
        }

        assertEquals(11, subPages.size)
        assertEquals(subPages, calls.pages)
        assertEquals(subPages.map { it.defaultTourKind }, calls.tours)
    }

    /** Opens the guide straight on [page] (as from its screen), checks its pills and cards, and taps its tour. */
    private fun ComposeUiTest.opensOnPage(page: GuidePage, kind: TourKind, texts: List<String>) {
        val calls = guide(AppWindowClass.Expanded, isDesktop = true, initial = page)

        onNodeWithTag(GuideTags.tab(page.tab)).assertIsSelected()
        onNodeWithTag(GuideTags.PAGES).assertIsDisplayed()
        onNodeWithTag(GuideTags.page(page)).assertIsSelected()
        assertCards(page)
        for (text in texts) onNodeWithText(text).performScrollTo().assertExists()
        onNodeWithTag(GuideTags.TOUR_TAB).performScrollTo().assert(hasText("Tour This Page")).performClick()
        waitForIdle()

        assertEquals(listOf(kind), calls.tours)
    }

    @Test
    fun `the guide opens on trace with the timeline, the mismatch and the desktop D key`() = runComposeUiTest {
        opensOnPage(GuidePage.Trace, TourKind.Replay, listOf("Step 9 / 32", "First mismatch · step 9", "Jump to the mismatch", "Output flipped: 2 → 1"))
        onNodeWithTag(GuideTags.TIMELINE_KEY).assertExists()
    }

    @Test
    fun `the guide opens on compare and vote with a vote card and the consensus`() = runComposeUiTest {
        opensOnPage(
            GuidePage.CompareVote,
            TourKind.Rulings,
            listOf("Input: [[0,1],[1,2]]", "Option A, B", "Option C", "Pick", "Both valid", "Neither", "0 disagreements", "✓ All options agreed"),
        )
    }

    @Test
    fun `the guide opens on match vs bot with the four bots`() = runComposeUiTest {
        opensOnPage(GuidePage.MatchBot, TourKind.Bout, listOf("Scatter · 800", "Gradient · 1500", "First to split wins"))
        onNodeWithTag(GuideTags.PUZZLE_CARD).assertDoesNotExist()
    }

    @Test
    fun `the guide opens on an agent run with the koog strategy loop`() = runComposeUiTest {
        opensOnPage(GuidePage.AgentRun, TourKind.AgentRun, listOf("Ask model", "Run tools", "Return results", "Finish", "Offline verified replays"))
    }

    @Test
    fun `the guide opens on the puzzle creator with its contract to puzzle flow`() = runComposeUiTest {
        opensOnPage(GuidePage.PuzzleCreator, TourKind.Foundry, listOf("Contract", "compile_kite + run_probe", "4 distinct options", "Save as Puzzle"))
    }

    @Test
    fun `the remaining sub-pages show their own literals`() = runComposeUiTest {
        guide(AppWindowClass.Compact, isDesktop = false, initial = GuidePage.ExportTests)
        onNodeWithText("@Test fun touchingIntervalsMerge() {", substring = true).performScrollTo().assertExists()

        selectPage(GuidePage.StressTest)
        for (text in listOf("n = 16 → 64 → 256", "1.4k → 35.3k", "(over budget)", "Fitted: n² · above n log n", "Save recipe")) onNodeWithText(text).performScrollTo().assertExists()

        selectPage(GuidePage.Versions)
        for (text in listOf("v1→v2 ✓", "v2→v3 ●", "v3→v4 ○")) onNodeWithText(text).performScrollTo().assertExists()

        select(GuideTab.ProgressProofs)
        selectPage(GuidePage.Results)
        for (text in listOf("1500 → 1562", "+62", "95% efficiency", "Explain with AI", "Open Trace", "Save Proof")) onNodeWithText(text).performScrollTo().assertExists()

        selectPage(GuidePage.ProofCard)
        for (text in listOf("✓ Verified Offline", "Desktop JVM ↔ Android", "identical steps")) onNodeWithText(text).performScrollTo().assertExists()

        select(GuideTab.AiLab)
        selectPage(GuidePage.Diagnostics)
        for (text in listOf("Local opt-in telemetry", "Desktop import & thesis CSVs")) onNodeWithText(text).performScrollTo().assertExists()
    }

    @Test
    fun `a sub-page whose screen is not up shows a quiet note instead of the tour`() = runComposeUiTest {
        val calls = guide(AppWindowClass.Compact, isDesktop = false, initial = GuidePage.CompareVote, canTour = { it.tab != GuideTab.SolveTrace || it == GuidePage.Solve })

        onNodeWithTag(GuideTags.TOUR_TAB).assertDoesNotExist()
        onNodeWithTag(GuideTags.TOUR_HINT).assertIsDisplayed().assert(hasText("Open this screen first: its tour runs in place."))
        assertCards(GuidePage.CompareVote)

        selectPage(GuidePage.Solve)
        onNodeWithTag(GuideTags.TOUR_HINT).assertDoesNotExist()
        onNodeWithTag(GuideTags.TOUR_TAB).assertIsDisplayed().performClick()
        waitForIdle()

        assertEquals(listOf(TourKind.Solve), calls.tours)
    }

    @Test
    fun `diagnostics starts the tour the root picks for the screen on top`() = runComposeUiTest {
        val calls = guide(AppWindowClass.Expanded, isDesktop = true, initial = GuidePage.Diagnostics, tourKind = { if (it == GuidePage.Diagnostics) TourKind.ImportData else it.defaultTourKind })

        onNodeWithTag(GuideTags.TOUR_TAB).performScrollTo().performClick()
        waitForIdle()

        assertEquals(listOf(TourKind.ImportData), calls.tours)
    }

    @Test
    fun `the trace D key and the shortcuts stay off phones and android`() = runComposeUiTest {
        guide(AppWindowClass.Compact, isDesktop = true, initial = GuidePage.Trace)

        onNodeWithTag(GuideTags.TIMELINE).performScrollTo().assertExists()
        onNodeWithTag(GuideTags.TIMELINE_KEY).assertDoesNotExist()
        onNodeWithText("Jump to the mismatch").assertDoesNotExist()
        onNodeWithTag(GuideTags.SHORTCUTS).assertDoesNotExist()
    }

    @Test
    fun `android desktop-sized windows never show the trace D key`() = runComposeUiTest {
        guide(AppWindowClass.Expanded, isDesktop = false, initial = GuidePage.Trace)

        onNodeWithTag(GuideTags.TIMELINE).performScrollTo().assertExists()
        onNodeWithTag(GuideTags.TIMELINE_KEY).assertDoesNotExist()
        onNodeWithTag(GuideTags.SHORTCUTS).assertDoesNotExist()
    }

    @Test
    fun `puzzles shows the badge key and the four real bots`() = runComposeUiTest {
        guide(AppWindowClass.Compact, isDesktop = false, initial = GuidePage.Puzzles)

        onNodeWithTag(GuideTags.TOUR_TAB).assert(hasText("Tour This Page"))
        onNodeWithTag(GuideTags.page(GuidePage.MatchBot)).assertExists()
        for (text in listOf("Duplicates", "Difficulty 938", "Par 5 tries")) onNodeWithText(text).performScrollTo().assertExists()
        for (bot in listOf("Scatter · 800", "Edgewalker · 1150", "Saboteur · 1300", "Gradient · 1500")) {
            onNodeWithText(bot).performScrollTo().assertIsDisplayed()
        }
        onNodeWithText("First to split wins").performScrollTo().assertExists()
    }

    @Test
    fun `solve shows a whole counterproof with the real output pills`() = runComposeUiTest {
        guide(AppWindowClass.Compact, isDesktop = false, initial = GuidePage.Solve)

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
        guide(AppWindowClass.Compact, isDesktop = false, initial = GuidePage.Progress)

        onNodeWithContentDescription("Proof glyph").performScrollTo().assertExists()
        onNodeWithText("✓ Verified Offline").performScrollTo().assertExists()
        onNodeWithText("MergeIntervalsTest.kt").performScrollTo().assertExists()
        onNodeWithTag(GuideTags.SHORTCUTS).assertDoesNotExist()

        select(GuideTab.AiLab)
        for (text in listOf("Bug Hunter", "Explainer", "✓ Reproduced", "Counterproof Server (No Key)", "BYO Key / Ollama", "Code redacted")) {
            onNodeWithText(text).performScrollTo().assertExists()
        }
    }

    @Test
    fun `switching tabs or pages scrolls the guide back to the top`() = runComposeUiTest {
        guide(AppWindowClass.Compact, isDesktop = false)

        onNodeWithTag(GuideTags.FOOTER).performScrollTo()
        select(GuideTab.AiLab)
        onNodeWithTag(GuideTags.TOUR_TAB).assertIsDisplayed().assert(hasText("Tour This Page"))

        onNodeWithTag(GuideTags.FOOTER).performScrollTo()
        selectPage(GuidePage.AgentRun)
        onNodeWithTag(GuideTags.PURPOSE).assertIsDisplayed()
        onNodeWithTag(GuideTags.TOUR_TAB).assertIsDisplayed()
    }

    // ── Page `?` headers on a 360 × 640 phone ────────────────────────────────────────────────────────────────────

    /** Every screen with a page `?`, in its Compact preview state, and the guide page that `?` must open. */
    private val compactHeaders: List<Pair<GuidePage, @Composable () -> Unit>> = listOf(
        GuidePage.Puzzles to { DocketScreen(uiState = DocketPreviewData.docket, onUiEvent = {}, windowClass = AppWindowClass.Compact) },
        GuidePage.Progress to { LedgerScreen(uiState = LedgerPreviewData.ledger, onUiEvent = {}, windowClass = AppWindowClass.Compact) },
        GuidePage.AiLab to { LabScreen(uiState = LabPreviewData.replayOnly, onUiEvent = {}, windowClass = AppWindowClass.Compact) },
        GuidePage.AgentRun to { AgentRunScreen(uiState = AgentRunPreviewData.verifiedReplay, onUiEvent = {}, windowClass = AppWindowClass.Compact) },
        GuidePage.ExportTests to { DistillScreen(uiState = DistillPreviewData.merge.copy(reduceMotion = true), onUiEvent = {}, windowClass = AppWindowClass.Compact) },
        GuidePage.ProofCard to { CapsuleScreen(uiState = CapsulePreviewData.verified, onUiEvent = {}, windowClass = AppWindowClass.Compact) },
        GuidePage.Results to { DebriefScreen(uiState = DebriefPreviewData.concluded, onUiEvent = {}, windowClass = AppWindowClass.Compact) },
        GuidePage.PuzzleCreator to { FoundryScreen(uiState = FoundryPreviewData.idle, onUiEvent = {}, windowClass = AppWindowClass.Compact) },
    )

    @Test
    fun `every compact header's page guide fits a 360 by 640 phone and opens its own page`() {
        for ((page, screen) in compactHeaders) {
            runComposeUiTest {
                val opened = mutableListOf<GuidePage>()
                val actions = GuideActions(openGuide = {}, replayTour = {}, openGuidePage = { opened += it })
                setContent {
                    CounterproofPreviewTheme {
                        CompositionLocalProvider(LocalGuideActions provides actions) {
                            Box(Modifier.size(PHONE_W, PHONE_H)) { screen() }
                        }
                    }
                }
                waitForIdle()

                val help = onNodeWithTag(GuideTags.PAGE_HELP).assertExists().assertIsDisplayed().assert(hasClickAction())
                val bounds = help.fetchSemanticsNode().boundsInRoot
                val phoneRight = with(density) { PHONE_W.toPx() }
                assertTrue(bounds.left >= 0f && bounds.right <= phoneRight + 0.5f, "$page: the ? at $bounds is clipped by the 360 dp phone")
                help.performClick()
                waitForIdle()

                assertEquals(listOf(page), opened, "the $page header's ? opens its own guide page")
            }
        }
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

    private companion object {
        val PHONE_W = 360.dp
        val PHONE_H = 640.dp
    }
}
