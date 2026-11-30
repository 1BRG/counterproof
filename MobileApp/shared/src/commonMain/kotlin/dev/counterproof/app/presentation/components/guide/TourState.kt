package dev.counterproof.app.presentation.components.guide

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.tour_ai_agents_body
import dev.counterproof.app.generated.resources.tour_ai_agents_title
import dev.counterproof.app.generated.resources.tour_ai_provider_body
import dev.counterproof.app.generated.resources.tour_ai_provider_title
import dev.counterproof.app.generated.resources.tour_ai_replays_body
import dev.counterproof.app.generated.resources.tour_ai_replays_title
import dev.counterproof.app.generated.resources.tour_anchor_agents
import dev.counterproof.app.generated.resources.tour_anchor_closeness
import dev.counterproof.app.generated.resources.tour_anchor_daily
import dev.counterproof.app.generated.resources.tour_anchor_input
import dev.counterproof.app.generated.resources.tour_anchor_modes
import dev.counterproof.app.generated.resources.tour_anchor_preview
import dev.counterproof.app.generated.resources.tour_anchor_proofs
import dev.counterproof.app.generated.resources.tour_anchor_provider
import dev.counterproof.app.generated.resources.tour_anchor_rating
import dev.counterproof.app.generated.resources.tour_anchor_replays
import dev.counterproof.app.generated.resources.tour_anchor_spec_code
import dev.counterproof.app.generated.resources.tour_anchor_tools
import dev.counterproof.app.generated.resources.tour_anchor_trace
import dev.counterproof.app.generated.resources.tour_closeness_body
import dev.counterproof.app.generated.resources.tour_closeness_title
import dev.counterproof.app.generated.resources.tour_inputs_body
import dev.counterproof.app.generated.resources.tour_inputs_title
import dev.counterproof.app.generated.resources.tour_lab_body
import dev.counterproof.app.generated.resources.tour_lab_title
import dev.counterproof.app.generated.resources.tour_modes_body
import dev.counterproof.app.generated.resources.tour_modes_title
import dev.counterproof.app.generated.resources.tour_progress_proofs_body
import dev.counterproof.app.generated.resources.tour_progress_proofs_title
import dev.counterproof.app.generated.resources.tour_progress_rating_body
import dev.counterproof.app.generated.resources.tour_progress_rating_title
import dev.counterproof.app.generated.resources.tour_progress_suites_body
import dev.counterproof.app.generated.resources.tour_progress_suites_title
import dev.counterproof.app.generated.resources.tour_puzzles_daily_body
import dev.counterproof.app.generated.resources.tour_puzzles_daily_title
import dev.counterproof.app.generated.resources.tour_puzzles_modes_body
import dev.counterproof.app.generated.resources.tour_puzzles_modes_title
import dev.counterproof.app.generated.resources.tour_puzzles_preview_body
import dev.counterproof.app.generated.resources.tour_puzzles_preview_title
import dev.counterproof.app.generated.resources.tour_solve_input_body
import dev.counterproof.app.generated.resources.tour_solve_input_title
import dev.counterproof.app.generated.resources.tour_solve_run_body
import dev.counterproof.app.generated.resources.tour_solve_run_title
import dev.counterproof.app.generated.resources.tour_solve_spec_body
import dev.counterproof.app.generated.resources.tour_solve_spec_title
import dev.counterproof.app.generated.resources.tour_solve_trace_body
import dev.counterproof.app.generated.resources.tour_solve_trace_desktop
import dev.counterproof.app.generated.resources.tour_solve_trace_title
import dev.counterproof.app.generated.resources.tour_welcome_body
import dev.counterproof.app.generated.resources.tour_welcome_title
import dev.counterproof.app.presentation.navigation.BenchScreenRoute
import dev.counterproof.app.presentation.navigation.DocketScreenRoute
import dev.counterproof.app.presentation.navigation.LabScreenRoute
import dev.counterproof.app.presentation.navigation.LedgerScreenRoute
import dev.counterproof.app.presentation.navigation.ScreenRoute
import dev.counterproof.app.presentation.navigation.TopLevelScreenRoute
import org.jetbrains.compose.resources.StringResource

/**
 * Which tour runs: the five-step [QuickOverview] across the app (first launch and Replay Guided Tour), or a chapter
 * mini-tour of one tab, started from the How It Works guide.
 */
