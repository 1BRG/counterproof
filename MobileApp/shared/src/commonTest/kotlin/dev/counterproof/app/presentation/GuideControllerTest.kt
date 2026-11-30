package dev.counterproof.app.presentation

import androidx.compose.ui.geometry.Rect
import dev.counterproof.app.presentation.components.guide.GuideController
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.GuideTab
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.TourAnchorRegistry
import dev.counterproof.app.presentation.components.guide.TourKind
import dev.counterproof.app.presentation.navigation.AgentRunScreenRoute
import dev.counterproof.app.presentation.navigation.BenchScreenRoute
import dev.counterproof.app.presentation.navigation.BoutScreenRoute
import dev.counterproof.app.presentation.navigation.CapsuleScreenRoute
import dev.counterproof.app.presentation.navigation.DebriefScreenRoute
import dev.counterproof.app.presentation.navigation.DistillScreenRoute
import dev.counterproof.app.presentation.navigation.DocketScreenRoute
import dev.counterproof.app.presentation.navigation.FoundryScreenRoute
import dev.counterproof.app.presentation.navigation.ImportDataScreenRoute
import dev.counterproof.app.presentation.navigation.LabScreenRoute
import dev.counterproof.app.presentation.navigation.LedgerScreenRoute
import dev.counterproof.app.presentation.navigation.LineageScreenRoute
import dev.counterproof.app.presentation.navigation.ReplayScreenRoute
import dev.counterproof.app.presentation.navigation.RulingsScreenRoute
import dev.counterproof.app.presentation.navigation.ScreenRoute
import dev.counterproof.app.presentation.navigation.SettingsScreenRoute
import dev.counterproof.app.presentation.navigation.TelemetryScreenRoute
import dev.counterproof.app.presentation.navigation.TunnelScreenRoute
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The guide's route → page mapping, each page's tour, and the controller's open / select / route sync. */
class GuideControllerTest {

    /** Every [ScreenRoute] subclass (and no route at all), with the page that explains it. */
    private val routes: List<Pair<ScreenRoute?, GuidePage>> = listOf(
        null to GuidePage.Overview,
        SettingsScreenRoute to GuidePage.Overview,
        BenchScreenRoute to GuidePage.Solve,
        ReplayScreenRoute("w") to GuidePage.Trace,
        RulingsScreenRoute("c") to GuidePage.CompareVote,
        DistillScreenRoute("c") to GuidePage.ExportTests,
        TunnelScreenRoute("c") to GuidePage.StressTest,
        LineageScreenRoute("c") to GuidePage.Versions,
        DocketScreenRoute to GuidePage.Puzzles,
        BoutScreenRoute("c", "p") to GuidePage.MatchBot,
        LedgerScreenRoute to GuidePage.Progress,
        DebriefScreenRoute("s") to GuidePage.Results,
        CapsuleScreenRoute("x") to GuidePage.ProofCard,
        LabScreenRoute to GuidePage.AiLab,
        AgentRunScreenRoute(runId = "r") to GuidePage.AgentRun,
        FoundryScreenRoute to GuidePage.PuzzleCreator,
        TelemetryScreenRoute to GuidePage.Diagnostics,
        ImportDataScreenRoute to GuidePage.Diagnostics,
    )

    @Test
    fun `every route maps to the page that explains it`() {
        assertEquals(18, routes.size)
        for ((route, page) in routes) {
            assertEquals(page, GuidePage.forRoute(route), "route $route")
            assertEquals(page.tab, GuideTab.forRoute(route), "tab of route $route")
        }
        // Every page but the Overview has a screen of its own.
        assertEquals(GuidePage.entries.toSet(), routes.map { it.second }.toSet())
    }

    @Test
    fun `the sixteen pages sit in their five tabs, each tab opening on its top-level page`() {
        assertEquals(16, GuidePage.entries.size)
        assertEquals(
            mapOf(
                GuideTab.Overview to listOf(GuidePage.Overview),
                GuideTab.SolveTrace to listOf(GuidePage.Solve, GuidePage.Trace, GuidePage.CompareVote, GuidePage.ExportTests, GuidePage.StressTest, GuidePage.Versions),
                GuideTab.PuzzlesBots to listOf(GuidePage.Puzzles, GuidePage.MatchBot),
                GuideTab.ProgressProofs to listOf(GuidePage.Progress, GuidePage.Results, GuidePage.ProofCard),
                GuideTab.AiLab to listOf(GuidePage.AiLab, GuidePage.AgentRun, GuidePage.PuzzleCreator, GuidePage.Diagnostics),
            ),
            GuideTab.entries.associateWith { it.pages },
        )
        for (tab in GuideTab.entries) assertEquals(tab.tourKind, tab.pages.first().defaultTourKind, "tab $tab")
    }

