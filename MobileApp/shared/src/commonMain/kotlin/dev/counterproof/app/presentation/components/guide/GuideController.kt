package dev.counterproof.app.presentation.components.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.guide_page_help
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
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/**
 * The How It Works guide's five tabs. Each holds one or more [GuidePage]s; its [tourKind] is the tour of its first page
 * (the Quick Overview for [Overview], the top-level page tour for the others).
 */
enum class GuideTab(val tourKind: TourKind) {
    Overview(TourKind.QuickOverview),
    SolveTrace(TourKind.Solve),
    PuzzlesBots(TourKind.Puzzles),
    ProgressProofs(TourKind.Progress),
    AiLab(TourKind.AiLab),
    ;

    /** This tab's pages, in pill order; the first is the one the tab opens on. */
    val pages: List<GuidePage> get() = GuidePage.entries.filter { it.tab == this }

    companion object {
        /** The tab the guide opens on from [route] (the screen on top of the back stack); no route or Settings is the Overview. */
        fun forRoute(route: ScreenRoute?): GuideTab = GuidePage.forRoute(route).tab
    }
}

/**
 * One page of the How It Works guide: a screen (or the [Overview]) with its own mini-cards and its own tour. The first
 * page of each [tab] is a top-level screen (or the Overview); the rest explain the screens reached from them.
 */
enum class GuidePage(val tab: GuideTab, val defaultTourKind: TourKind) {
    Overview(GuideTab.Overview, TourKind.QuickOverview),

    Solve(GuideTab.SolveTrace, TourKind.Solve),
    Trace(GuideTab.SolveTrace, TourKind.Replay),
    CompareVote(GuideTab.SolveTrace, TourKind.Rulings),
    ExportTests(GuideTab.SolveTrace, TourKind.Distill),
    StressTest(GuideTab.SolveTrace, TourKind.Tunnel),
    Versions(GuideTab.SolveTrace, TourKind.Lineage),

    Puzzles(GuideTab.PuzzlesBots, TourKind.Puzzles),
    MatchBot(GuideTab.PuzzlesBots, TourKind.Bout),

    Progress(GuideTab.ProgressProofs, TourKind.Progress),
    Results(GuideTab.ProgressProofs, TourKind.Debrief),
    ProofCard(GuideTab.ProgressProofs, TourKind.Capsule),

    AiLab(GuideTab.AiLab, TourKind.AiLab),
    AgentRun(GuideTab.AiLab, TourKind.AgentRun),
    PuzzleCreator(GuideTab.AiLab, TourKind.Foundry),
    Diagnostics(GuideTab.AiLab, TourKind.Telemetry),
    ;

    /** The Overview or a top-level screen: their tours open their own screen, so they run from anywhere. */
    val isTopLevel: Boolean get() = this == Overview || this == Solve || this == Puzzles || this == Progress || this == AiLab

    /**
     * The anchors only this page's screen carries: while any of them is registered, its in-place tour has something to
     * show. (Match vs Bot's input and closeness steps reuse the Bench anchors, so only its opponent strip counts.)
     */
    val primaryAnchors: List<TourAnchorId>
        get() = when (this) {
            Overview, Solve, Puzzles, Progress, AiLab -> TourScript.stepsFor(defaultTourKind).mapNotNull { it.anchor }
            Trace -> listOf(TourAnchorId.ReplayTimeline, TourAnchorId.ReplayLanes, TourAnchorId.ReplaySlice, TourAnchorId.ReplayWatch)
            CompareVote -> listOf(TourAnchorId.RulingsFuzzBar, TourAnchorId.RulingsSurvivors, TourAnchorId.RulingsDeck, TourAnchorId.RulingsExport)
            ExportTests -> listOf(TourAnchorId.DistillMatrix, TourAnchorId.DistillSource, TourAnchorId.DistillActions)
            StressTest -> listOf(TourAnchorId.TunnelFamilies, TourAnchorId.TunnelPlot, TourAnchorId.TunnelVerdict)
            Versions -> listOf(TourAnchorId.LineageProgress, TourAnchorId.LineagePairs)
            MatchBot -> listOf(TourAnchorId.BoutOpponent)
            Results -> listOf(TourAnchorId.DebriefRating, TourAnchorId.DebriefWitness, TourAnchorId.DebriefActions)
            ProofCard -> listOf(TourAnchorId.CapsuleCard, TourAnchorId.CapsuleImport)
            AgentRun -> listOf(TourAnchorId.AgentGraph, TourAnchorId.AgentReplayBar, TourAnchorId.AgentProbes, TourAnchorId.AgentTranscript)
            PuzzleCreator -> listOf(TourAnchorId.FoundryForm, TourAnchorId.FoundryGraph, TourAnchorId.FoundryVariants)
            Diagnostics -> listOf(TourAnchorId.TelemetryOptIn, TourAnchorId.TelemetryExport, TourAnchorId.ImportCases, TourAnchorId.ImportSummary)
        }

    /** The tour this page's button starts from [currentRoute]: Diagnostics tours Import on the Import screen, Telemetry elsewhere. */
    fun tourKindFor(currentRoute: ScreenRoute?): TourKind = if (this == Diagnostics && currentRoute is ImportDataScreenRoute) TourKind.ImportData else defaultTourKind

