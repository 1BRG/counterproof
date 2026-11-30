package dev.counterproof.app.presentation

import dev.counterproof.app.presentation.components.guide.GuideController
import dev.counterproof.app.presentation.components.guide.GuideTab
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The guide's route → tab mapping and the controller's open / select / route sync. */
class GuideControllerTest {

    @Test
    fun `every route maps to the tab that explains it`() {
        val expected: List<Pair<ScreenRoute?, GuideTab>> = listOf(
            BenchScreenRoute to GuideTab.SolveTrace,
            ReplayScreenRoute("w") to GuideTab.SolveTrace,
            RulingsScreenRoute("c") to GuideTab.SolveTrace,
            TunnelScreenRoute("c") to GuideTab.SolveTrace,
            LineageScreenRoute("c") to GuideTab.SolveTrace,
            DocketScreenRoute to GuideTab.PuzzlesBots,
            BoutScreenRoute("c", "p") to GuideTab.PuzzlesBots,
            LedgerScreenRoute to GuideTab.ProgressProofs,
            CapsuleScreenRoute("x") to GuideTab.ProgressProofs,
            DebriefScreenRoute("s") to GuideTab.ProgressProofs,
            DistillScreenRoute("c") to GuideTab.ProgressProofs,
            LabScreenRoute to GuideTab.AiLab,
            AgentRunScreenRoute(runId = "r") to GuideTab.AiLab,
            FoundryScreenRoute to GuideTab.AiLab,
            TelemetryScreenRoute to GuideTab.AiLab,
            ImportDataScreenRoute to GuideTab.AiLab,
            SettingsScreenRoute to GuideTab.Overview,
            null to GuideTab.Overview,
        )
        for ((route, tab) in expected) assertEquals(tab, GuideTab.forRoute(route), "route $route")
    }

    @Test
    fun `each tab starts its own tour`() {
        assertEquals(
            listOf(TourKind.QuickOverview, TourKind.SolveTrace, TourKind.PuzzlesBots, TourKind.ProgressProofs, TourKind.AiLab),
            GuideTab.entries.map { it.tourKind },
        )
    }

    @Test
    fun `open with no route lands on the overview`() {
        val guide = GuideController()

        guide.open()

        assertTrue(guide.isOpen)
        assertEquals(GuideTab.Overview, guide.activeTab)
    }

    @Test
    fun `open follows the screen on top`() {
        val guide = GuideController()

        guide.updateRoute(LedgerScreenRoute)
        guide.open()
        assertEquals(GuideTab.ProgressProofs, guide.activeTab)

        guide.close()
        assertFalse(guide.isOpen)

        guide.updateRoute(AgentRunScreenRoute(runId = "r"))
        guide.open()
        assertEquals(GuideTab.AiLab, guide.activeTab)
    }

    @Test
    fun `an explicit tab wins over the route, and select switches tabs while open`() {
        val guide = GuideController()
        guide.updateRoute(BenchScreenRoute)

        guide.open(GuideTab.PuzzlesBots)
        assertEquals(GuideTab.PuzzlesBots, guide.activeTab)

        guide.selectTab(GuideTab.AiLab)
        assertEquals(GuideTab.AiLab, guide.activeTab)
        assertTrue(guide.isOpen)

        guide.close()
        guide.open()
        assertEquals(GuideTab.SolveTrace, guide.activeTab, "a plain reopen goes back to the current screen's tab")
    }

    @Test
    fun `a route update while closed does not open the guide`() {
        val guide = GuideController()

        guide.updateRoute(DocketScreenRoute)

        assertFalse(guide.isOpen)
        assertEquals(GuideTab.Overview, guide.activeTab)
    }
}