    @Test
    fun `each page starts its own tour`() {
        assertEquals(
            listOf(
                TourKind.QuickOverview,
                TourKind.Solve, TourKind.Replay, TourKind.Rulings, TourKind.Distill, TourKind.Tunnel, TourKind.Lineage,
                TourKind.Puzzles, TourKind.Bout,
                TourKind.Progress, TourKind.Debrief, TourKind.Capsule,
                TourKind.AiLab, TourKind.AgentRun, TourKind.Foundry, TourKind.Telemetry,
            ),
            GuidePage.entries.map { it.defaultTourKind },
        )
    }

    @Test
    fun `diagnostics tours import on the import screen and telemetry elsewhere`() {
        assertEquals(TourKind.ImportData, GuidePage.Diagnostics.tourKindFor(ImportDataScreenRoute))
        assertEquals(TourKind.Telemetry, GuidePage.Diagnostics.tourKindFor(TelemetryScreenRoute))
        assertEquals(TourKind.Telemetry, GuidePage.Diagnostics.tourKindFor(null))
        for (page in GuidePage.entries - GuidePage.Diagnostics) {
            assertEquals(page.defaultTourKind, page.tourKindFor(ImportDataScreenRoute), "page $page")
        }
    }

    @Test
    fun `top-level pages can always tour, sub-pages only while their screen is up`() {
        for (page in listOf(GuidePage.Overview, GuidePage.Solve, GuidePage.Puzzles, GuidePage.Progress, GuidePage.AiLab)) {
            assertTrue(page.canTourNow(null, null), "page $page")
        }
        assertTrue(GuidePage.Trace.canTourNow(ReplayScreenRoute("w"), null))
        assertFalse(GuidePage.Trace.canTourNow(BenchScreenRoute, TourAnchorRegistry()))
        assertTrue(GuidePage.Diagnostics.canTourNow(ImportDataScreenRoute, null))
        assertFalse(GuidePage.MatchBot.canTourNow(BenchScreenRoute, null))
    }

    @Test
    fun `a sub-page can tour while one of its own anchors is on screen`() {
        val registry = TourAnchorRegistry()
        registry.register(TourAnchorId.RulingsDeck, Rect(0f, 0f, 100f, 100f))
        assertTrue(GuidePage.CompareVote.canTourNow(BenchScreenRoute, registry))
        assertFalse(GuidePage.ExportTests.canTourNow(BenchScreenRoute, registry))

        // Match vs Bot's input and run steps reuse the Bench anchors: only its opponent strip counts.
        registry.register(TourAnchorId.InputStage, Rect(0f, 0f, 100f, 100f))
        assertFalse(GuidePage.MatchBot.canTourNow(BenchScreenRoute, registry))
        registry.register(TourAnchorId.BoutOpponent, Rect(0f, 0f, 100f, 100f))
        assertTrue(GuidePage.MatchBot.canTourNow(BenchScreenRoute, registry))

        registry.unregister(TourAnchorId.RulingsDeck)
        assertFalse(GuidePage.CompareVote.canTourNow(BenchScreenRoute, registry))
    }

    @Test
    fun `open with no route lands on the overview`() {
        val guide = GuideController()

        guide.open()

        assertTrue(guide.isOpen)
        assertEquals(GuidePage.Overview, guide.activePage)
        assertEquals(GuideTab.Overview, guide.activeTab)
    }

    @Test
    fun `open follows the screen on top`() {
        val guide = GuideController()

        guide.updateRoute(LedgerScreenRoute)
        guide.open()
        assertEquals(GuidePage.Progress, guide.activePage)
        assertEquals(GuideTab.ProgressProofs, guide.activeTab)

        guide.close()
        assertFalse(guide.isOpen)

        guide.updateRoute(RulingsScreenRoute("c"))
        guide.open()
        assertEquals(GuidePage.CompareVote, guide.activePage)
        assertEquals(GuideTab.SolveTrace, guide.activeTab)
        assertEquals(RulingsScreenRoute("c"), guide.currentRoute)

        guide.close()
        guide.updateRoute(AgentRunScreenRoute(runId = "r"))
        guide.open()
        assertEquals(GuidePage.AgentRun, guide.activePage)
        assertEquals(GuideTab.AiLab, guide.activeTab)
    }

