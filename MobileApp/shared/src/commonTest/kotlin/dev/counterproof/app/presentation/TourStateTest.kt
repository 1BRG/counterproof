package dev.counterproof.app.presentation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import dev.counterproof.app.presentation.components.guide.CardPlacementKind
import dev.counterproof.app.presentation.components.guide.TourAnchorId
import dev.counterproof.app.presentation.components.guide.TourController
import dev.counterproof.app.presentation.components.guide.TourKind
import dev.counterproof.app.presentation.components.guide.TourRouteHost
import dev.counterproof.app.presentation.components.guide.TourScript
import dev.counterproof.app.presentation.components.guide.computeCardPlacement
import dev.counterproof.app.presentation.components.guide.visibleSpotlight
import dev.counterproof.app.presentation.navigation.BenchScreenRoute
import dev.counterproof.app.presentation.navigation.DocketScreenRoute
import dev.counterproof.app.presentation.navigation.LabScreenRoute
import dev.counterproof.app.presentation.navigation.LedgerScreenRoute
import dev.counterproof.app.presentation.navigation.ScreenRoute
import dev.counterproof.app.presentation.navigation.SettingsScreenRoute
import dev.counterproof.app.presentation.navigation.TopLevelScreenRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The guided tour's script, its step machine with origin restore, and the pure spotlight and card placement math. */
class TourStateTest {

    /** A nav host stand-in: records every tab the tour shows and every restore. */
    private class FakeHost(
        override var currentTab: TopLevelScreenRoute? = BenchScreenRoute,
        var covering: List<ScreenRoute> = emptyList(),
    ) : TourRouteHost {
        val shown = mutableListOf<TopLevelScreenRoute>()
        val restored = mutableListOf<Pair<TopLevelScreenRoute, List<ScreenRoute>>>()

        override fun showTab(route: TopLevelScreenRoute) {
            shown += route
            currentTab = route
        }

        override fun takeCovering(): List<ScreenRoute> = covering.also { covering = emptyList() }

        override fun restore(tab: TopLevelScreenRoute, covering: List<ScreenRoute>) {
            restored += tab to covering
            currentTab = tab
        }
    }

    private fun controller(host: FakeHost = FakeHost()): Triple<TourController, FakeHost, IntArray> {
        val completed = intArrayOf(0)
        val tour = TourController(onCompleted = { completed[0]++ })
        tour.bindRouteHost(host)
        return Triple(tour, host, completed)
    }