    /**
     * Whether this page's tour can run now: always for the Overview and the top-level screens (their tours navigate),
     * and for a sub-page only while its screen is the one on top ([currentRoute]) or one of its [primaryAnchors] is on
     * screen in [registry] (an Expanded inspector pane).
     */
    fun canTourNow(currentRoute: ScreenRoute?, registry: TourAnchorRegistry?): Boolean = isTopLevel ||
        forRoute(currentRoute) == this ||
        (registry != null && primaryAnchors.any { registry[it] != null })

    companion object {
        /** The page the guide opens on from [route] (the screen on top of the back stack); no route or Settings is the Overview. */
        fun forRoute(route: ScreenRoute?): GuidePage = when (route) {
            null, SettingsScreenRoute -> Overview
            BenchScreenRoute -> Solve
            is ReplayScreenRoute -> Trace
            is RulingsScreenRoute -> CompareVote
            is DistillScreenRoute -> ExportTests
            is TunnelScreenRoute -> StressTest
            is LineageScreenRoute -> Versions
            DocketScreenRoute -> Puzzles
            is BoutScreenRoute -> MatchBot
            LedgerScreenRoute -> Progress
            is DebriefScreenRoute -> Results
            is CapsuleScreenRoute -> ProofCard
            LabScreenRoute -> AiLab
            is AgentRunScreenRoute -> AgentRun
            FoundryScreenRoute -> PuzzleCreator
            TelemetryScreenRoute, ImportDataScreenRoute -> Diagnostics
        }
    }
}

/**
 * Whether the How It Works guide is open, and on which [activePage] (and so [activeTab]). Owned by the app root, which
 * draws the [GuideSheet] over everything; the nav host reports the screen on top through [updateRoute], so a plain
 * [open] lands on the page that explains it. On Solve, [registry] tells which embedded panel (Compare & Vote, Stress
 * Test, Results, Proof Card or the open Trace drawer) is on screen, so a plain [open] lands on that panel's page.
 */
@Stable
class GuideController(private val registry: TourAnchorRegistry? = null) {
    var isOpen: Boolean by mutableStateOf(false)
        private set

    var activePage: GuidePage by mutableStateOf(GuidePage.Overview)
        private set

    val activeTab: GuideTab get() = activePage.tab

    /** The screen now on top of the back stack (null before the nav host reports one). */
    var currentRoute: ScreenRoute? by mutableStateOf(null)
        private set

    fun updateRoute(route: ScreenRoute?) {
        currentRoute = route
    }

    /**
     * Opens the guide on [page], or, when [page] is null, on the current screen's page: on Solve, the page of the
     * embedded panel whose anchors are on screen ([embeddedPage]), else Solve itself.
     */
    fun open(page: GuidePage? = null) {
        activePage = page ?: embeddedPage(currentRoute, registry) ?: GuidePage.forRoute(currentRoute)
        isOpen = true
    }

    /** Switches to [tab]'s first page. */
    fun selectTab(tab: GuideTab) {
        activePage = tab.pages.first()
    }

    fun selectPage(page: GuidePage) {
        activePage = page
    }

    fun close() {
        isOpen = false
    }

    companion object {
        /** The Solve sub-pages the Bench embeds as panels, in the order a plain open checks them. */
        val EMBEDDED_PAGES: List<GuidePage> = listOf(
            GuidePage.CompareVote,
            GuidePage.StressTest,
            GuidePage.Results,
            GuidePage.ProofCard,
            GuidePage.Trace,
        )

        /**
         * The page of the Bench panel on screen: on [BenchScreenRoute], the first of [EMBEDDED_PAGES] with one of its
         * [GuidePage.primaryAnchors] registered in [registry]; null elsewhere or with none showing.
         */
        fun embeddedPage(route: ScreenRoute?, registry: TourAnchorRegistry?): GuidePage? {
            if (route != BenchScreenRoute || registry == null) return null
            return EMBEDDED_PAGES.firstOrNull { page -> page.primaryAnchors.any { registry[it] != null } }
        }
    }
}

/**
 * The guide's entry actions, offered to every surface that links to it (the rail, the Solve `⋯` and `⌘K` menus,
 * Settings, the page `?` buttons) without threading callbacks through each screen. [replayTour] runs the Quick
 * Overview; [startTour] runs any [TourKind] (the guide's per-page tour button), and by default falls back to
 * [replayTour]. [openGuideTab] and [openGuidePage] open the guide on one tab or page, and by default fall back to
 * [openGuide].
 */
class GuideActions(
    val openGuide: () -> Unit,
    val replayTour: () -> Unit,
    val startTour: (TourKind) -> Unit = { replayTour() },
    val openGuideTab: (GuideTab) -> Unit = { openGuide() },
    val openGuidePage: (GuidePage) -> Unit = { openGuide() },
)

/** The app root's [GuideActions]; no-ops outside it (previews and tests). */
val LocalGuideActions = staticCompositionLocalOf { GuideActions(openGuide = {}, replayTour = {}) }

/**
 * A page header's `?`: a 36 dp `bgElevated` disc inside a 44 dp touch target that opens the guide on [page] through
 * [LocalGuideActions], so screens keep their public signatures.
 */
@Composable
fun PageGuideButton(page: GuidePage, modifier: Modifier = Modifier) {
    val actions = LocalGuideActions.current
    val description = stringResource(Res.string.guide_page_help)
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button) { actions.openGuidePage(page) }
            .semantics { contentDescription = description }
            .testTag(GuideTags.PAGE_HELP),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(CounterproofColors.bgElevated), contentAlignment = Alignment.Center) {
            Text("?", style = CounterproofTypography.uiLabel, color = CounterproofColors.textSecondary)
        }
    }
}