    @Test
    fun `an explicit page wins over the route`() {
        val guide = GuideController()
        guide.updateRoute(BenchScreenRoute)

        guide.open(GuidePage.ProofCard)

        assertTrue(guide.isOpen)
        assertEquals(GuidePage.ProofCard, guide.activePage)
        assertEquals(GuideTab.ProgressProofs, guide.activeTab)

        guide.close()
        guide.open()
        assertEquals(GuidePage.Solve, guide.activePage, "a plain reopen goes back to the current screen's page")
    }

    @Test
    fun `select tab lands on its first page and select page moves within it`() {
        val guide = GuideController()
        guide.updateRoute(BoutScreenRoute("c", "p"))
        guide.open()
        assertEquals(GuidePage.MatchBot, guide.activePage)

        guide.selectTab(GuideTab.AiLab)
        assertEquals(GuidePage.AiLab, guide.activePage)
        assertEquals(GuideTab.AiLab, guide.activeTab)

        guide.selectPage(GuidePage.Diagnostics)
        assertEquals(GuidePage.Diagnostics, guide.activePage)
        assertEquals(GuideTab.AiLab, guide.activeTab)

        guide.selectTab(GuideTab.SolveTrace)
        assertEquals(GuidePage.Solve, guide.activePage)
        assertTrue(guide.isOpen)
    }

    @Test
    fun `a route update while closed does not open the guide`() {
        val guide = GuideController()

        guide.updateRoute(DocketScreenRoute)

        assertFalse(guide.isOpen)
        assertEquals(GuidePage.Overview, guide.activePage)
    }
    // ── A plain open on Solve lands on the embedded panel on screen ──

    private val anywhere = Rect(0f, 0f, 120f, 48f)

    @Test
    fun `a plain open on Solve opens compare and vote while its side panel is on screen, and Solve otherwise`() {
        val registry = TourAnchorRegistry()
        val guide = GuideController(registry)
        guide.updateRoute(BenchScreenRoute)

        guide.open()
        assertEquals(GuidePage.Solve, guide.activePage, "no embedded panel: the Solve page")

        registry.register(TourAnchorId.RulingsFuzzBar, anywhere)
        guide.close()
        guide.open()
        assertEquals(GuidePage.CompareVote, guide.activePage)

        // An explicit page always wins.
        guide.open(GuidePage.Overview)
        assertEquals(GuidePage.Overview, guide.activePage)

        registry.unregister(TourAnchorId.RulingsFuzzBar)
        guide.open()
        assertEquals(GuidePage.Solve, guide.activePage)
    }

    @Test
    fun `each embedded panel maps to its own page, and only on Solve`() {
        val cases = listOf(
            TourAnchorId.TunnelFamilies to GuidePage.StressTest,
            TourAnchorId.DebriefRating to GuidePage.Results,
            TourAnchorId.CapsuleCard to GuidePage.ProofCard,
            TourAnchorId.ReplayLanes to GuidePage.Trace,
        )
        for ((anchor, page) in cases) {
            val registry = TourAnchorRegistry()
            registry.register(anchor, anywhere)
            assertEquals(page, GuideController.embeddedPage(BenchScreenRoute, registry), "$anchor")
            assertEquals(null, GuideController.embeddedPage(LedgerScreenRoute, registry), "$anchor off Solve")
            assertEquals(null, GuideController.embeddedPage(BenchScreenRoute, null))
        }
        // The always-present drawer bar is Solve's own anchor, not an embedded panel.
        val registry = TourAnchorRegistry()
        registry.register(TourAnchorId.TraceDrawer, anywhere)
        assertEquals(null, GuideController.embeddedPage(BenchScreenRoute, registry))
    }

    // ── TourAnchorRegistry.reveal ──

    @Test
    fun `reveal runs the scroller that owns the anchor and stops after an unregister`() = runTest {
        val registry = TourAnchorRegistry()
        val asked = mutableListOf<TourAnchorId>()
        val owner = Any()
        registry.registerScroller(owner) { id ->
            asked += id
            id == TourAnchorId.LedgerProofs
        }

        assertTrue(registry.reveal(TourAnchorId.LedgerProofs, settleMillis = 0))
        assertFalse(registry.reveal(TourAnchorId.LabReplays, settleMillis = 0), "no scroller owns it and nothing carries it")
        assertEquals(listOf(TourAnchorId.LedgerProofs, TourAnchorId.LabReplays), asked)

        registry.unregisterScroller(owner)
        assertFalse(registry.reveal(TourAnchorId.LedgerProofs, settleMillis = 0))
        assertEquals(2, asked.size, "an unregistered scroller is never asked again")
    }
}
