package dev.counterproof.app.presentation.components.guide

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.tour_anchor_closeness
import dev.counterproof.app.generated.resources.tour_anchor_input
import dev.counterproof.app.generated.resources.tour_anchor_modes
import dev.counterproof.app.generated.resources.tour_anchor_provider
import dev.counterproof.app.generated.resources.tour_anchor_tools
import dev.counterproof.app.generated.resources.tour_closeness_body
import dev.counterproof.app.generated.resources.tour_closeness_title
import dev.counterproof.app.generated.resources.tour_inputs_body
import dev.counterproof.app.generated.resources.tour_inputs_title
import dev.counterproof.app.generated.resources.tour_lab_body
import dev.counterproof.app.generated.resources.tour_lab_title
import dev.counterproof.app.generated.resources.tour_modes_body
import dev.counterproof.app.generated.resources.tour_modes_title
import dev.counterproof.app.generated.resources.tour_tools_body
import dev.counterproof.app.generated.resources.tour_tools_title
import dev.counterproof.app.generated.resources.tour_welcome_body
import dev.counterproof.app.generated.resources.tour_welcome_title
import dev.counterproof.app.presentation.navigation.BenchScreenRoute
import dev.counterproof.app.presentation.navigation.DocketScreenRoute
import dev.counterproof.app.presentation.navigation.LabScreenRoute
import dev.counterproof.app.presentation.navigation.ScreenRoute
import dev.counterproof.app.presentation.navigation.TopLevelScreenRoute
import org.jetbrains.compose.resources.StringResource

/** One stop of the guided tour: the tab it shows, what it spotlights (null = a centered card) and its copy. */
data class TourStep(
    val route: TopLevelScreenRoute,
    val anchor: TourAnchorId?,
    val title: StringResource,
    val body: StringResource,
)

/** The six-step, ~35 second script: Solve, Solve, Solve, Puzzles, AI Lab, and back to Solve. */
object TourScript {
    val steps: List<TourStep> = listOf(
        TourStep(BenchScreenRoute, null, Res.string.tour_welcome_title, Res.string.tour_welcome_body),
        TourStep(BenchScreenRoute, TourAnchorId.InputStage, Res.string.tour_inputs_title, Res.string.tour_inputs_body),
        TourStep(BenchScreenRoute, TourAnchorId.ClosenessAndRun, Res.string.tour_closeness_title, Res.string.tour_closeness_body),
        TourStep(DocketScreenRoute, TourAnchorId.DocketModes, Res.string.tour_modes_title, Res.string.tour_modes_body),
        TourStep(LabScreenRoute, TourAnchorId.LabProvider, Res.string.tour_lab_title, Res.string.tour_lab_body),
        TourStep(BenchScreenRoute, TourAnchorId.TopBarTools, Res.string.tour_tools_title, Res.string.tour_tools_body),
    )

    /** How the spotlight names each anchor to accessibility services. */
    fun anchorLabel(id: TourAnchorId): StringResource = when (id) {
        TourAnchorId.InputStage -> Res.string.tour_anchor_input
        TourAnchorId.ClosenessAndRun -> Res.string.tour_anchor_closeness
        TourAnchorId.DocketModes -> Res.string.tour_anchor_modes
        TourAnchorId.LabProvider -> Res.string.tour_anchor_provider
        TourAnchorId.TopBarTools -> Res.string.tour_anchor_tools
    }
}

/** The tour as the overlay draws it. [originRoute] is the tab the user was on when it started, restored at the end. */
data class TourUiState(
    val active: Boolean = false,
    val index: Int = 0,
    val isReplay: Boolean = false,
    val originRoute: TopLevelScreenRoute? = null,
    val steps: List<TourStep> = TourScript.steps,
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
 * Runs the guided tour: [start] remembers where the user was, every step switches to its tab through the bound
 * [TourRouteHost], and [skip] / [finish] put the user back and call [onCompleted] (the app persists `tourSeen`).
 */
@Stable
class TourController(
    private val steps: List<TourStep> = TourScript.steps,
    private val onCompleted: () -> Unit = {},
) {
    var state: TourUiState by mutableStateOf(TourUiState(steps = steps))
        private set

    private var host: TourRouteHost? = null
    private var covering: List<ScreenRoute> = emptyList()

    /** Binds (or with null, unbinds) the nav host. A tour already running moves to its current step's tab at once. */
    fun bindRouteHost(routeHost: TourRouteHost?) {
        host = routeHost
        if (routeHost != null && state.active) routeHost.showTab(state.step.route)
    }

    fun start(isReplay: Boolean) {
        if (state.active) {
            go(0)
            return
        }
        val origin = host?.currentTab
        covering = host?.takeCovering().orEmpty()
        state = TourUiState(active = true, index = 0, isReplay = isReplay, originRoute = origin, steps = steps)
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

    fun skip() = end()

    fun finish() = end()

    private fun go(index: Int) {
        state = state.copy(index = index.coerceIn(0, steps.lastIndex))
        host?.showTab(state.step.route)
    }

    private fun end() {
        if (!state.active) return
        val origin = state.originRoute
        state = state.copy(active = false)
        if (origin != null) host?.restore(origin, covering)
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