    // ── Script ────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the quick overview is five steps across Solve, Puzzles and the AI Lab with one centered welcome`() {
        val steps = TourScript.steps
        assertEquals(TourScript.stepsFor(TourKind.QuickOverview), steps)
        assertEquals(5, steps.size)
        assertEquals(
            listOf(BenchScreenRoute, BenchScreenRoute, BenchScreenRoute, DocketScreenRoute, LabScreenRoute),
            steps.map { it.route },
        )
        assertEquals(
            listOf(null, TourAnchorId.InputStage, TourAnchorId.ClosenessAndRun, TourAnchorId.DocketModes, TourAnchorId.LabProvider),
            steps.map { it.anchor },
        )
        assertTrue(steps.all { it.desktopHint == null }, "the quick overview copy is platform-neutral")
    }

    @Test
    fun `every chapter stays on its own tab with its own anchors`() {
        val counts = TourKind.entries.associateWith { TourScript.stepsFor(it).size }
        assertEquals(
            mapOf(TourKind.QuickOverview to 5, TourKind.SolveTrace to 4, TourKind.PuzzlesBots to 3, TourKind.ProgressProofs to 3, TourKind.AiLab to 3),
            counts,
        )
        val chapters = mapOf(
            TourKind.SolveTrace to (BenchScreenRoute to listOf(TourAnchorId.SpecAndCode, TourAnchorId.InputStage, TourAnchorId.ClosenessAndRun, TourAnchorId.TraceDrawer)),
            TourKind.PuzzlesBots to (DocketScreenRoute to listOf(TourAnchorId.DocketDaily, TourAnchorId.DocketModes, TourAnchorId.DocketPreview)),
            TourKind.ProgressProofs to (LedgerScreenRoute to listOf(TourAnchorId.LedgerRating, TourAnchorId.LedgerProofs, null)),
            TourKind.AiLab to (LabScreenRoute to listOf(TourAnchorId.LabProvider, TourAnchorId.LabAgents, TourAnchorId.LabReplays)),
        )
        for ((kind, expected) in chapters) {
            val steps = TourScript.stepsFor(kind)
            assertTrue(steps.all { it.route == expected.first }, "$kind leaves its tab")
            assertEquals(expected.second, steps.map { it.anchor }, "$kind anchors")
        }
        // Only the Trace step carries a Desktop keyboard hint.
        assertEquals(listOf(null, null, null), TourScript.stepsFor(TourKind.SolveTrace).take(3).map { it.desktopHint })
        assertNotNull(TourScript.stepsFor(TourKind.SolveTrace).last().desktopHint)
    }

    @Test
    fun `every anchor has its own accessibility label`() {
        val labels = TourAnchorId.entries.map { TourScript.anchorLabel(it) }
        assertEquals(TourAnchorId.entries.size, labels.toSet().size)
    }

    // ── Step machine ─────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `next walks every step, switching tabs, and the last next finishes and restores the origin`() {
        val (tour, host, completed) = controller(FakeHost(currentTab = LabScreenRoute))

        tour.start(isReplay = true)
        assertTrue(tour.state.active)
        assertTrue(tour.state.isReplay)
        assertEquals(0, tour.state.index)
        assertEquals(LabScreenRoute, tour.state.originRoute)

        repeat(4) { tour.next() }
        assertEquals(4, tour.state.index)
        assertTrue(tour.state.isLast)
        assertEquals(TourScript.steps.map { it.route }, host.shown)
        assertEquals(0, completed[0])

        tour.next()
        assertFalse(tour.state.active)
        assertEquals(listOf<Pair<TopLevelScreenRoute, List<ScreenRoute>>>(LabScreenRoute to emptyList()), host.restored)
        assertEquals(LabScreenRoute, host.currentTab)
        assertEquals(1, completed[0])

        // Inactive: nothing moves and nothing completes twice.
        tour.next()
        tour.skip()
        assertEquals(1, completed[0])
        assertEquals(1, host.restored.size)
    }

    @Test
    fun `back stops at the first step and returns to the previous tab`() {
        val (tour, host) = controller()
        tour.start(isReplay = false)

        tour.back()
        assertEquals(0, tour.state.index)

        repeat(4) { tour.next() } // step 5, the AI Lab
        assertEquals(LabScreenRoute, host.currentTab)
        tour.back()
        assertEquals(3, tour.state.index)
        assertEquals(DocketScreenRoute, host.currentTab)
    }

    @Test
    fun `skip mid-tour ends it, completes once, and puts a set-aside Settings screen back`() {
        val host = FakeHost(currentTab = LabScreenRoute, covering = listOf(SettingsScreenRoute))
        val (tour, _, completed) = controller(host)

        tour.start(isReplay = true)
        tour.next()
        tour.next()
        tour.skip()

        assertFalse(tour.state.active)
        assertEquals(LabScreenRoute, tour.state.originRoute)
        assertEquals(listOf<Pair<TopLevelScreenRoute, List<ScreenRoute>>>(LabScreenRoute to listOf(SettingsScreenRoute)), host.restored)
        assertEquals(1, completed[0])
    }

    @Test
    fun `a chapter finishes on its own tab and leaves a set-aside Settings screen closed`() {
        val host = FakeHost(currentTab = BenchScreenRoute, covering = listOf(SettingsScreenRoute))
        val (tour, _, completed) = controller(host)

        tour.start(isReplay = true, kind = TourKind.ProgressProofs)
        assertEquals(TourKind.ProgressProofs, tour.state.kind)
        assertEquals(3, tour.state.total)
        assertEquals(LedgerScreenRoute, host.currentTab)

        repeat(3) { tour.next() } // the last next finishes
        assertFalse(tour.state.active)
        assertTrue(host.restored.isEmpty(), "a finished chapter never goes back to the origin")
        assertEquals(LedgerScreenRoute, host.currentTab)
        assertEquals(1, completed[0])

        // The next tour starts from the chapter tab with nothing left to put back.
        tour.start(isReplay = true)
        assertEquals(LedgerScreenRoute, tour.state.originRoute)
        tour.skip()
        assertEquals(listOf<Pair<TopLevelScreenRoute, List<ScreenRoute>>>(LedgerScreenRoute to emptyList()), host.restored)
    }

    @Test
    fun `skipping a chapter restores the origin and its Settings screen`() {
        val host = FakeHost(currentTab = DocketScreenRoute, covering = listOf(SettingsScreenRoute))
        val (tour, _, completed) = controller(host)

        tour.start(isReplay = true, kind = TourKind.AiLab)
        assertEquals(LabScreenRoute, host.currentTab)
        tour.next()
        tour.skip()

        assertFalse(tour.state.active)
        assertEquals(listOf<Pair<TopLevelScreenRoute, List<ScreenRoute>>>(DocketScreenRoute to listOf(SettingsScreenRoute)), host.restored)
        assertEquals(DocketScreenRoute, host.currentTab)
        assertEquals(1, completed[0])
    }

    @Test
    fun `starting a chapter mid-tour switches script and keeps the first origin`() {
        val (tour, host) = controller(FakeHost(currentTab = LabScreenRoute))
        tour.start(isReplay = false)
        tour.next()

        tour.start(isReplay = true, kind = TourKind.SolveTrace)
        assertEquals(TourKind.SolveTrace, tour.state.kind)
        assertEquals(0, tour.state.index)
        assertEquals(4, tour.state.total)
        assertEquals(LabScreenRoute, tour.state.originRoute)
        assertEquals(BenchScreenRoute, host.currentTab)
    }

    @Test
    fun `a host bound after the start shows the current step at once, and a restart goes back to step one`() {
        val completed = intArrayOf(0)
        val tour = TourController(onCompleted = { completed[0]++ })
        tour.start(isReplay = false)
        assertNull(tour.state.originRoute)
        tour.next()

        val host = FakeHost()
        tour.bindRouteHost(host)
        assertEquals(listOf<TopLevelScreenRoute>(BenchScreenRoute), host.shown)

        tour.start(isReplay = true)
        assertEquals(0, tour.state.index)
        assertTrue(tour.state.active)

        tour.finish()
        assertEquals(1, completed[0])
        assertTrue(host.restored.isEmpty(), "no origin was known, so nothing is restored")
    }

    // ── Card placement ───────────────────────────────────────────────────────────────────────────────────────────

    private val desktop = Rect(0f, 0f, 1440f, 900f)
    private val phone = Rect(0f, 24f, 390f, 820f)
    private val card = Size(360f, 240f)

    @Test
    fun `no anchor centers the card on every window class`() {
        for (compact in listOf(true, false)) {
            val viewport = if (compact) phone else desktop
            // Compact cards span the viewport minus two 16 px margins.
            val size = if (compact) Size(phone.width - 32f, 240f) else card
            val p = computeCardPlacement(viewport, null, isCompact = compact, cardSize = size)
            assertEquals(CardPlacementKind.Centered, p.kind)
            assertEquals(viewport.center, Rect(p.offset, size).center)
        }
    }

    @Test
    fun `compact docks the card full width on the edge opposite the spotlight`() {
        val dockCard = Size(358f, 220f)
        val high = computeCardPlacement(phone, Rect(16f, 120f, 374f, 300f), isCompact = true, cardSize = dockCard)
        assertEquals(CardPlacementKind.DockBottom, high.kind)
        assertEquals(Offset(16f, 820f - 16f - 220f), high.offset)

        val low = computeCardPlacement(phone, Rect(16f, 500f, 374f, 700f), isCompact = true, cardSize = dockCard)
        assertEquals(CardPlacementKind.DockTop, low.kind)
        assertEquals(Offset(16f, 24f + 16f), low.offset)
    }

    @Test
    fun `expanded places the card beside the spotlight on the side with the most clearance`() {
        // A tall left-column anchor: only the right side has room.
        val right = computeCardPlacement(desktop, Rect(24f, 100f, 600f, 700f), isCompact = false, cardSize = card)
        assertEquals(CardPlacementKind.Beside, right.kind)
        assertEquals(Offset(616f, 400f - 120f), right.offset)

        // A small chip near the top-right corner: left wins over below, and the card is clamped to the top margin.
        val left = computeCardPlacement(desktop, Rect(1300f, 50f, 1420f, 90f), isCompact = false, cardSize = card)
        assertEquals(CardPlacementKind.Beside, left.kind)
        assertEquals(Offset(1300f - 16f - 360f, 16f), left.offset)

        // A full-width strip at the top: below.
        val below = computeCardPlacement(desktop, Rect(0f, 0f, 1440f, 52f), isCompact = false, cardSize = card)
        assertEquals(CardPlacementKind.Beside, below.kind)
        assertEquals(Offset(720f - 180f, 52f + 16f), below.offset)
    }

    @Test
    fun `expanded falls back to the bottom-end corner when no side has clearance`() {
        val p = computeCardPlacement(desktop, Rect(150f, 150f, 1290f, 750f), isCompact = false, cardSize = card)
        assertEquals(CardPlacementKind.FallbackBottomEnd, p.kind)
        assertEquals(Offset(1440f - 16f - 360f, 900f - 16f - 240f), p.offset)
    }

    // ── Spotlight visibility ─────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the spotlight needs an anchor of at least 16 px with 60 percent of it on screen`() {
        val viewport = Rect(0f, 0f, 1000f, 800f)
        assertNull(visibleSpotlight(null, null, viewport))
        assertNull(visibleSpotlight(Rect(10f, 10f, 20f, 200f), null, viewport), "under 16 px wide")
        assertNull(visibleSpotlight(Rect(10f, 10f, 200f, 200f), null, Rect(0f, 0f, 5f, 5f)), "outside the viewport")
        // Only half of the whole anchor is unclipped.
        assertNull(visibleSpotlight(Rect(0f, 0f, 100f, 100f), Rect(0f, -100f, 100f, 100f), viewport))
        // Half off the right edge of the viewport.
        assertNull(visibleSpotlight(Rect(900f, 0f, 1100f, 100f), null, viewport))

        val shown = assertNotNull(visibleSpotlight(Rect(100f, 100f, 400f, 300f), Rect(100f, 100f, 400f, 300f), viewport))
        assertEquals(Rect(100f, 100f, 400f, 300f), shown)
        // 70 percent visible: kept, trimmed to the viewport.
        assertEquals(Rect(930f, 0f, 1000f, 100f), visibleSpotlight(Rect(930f, 0f, 1030f, 100f), null, viewport))
    }
}
