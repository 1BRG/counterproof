package dev.counterproof.app.presentation.components.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.guide_close
import dev.counterproof.app.generated.resources.guide_footer
import dev.counterproof.app.generated.resources.guide_page_agent_run
import dev.counterproof.app.generated.resources.guide_page_agent_run_purpose
import dev.counterproof.app.generated.resources.guide_page_compare
import dev.counterproof.app.generated.resources.guide_page_compare_purpose
import dev.counterproof.app.generated.resources.guide_page_creator
import dev.counterproof.app.generated.resources.guide_page_creator_purpose
import dev.counterproof.app.generated.resources.guide_page_diagnostics
import dev.counterproof.app.generated.resources.guide_page_diagnostics_purpose
import dev.counterproof.app.generated.resources.guide_page_export
import dev.counterproof.app.generated.resources.guide_page_export_purpose
import dev.counterproof.app.generated.resources.guide_page_lab
import dev.counterproof.app.generated.resources.guide_page_match
import dev.counterproof.app.generated.resources.guide_page_match_purpose
import dev.counterproof.app.generated.resources.guide_page_progress
import dev.counterproof.app.generated.resources.guide_page_proof
import dev.counterproof.app.generated.resources.guide_page_proof_purpose
import dev.counterproof.app.generated.resources.guide_page_puzzles
import dev.counterproof.app.generated.resources.guide_page_results
import dev.counterproof.app.generated.resources.guide_page_results_purpose
import dev.counterproof.app.generated.resources.guide_page_solve
import dev.counterproof.app.generated.resources.guide_page_stress
import dev.counterproof.app.generated.resources.guide_page_stress_purpose
import dev.counterproof.app.generated.resources.guide_page_trace
import dev.counterproof.app.generated.resources.guide_page_trace_purpose
import dev.counterproof.app.generated.resources.guide_page_versions
import dev.counterproof.app.generated.resources.guide_page_versions_purpose
import dev.counterproof.app.generated.resources.guide_pages_label
import dev.counterproof.app.generated.resources.guide_replay_tour
import dev.counterproof.app.generated.resources.guide_tab_ai
import dev.counterproof.app.generated.resources.guide_tab_ai_purpose
import dev.counterproof.app.generated.resources.guide_tab_overview
import dev.counterproof.app.generated.resources.guide_tab_overview_purpose
import dev.counterproof.app.generated.resources.guide_tab_progress
import dev.counterproof.app.generated.resources.guide_tab_progress_purpose
import dev.counterproof.app.generated.resources.guide_tab_puzzles
import dev.counterproof.app.generated.resources.guide_tab_puzzles_purpose
import dev.counterproof.app.generated.resources.guide_tab_solve
import dev.counterproof.app.generated.resources.guide_tab_solve_purpose
import dev.counterproof.app.generated.resources.guide_tabs_label
import dev.counterproof.app.generated.resources.guide_title
import dev.counterproof.app.generated.resources.guide_tour_this_page
import dev.counterproof.app.generated.resources.guide_tour_unavailable
import dev.counterproof.app.presentation.components.studio.FilterPill
import dev.counterproof.app.presentation.components.studio.PrimaryPillButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Test tags of the How It Works guide and the page `?` buttons. */
object GuideTags {
    const val SHEET = "guide_sheet"
    const val SCRIM = "guide_scrim"
    const val CLOSE = "guide_close"
    const val TABS = "guide_tabs"
    const val PURPOSE = "guide_purpose"

    /** The active page's sub-page pills (only on a tab with more than one page). */
    const val PAGES = "guide_pages"

    /** The active page's one-tap tour button. */
    const val TOUR_TAB = "guide_tour_tab"

    /** The quiet note shown instead of [TOUR_TAB] while the active page's screen is not on screen. */
    const val TOUR_HINT = "guide_tour_hint"

    /** The Overview's tour button (the Quick Overview), also tagged [TOUR_TAB]. */
    const val REPLAY_TOUR = "guide_replay_tour"
    const val FOOTER = "guide_footer"

    /** A page header's `?` ([PageGuideButton]). */
    const val PAGE_HELP = "guide_page_help"

    // Overview
    const val LOOP = "guide_loop"
    const val MODES = "guide_modes"
    const val SHORTCUTS = "guide_shortcuts"

    // Solve & Trace
    const val ANATOMY = "guide_anatomy"
    const val SHRINK = "guide_shrink"
    const val TRACE = "guide_trace"