enum class TourKind { QuickOverview, SolveTrace, PuzzlesBots, ProgressProofs, AiLab }

/**
 * One stop of a tour: the tab it shows, what it spotlights (null = a centered card) and its platform-neutral copy.
 * [desktopHint] is an extra keyboard line the card shows only on Desktop, never on Android or a Compact window.
 */
data class TourStep(
    val route: TopLevelScreenRoute,
    val anchor: TourAnchorId?,
    val title: StringResource,
    val body: StringResource,
    val desktopHint: StringResource? = null,
)

/** The scripts: the ~25 second Quick Overview and one 3–4 step chapter per tab. */
object TourScript {
    /** The Quick Overview (kept for callers that predate the chapters). */
    val steps: List<TourStep> get() = stepsFor(TourKind.QuickOverview)

    fun stepsFor(kind: TourKind): List<TourStep> = when (kind) {
        TourKind.QuickOverview -> quickOverview
        TourKind.SolveTrace -> solveTrace
        TourKind.PuzzlesBots -> puzzlesBots
        TourKind.ProgressProofs -> progressProofs
        TourKind.AiLab -> aiLab
    }

    private val quickOverview = listOf(
        TourStep(BenchScreenRoute, null, Res.string.tour_welcome_title, Res.string.tour_welcome_body),
        TourStep(BenchScreenRoute, TourAnchorId.InputStage, Res.string.tour_inputs_title, Res.string.tour_inputs_body),
        TourStep(BenchScreenRoute, TourAnchorId.ClosenessAndRun, Res.string.tour_closeness_title, Res.string.tour_closeness_body),
        TourStep(DocketScreenRoute, TourAnchorId.DocketModes, Res.string.tour_modes_title, Res.string.tour_modes_body),
        TourStep(LabScreenRoute, TourAnchorId.LabProvider, Res.string.tour_lab_title, Res.string.tour_lab_body),
    )

    private val solveTrace = listOf(
        TourStep(BenchScreenRoute, TourAnchorId.SpecAndCode, Res.string.tour_solve_spec_title, Res.string.tour_solve_spec_body),
        TourStep(BenchScreenRoute, TourAnchorId.InputStage, Res.string.tour_solve_input_title, Res.string.tour_solve_input_body),
        TourStep(BenchScreenRoute, TourAnchorId.ClosenessAndRun, Res.string.tour_solve_run_title, Res.string.tour_solve_run_body),
        TourStep(
            BenchScreenRoute,
            TourAnchorId.TraceDrawer,
            Res.string.tour_solve_trace_title,
            Res.string.tour_solve_trace_body,
            desktopHint = Res.string.tour_solve_trace_desktop,
        ),
    )

    private val puzzlesBots = listOf(
        TourStep(DocketScreenRoute, TourAnchorId.DocketDaily, Res.string.tour_puzzles_daily_title, Res.string.tour_puzzles_daily_body),
        TourStep(DocketScreenRoute, TourAnchorId.DocketModes, Res.string.tour_puzzles_modes_title, Res.string.tour_puzzles_modes_body),
        TourStep(DocketScreenRoute, TourAnchorId.DocketPreview, Res.string.tour_puzzles_preview_title, Res.string.tour_puzzles_preview_body),
    )

    private val progressProofs = listOf(
        TourStep(LedgerScreenRoute, TourAnchorId.LedgerRating, Res.string.tour_progress_rating_title, Res.string.tour_progress_rating_body),
        TourStep(LedgerScreenRoute, TourAnchorId.LedgerProofs, Res.string.tour_progress_proofs_title, Res.string.tour_progress_proofs_body),
        TourStep(LedgerScreenRoute, null, Res.string.tour_progress_suites_title, Res.string.tour_progress_suites_body),
    )

    private val aiLab = listOf(
        TourStep(LabScreenRoute, TourAnchorId.LabProvider, Res.string.tour_ai_provider_title, Res.string.tour_ai_provider_body),
        TourStep(LabScreenRoute, TourAnchorId.LabAgents, Res.string.tour_ai_agents_title, Res.string.tour_ai_agents_body),
        TourStep(LabScreenRoute, TourAnchorId.LabReplays, Res.string.tour_ai_replays_title, Res.string.tour_ai_replays_body),
    )