    // Puzzles & Bots
    const val PUZZLE_CARD = "guide_puzzle_card"
    const val BOTS = "guide_bots"
    const val MATCH = "guide_match"

    // Progress & Proofs
    const val RATING = "guide_rating"
    const val PROOF_CARD = "guide_proof_card"
    const val SUITES = "guide_suites"

    // AI Lab
    const val AI = "guide_ai"
    const val REPLAYS = "guide_replays"
    const val PROVIDERS = "guide_providers"

    // Sub-pages
    const val TIMELINE = "guide_timeline"
    const val VOTE_CARD = "guide_vote_card"
    const val CONSENSUS = "guide_consensus"
    const val TEST_PREVIEW = "guide_test_preview"
    const val BLOWUP = "guide_blowup"
    const val LADDER = "guide_ladder"
    const val RESULTS = "guide_results"
    const val CROSS_PLATFORM = "guide_cross_platform"
    const val STRATEGY = "guide_strategy"
    const val CREATOR_FLOW = "guide_creator_flow"
    const val DIAGNOSTICS = "guide_diagnostics"

    /** The keycap `D` (jump to the mismatch) on the Trace timeline; Desktop and wide layouts only. */
    const val TIMELINE_KEY = "guide_timeline_key"

    /** The pill that selects [tab]. */
    fun tab(tab: GuideTab): String = "guide_tab_${tab.name}"

    /** The sub-page pill that selects [page]. */
    fun page(page: GuidePage): String = "guide_page_${page.name}"

    /** The mini-cards of [page]. */
    fun content(page: GuidePage): String = "guide_content_${page.name}"
}

private fun GuideTab.label(): StringResource = when (this) {
    GuideTab.Overview -> Res.string.guide_tab_overview
    GuideTab.SolveTrace -> Res.string.guide_tab_solve
    GuideTab.PuzzlesBots -> Res.string.guide_tab_puzzles
    GuideTab.ProgressProofs -> Res.string.guide_tab_progress
    GuideTab.AiLab -> Res.string.guide_tab_ai
}

/** A page's sub-page pill label and one-line purpose (a tab's first page shares its tab's purpose). */
private class PageCopy(val label: StringResource, val purpose: StringResource)

private fun GuidePage.copy(): PageCopy = when (this) {
    GuidePage.Overview -> PageCopy(Res.string.guide_tab_overview, Res.string.guide_tab_overview_purpose)
    GuidePage.Solve -> PageCopy(Res.string.guide_page_solve, Res.string.guide_tab_solve_purpose)
    GuidePage.Trace -> PageCopy(Res.string.guide_page_trace, Res.string.guide_page_trace_purpose)
    GuidePage.CompareVote -> PageCopy(Res.string.guide_page_compare, Res.string.guide_page_compare_purpose)
    GuidePage.ExportTests -> PageCopy(Res.string.guide_page_export, Res.string.guide_page_export_purpose)
    GuidePage.StressTest -> PageCopy(Res.string.guide_page_stress, Res.string.guide_page_stress_purpose)
    GuidePage.Versions -> PageCopy(Res.string.guide_page_versions, Res.string.guide_page_versions_purpose)
    GuidePage.Puzzles -> PageCopy(Res.string.guide_page_puzzles, Res.string.guide_tab_puzzles_purpose)
    GuidePage.MatchBot -> PageCopy(Res.string.guide_page_match, Res.string.guide_page_match_purpose)
    GuidePage.Progress -> PageCopy(Res.string.guide_page_progress, Res.string.guide_tab_progress_purpose)
    GuidePage.Results -> PageCopy(Res.string.guide_page_results, Res.string.guide_page_results_purpose)
    GuidePage.ProofCard -> PageCopy(Res.string.guide_page_proof, Res.string.guide_page_proof_purpose)
    GuidePage.AiLab -> PageCopy(Res.string.guide_page_lab, Res.string.guide_tab_ai_purpose)
    GuidePage.AgentRun -> PageCopy(Res.string.guide_page_agent_run, Res.string.guide_page_agent_run_purpose)
    GuidePage.PuzzleCreator -> PageCopy(Res.string.guide_page_creator, Res.string.guide_page_creator_purpose)
    GuidePage.Diagnostics -> PageCopy(Res.string.guide_page_diagnostics, Res.string.guide_page_diagnostics_purpose)
}

/**
 * The always-available How It Works field guide: an in-layout modal over a scrim (a tap on the scrim or Esc closes
 * it). Medium and Expanded centre a `bgSurface` card at most 720 dp wide; Compact rises as a full-width sheet with
 * rounded top corners inside the safe area.
 *
 * A fixed top (title and close, a sideways-scrolling bar of five tab pills and, on a tab with more than one page, a
 * row of quieter sub-page pills) over one scrolling column: the [activePage]'s one-line purpose and its one-tap tour,
 * the page's [GuideIllustrations], and the version footer. The tour button ([onStartTour] with [activePageTourKind];
 * on the Overview that is the Quick Overview) shows while [canTourActivePage]; otherwise a quiet one-line note says to
 * open the screen first. Switching tabs ([onSelectTab]) or pages ([onSelectPage]) scrolls back to the top. The Desktop
 * shortcuts show on the Overview when [isDesktop] and not Compact.
 *
 * The root takes focus on open, so Esc works at once on Desktop.
 */
@Composable
fun GuideSheet(
    onDismiss: () -> Unit,
    onReplayTour: () -> Unit,
    windowClass: AppWindowClass,
    isDesktop: Boolean,
    versionInfo: String,
    modifier: Modifier = Modifier,
    onStartTour: (TourKind) -> Unit = { onReplayTour() },
    activePage: GuidePage = GuidePage.Overview,
    onSelectTab: (GuideTab) -> Unit = {},
    onSelectPage: (GuidePage) -> Unit = {},
    canTourActivePage: Boolean = true,
    activePageTourKind: TourKind = activePage.defaultTourKind,
) {
    val compact = windowClass == AppWindowClass.Compact
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val title = stringResource(Res.string.guide_title)
    val close = stringResource(Res.string.guide_close)
    val scroll = rememberScrollState()
    LaunchedEffect(activePage) { scroll.scrollTo(0) }
    val gutter = if (compact) 18.dp else 28.dp
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(SCRIM)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = close, onClick = onDismiss)
                .testTag(GuideTags.SCRIM),
        )
        val frame = if (compact) {
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(top = 24.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
        } else {
            Modifier
                .align(Alignment.Center)
                .padding(24.dp)
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .heightIn(max = (maxHeight - 48.dp).coerceAtLeast(240.dp))
                .clip(RoundedCornerShape(20.dp))
        }
        Column(
            frame
                .background(CounterproofColors.bgSurface)
                // Taps inside the sheet never reach the scrim (a gesture, not a click: the sheet's content keeps its
                // own semantics instead of merging into one node).
                .pointerInput(Unit) { detectTapGestures {} }
                .then(if (compact) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)) else Modifier)
                .semantics { paneTitle = title }
                .testTag(GuideTags.SHEET),
        ) {
            Header(title, close, compact, onDismiss, Modifier.padding(start = gutter, end = if (compact) 12.dp else 20.dp, top = if (compact) 12.dp else 18.dp))
            TabBar(activePage.tab, onSelectTab, Modifier.padding(top = 10.dp, bottom = 6.dp), gutter)
            if (activePage.tab.pages.size > 1) PageBar(activePage, onSelectPage, Modifier.padding(bottom = 6.dp), gutter)
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(scroll)
                    .then(if (compact) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier)
                    .padding(start = gutter, end = gutter, top = 10.dp, bottom = if (compact) 18.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 18.dp),
            ) {
                TourCall(activePage, compact, canTourActivePage, activePageTourKind, onStartTour)
                GuideIllustrations(activePage, compact = compact, isDesktop = isDesktop)
                Text(
                    stringResource(Res.string.guide_footer, versionInfo, Kite.VM_VERSION),
                    style = CounterproofTypography.uiCaption,
                    color = CounterproofColors.textMuted,
                    modifier = Modifier.testTag(GuideTags.FOOTER),
                )
            }
        }
    }
}

private val SCRIM = Color(0x99000000)

@Composable
private fun Header(title: String, close: String, compact: Boolean, onDismiss: () -> Unit, modifier: Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = if (compact) CounterproofTypography.titlePhone else CounterproofTypography.titleDesktop,
            color = CounterproofColors.textPrimary,
            maxLines = 1,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(CounterproofColors.bgElevated)
                .clickable(role = Role.Button, onClick = onDismiss)
                .semantics { contentDescription = close }
                .testTag(GuideTags.CLOSE),
            contentAlignment = Alignment.Center,
        ) {
            Text("✕", style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary)
        }
    }
}