    /** How the spotlight names each anchor to accessibility services. */
    fun anchorLabel(id: TourAnchorId): StringResource = when (id) {
        TourAnchorId.InputStage -> Res.string.tour_anchor_input
        TourAnchorId.ClosenessAndRun -> Res.string.tour_anchor_closeness
        TourAnchorId.DocketModes -> Res.string.tour_anchor_modes
        TourAnchorId.LabProvider -> Res.string.tour_anchor_provider
        TourAnchorId.TopBarTools -> Res.string.tour_anchor_tools
        TourAnchorId.SpecAndCode -> Res.string.tour_anchor_spec_code
        TourAnchorId.TraceDrawer -> Res.string.tour_anchor_trace
        TourAnchorId.DocketDaily -> Res.string.tour_anchor_daily
        TourAnchorId.DocketPreview -> Res.string.tour_anchor_preview
        TourAnchorId.LedgerRating -> Res.string.tour_anchor_rating
        TourAnchorId.LedgerProofs -> Res.string.tour_anchor_proofs
        TourAnchorId.LabAgents -> Res.string.tour_anchor_agents
        TourAnchorId.LabReplays -> Res.string.tour_anchor_replays
    }
}

/**
 * The tour as the overlay draws it. [originRoute] is the tab the user was on when it started, restored when a Quick
 * Overview ends or any tour is skipped.
 */
data class TourUiState(
    val active: Boolean = false,
    val index: Int = 0,
    val isReplay: Boolean = false,
    val originRoute: TopLevelScreenRoute? = null,
    val kind: TourKind = TourKind.QuickOverview,
    val steps: List<TourStep> = TourScript.stepsFor(kind),
) {
    val step: TourStep get() = steps[index]
    val total: Int get() = steps.size
    val isFirst: Boolean get() = index == 0
    val isLast: Boolean get() = index == steps.lastIndex
}

/**
 * How the tour moves the app between tabs; bound by the nav host. [takeCovering] pops the pushed screens the tour may
 * safely put back later (Settings, where Replay Guided Tour lives) so the tab's own screen shows under the spotlight.
 */
interface TourRouteHost {
    val currentTab: TopLevelScreenRoute?

    fun showTab(route: TopLevelScreenRoute)

    fun takeCovering(): List<ScreenRoute> = emptyList()

    fun restore(tab: TopLevelScreenRoute, covering: List<ScreenRoute>) {
        showTab(tab)
    }
}

/**
 * Runs a guided tour: [start] remembers where the user was, every step switches to its tab through the bound
 * [TourRouteHost], and [skip] / [finish] end it and call [onCompleted] (the app persists `tourSeen`).
 *
 * [skip] always puts the user back where they started. [finish] does too for the Quick Overview, but a chapter
 * mini-tour finishes on its own tab (with any set-aside Settings screen left closed), so the user can try it at once.
 */
@Stable
class TourController(
    private val script: (TourKind) -> List<TourStep> = TourScript::stepsFor,
    private val onCompleted: () -> Unit = {},
) {
    var state: TourUiState by mutableStateOf(TourUiState(steps = script(TourKind.QuickOverview)))
        private set

    private var host: TourRouteHost? = null
    private var covering: List<ScreenRoute> = emptyList()

    /** Binds (or with null, unbinds) the nav host. A tour already running moves to its current step's tab at once. */
    fun bindRouteHost(routeHost: TourRouteHost?) {
        host = routeHost
        if (routeHost != null && state.active) routeHost.showTab(state.step.route)
    }

    /** Starts the [kind] tour on its first step; while a tour runs, switches to [kind] and keeps the first origin. */
    fun start(isReplay: Boolean, kind: TourKind = TourKind.QuickOverview) {
        if (state.active) {
            state = state.copy(index = 0, kind = kind, steps = script(kind))
            host?.showTab(state.step.route)
            return
        }
        val origin = host?.currentTab
        covering = host?.takeCovering().orEmpty()
        state = TourUiState(active = true, index = 0, isReplay = isReplay, originRoute = origin, kind = kind, steps = script(kind))
        host?.showTab(state.step.route)
    }

    /** The next step; on the last step this finishes the tour. */
    fun next() {
        if (!state.active) return
        if (state.isLast) finish() else go(state.index + 1)
    }

    fun back() {
        if (state.active && !state.isFirst) go(state.index - 1)
    }

    fun skip() = end(restoreOrigin = true)

    fun finish() = end(restoreOrigin = state.kind == TourKind.QuickOverview)

    private fun go(index: Int) {
        state = state.copy(index = index.coerceIn(0, state.steps.lastIndex))
        host?.showTab(state.step.route)
    }

    private fun end(restoreOrigin: Boolean) {
        if (!state.active) return
        val origin = state.originRoute
        val here = state.step.route
        state = state.copy(active = false)
        if (restoreOrigin) {
            if (origin != null) host?.restore(origin, covering)
        } else {
            host?.showTab(here)
        }
        covering = emptyList()
        onCompleted()
    }
}

/** Where the coach card goes: centered, docked to the top or bottom edge (Compact), beside the spotlight, or bottom-end. */
enum class CardPlacementKind { Centered, DockTop, DockBottom, Beside, FallbackBottomEnd }

/** A card position: [offset] is its top-left corner, in the units of the viewport it was computed for. */
data class CardPlacement(val kind: CardPlacementKind, val offset: Offset)

/** The card size used before the real one is measured (dp). */
val DefaultTourCardSize = Size(360f, 240f)

/**
 * Pure placement math for the coach card, unit-agnostic (pass dp or px consistently).
 *
 * - No [anchorRect]: [CardPlacementKind.Centered] in [viewport].
 * - Compact: a full-width dock on the edge opposite the spotlight (bottom when the spotlight's center is in the top
 *   half, top otherwise), inset by [margin].
 * - Medium and Expanded: beside the spotlight on the side with the most clearance, among the sides offering at least
 *   [minClearance] and room for the card plus two margins; centered on the spotlight along the other axis and clamped
 *   to [margin] inside [viewport]. No side qualifies: [CardPlacementKind.FallbackBottomEnd].
 */
fun computeCardPlacement(
    viewport: Rect,
    anchorRect: Rect?,
    isCompact: Boolean,
    cardSize: Size = DefaultTourCardSize,
    margin: Float = 16f,
    minClearance: Float = 200f,
): CardPlacement {
    val w = cardSize.width
    val h = cardSize.height
    fun clampX(x: Float) = x.coerceIn(viewport.left + margin, (viewport.right - margin - w).coerceAtLeast(viewport.left + margin))
    fun clampY(y: Float) = y.coerceIn(viewport.top + margin, (viewport.bottom - margin - h).coerceAtLeast(viewport.top + margin))

    if (anchorRect == null) {
        return CardPlacement(CardPlacementKind.Centered, Offset(clampX(viewport.center.x - w / 2f), clampY(viewport.center.y - h / 2f)))
    }
    if (isCompact) {
        val dockBottom = anchorRect.center.y < viewport.center.y
        return if (dockBottom) {
            CardPlacement(CardPlacementKind.DockBottom, Offset(viewport.left + margin, clampY(viewport.bottom - margin - h)))
        } else {
            CardPlacement(CardPlacementKind.DockTop, Offset(viewport.left + margin, viewport.top + margin))
        }
    }

    val below = viewport.bottom - anchorRect.bottom
    val right = viewport.right - anchorRect.right
    val above = anchorRect.top - viewport.top
    val left = anchorRect.left - viewport.left
    // Ties go in this order: below, right, above, left.
    val candidates = listOf(
        below to (h + margin * 2),
        right to (w + margin * 2),
        above to (h + margin * 2),
        left to (w + margin * 2),
    )
    var best = -1
    var bestClearance = 0f
    candidates.forEachIndexed { i, (clearance, needed) ->
        if (clearance >= minClearance && clearance >= needed && clearance > bestClearance) {
            best = i
            bestClearance = clearance
        }
    }
    val offset = when (best) {
        0 -> Offset(clampX(anchorRect.center.x - w / 2f), anchorRect.bottom + margin)
        1 -> Offset(anchorRect.right + margin, clampY(anchorRect.center.y - h / 2f))
        2 -> Offset(clampX(anchorRect.center.x - w / 2f), anchorRect.top - margin - h)
        3 -> Offset(anchorRect.left - margin - w, clampY(anchorRect.center.y - h / 2f))
        else -> return CardPlacement(CardPlacementKind.FallbackBottomEnd, Offset(clampX(viewport.right - margin - w), clampY(viewport.bottom - margin - h)))
    }
    return CardPlacement(CardPlacementKind.Beside, offset)
}