/** The five tab pills in one row that scrolls sideways when it does not fit (a 360 dp phone). */
@Composable
private fun TabBar(active: GuideTab, onSelect: (GuideTab) -> Unit, modifier: Modifier, gutter: Dp) {
    val label = stringResource(Res.string.guide_tabs_label)
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = gutter)
            .semantics { contentDescription = label }
            .selectableGroup()
            .testTag(GuideTags.TABS),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GuideTab.entries.forEach { tab ->
            FilterPill(
                text = stringResource(tab.label()),
                selected = tab == active,
                onClick = { onSelect(tab) },
                modifier = Modifier.testTag(GuideTags.tab(tab)),
            )
        }
    }
}

/** The active tab's pages as a quieter second row of pills (text on `bgElevated` when selected), scrolling sideways. */
@Composable
private fun PageBar(active: GuidePage, onSelect: (GuidePage) -> Unit, modifier: Modifier, gutter: Dp) {
    val label = stringResource(Res.string.guide_pages_label)
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = gutter)
            .semantics { contentDescription = label }
            .selectableGroup()
            .testTag(GuideTags.PAGES),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        active.tab.pages.forEach { page ->
            PagePill(stringResource(page.copy().label), selected = page == active, onClick = { onSelect(page) }, modifier = Modifier.testTag(GuideTags.page(page)))
        }
    }
}

@Composable
private fun PagePill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(if (selected) CounterproofColors.bgElevated else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = CounterproofTypography.uiCaption,
            color = if (selected) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
            maxLines = 1,
        )
    }
}

/** The active page's purpose line and its one-tap tour, or a quiet note while the tour has nothing on screen to show. */
@Composable
private fun TourCall(page: GuidePage, compact: Boolean, canTour: Boolean, tourKind: TourKind, onStartTour: (TourKind) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(page.copy().purpose),
            style = CounterproofTypography.uiBody,
            color = CounterproofColors.textSecondary,
            modifier = Modifier.testTag(GuideTags.PURPOSE),
        )
        if (!canTour) {
            Text(
                stringResource(Res.string.guide_tour_unavailable),
                style = CounterproofTypography.uiCaption,
                color = CounterproofColors.textMuted,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(CounterproofColors.bgElevated)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag(GuideTags.TOUR_HINT),
            )
            return@Column
        }
        val overview = page == GuidePage.Overview
        val button: @Composable (Modifier) -> Unit = { m ->
            PrimaryPillButton(
                text = stringResource(if (overview) Res.string.guide_replay_tour else Res.string.guide_tour_this_page),
                onClick = { onStartTour(tourKind) },
                modifier = m.testTag(GuideTags.TOUR_TAB),
                height = 44.dp,
            )
        }
        val width = if (compact) Modifier.fillMaxWidth() else Modifier
        // The Overview's button is the Quick Overview, findable as Replay Guided Tour too.
        if (overview) Box(width.testTag(GuideTags.REPLAY_TOUR)) { button(width) } else button(width)
    }
}

@Composable
private fun GuidePreview(windowClass: AppWindowClass, isDesktop: Boolean) {
    var page by remember { mutableStateOf(GuidePage.Overview) }
    GuideSheet(
        onDismiss = {},
        onReplayTour = {},
        windowClass = windowClass,
        isDesktop = isDesktop,
        versionInfo = "1.0.0",
        activePage = page,
        onSelectTab = { page = it.pages.first() },
        onSelectPage = { page = it },
    )
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun GuideSheetCompactPreview() {
    CounterproofPreviewTheme { GuidePreview(AppWindowClass.Compact, isDesktop = false) }
}

@Preview(widthDp = 1440, heightDp = 900)
@Composable
private fun GuideSheetExpandedPreview() {
    CounterproofPreviewTheme { GuidePreview(AppWindowClass.Expanded, isDesktop = true) }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun GuideSheetSubPagePreview() {
    CounterproofPreviewTheme {
        GuideSheet(
            onDismiss = {},
            onReplayTour = {},
            windowClass = AppWindowClass.Compact,
            isDesktop = false,
            versionInfo = "1.0.0",
            activePage = GuidePage.CompareVote,
            canTourActivePage = false,
        )
    }
}
