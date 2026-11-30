package dev.counterproof.app.presentation.components.guide

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The places the guided tour can spotlight. Each is attached once, with [tourAnchor], on the surface it names. */
enum class TourAnchorId {
    /** The Bench input stage (the structure builder) together with its presets row. */
    InputStage,

    /** The Bench closeness strip (the signal that climbs as a run nears a split). */
    ClosenessAndRun,

    /** The Puzzles mode filter pills. */
    DocketModes,

    /** The AI Lab provider status pill. */
    LabProvider,

    /** The Bench top-bar Hint, `⌘K` and `⋯` cluster. */
    TopBarTools,

    /** The Bench spec and code column. */
    SpecAndCode,

    /** The Bench Trace drawer bar (Trace, Results and Proof tabs, the outputs and the toggle). */
    TraceDrawer,

    /** The Puzzles Daily Puzzle card. */
    DocketDaily,

    /** The Puzzles preview pane (the selected puzzle, with Solve and the bot match). */
    DocketPreview,

    /** The Progress current rating and its history chart. */
    LedgerRating,

    /** The Progress Proof Cards section. */
    LedgerProofs,

    /** The AI Lab Bug Hunter and Puzzle Creator cards. */
    LabAgents,

    /** The AI Lab bundled runs shelf. */
    LabReplays,

    // ── Trace Replay ──

    /** The Trace timeline scrubber and its playback controls. */
    ReplayTimeline,

    /** The Trace lanes, one per code version. */
    ReplayLanes,

    /** The Root Cause slice toggle and its summary. */
    ReplaySlice,

    /** The Variables (watch) panel with its What-If fork. */
    ReplayWatch,

    // ── Compare & Vote ──

    /** The Compare & Vote search (fuzz) bar. */
    RulingsFuzzBar,

    /** The options still in and ruled out. */
    RulingsSurvivors,

    /** The voting card deck. */
    RulingsDeck,

    /** The Compare & Vote Export Tests action. */
    RulingsExport,

    // ── Export Tests (Distill) ──

    /** The Export Tests coverage grid. */
    DistillMatrix,

    /** The generated kotlin.test source. */
    DistillSource,

    /** The Copy, Save .kt and Export again actions. */
    DistillActions,

    // ── Stress Test (Tunnel) ──

    /** The Stress Test input pattern list. */
    TunnelFamilies,

    /** The Stress Test step-count plot. */
    TunnelPlot,

    /** The Stress Test verdict and Auto-Hunt. */
    TunnelVerdict,

    // ── Version History (Lineage) ──

    /** The Version History pairs-separated counter. */
    LineageProgress,

    /** The Version History pair list. */
    LineagePairs,

    // ── Match vs Bot (Bout) ──

    /** The Match vs Bot opponent strip. */
    BoutOpponent,

    // ── Progress ──

    /** The Progress bug type mastery section. */
    LedgerMastery,

    /** The Progress saved test suites section. */
    LedgerSuites,

    // ── Results (Debrief) ──

    /** The Results rating change and efficiency. */
    DebriefRating,

    /** The Results counterexample comparison. */
    DebriefWitness,

    /** The Results action row (Save Proof, Open Trace, Export Tests and more). */
    DebriefActions,

    // ── Proof Card (Capsule) ──

    /** The Proof Card and its verification status. */
    CapsuleCard,

    /** The Proof Card import field and file picker. */
    CapsuleImport,

    // ── Agent run ──

    /** The Koog agent strategy graph of a run. */
    AgentGraph,

    /** An agent run's Replay / Run Live bar. */
    AgentReplayBar,

    /** An agent run's inputs tried. */
    AgentProbes,

    /** An agent run's transcript. */
    AgentTranscript,

    // ── Puzzle Creator (Foundry) ──

    /** The Puzzle Creator puzzle form. */
    FoundryForm,

    /** The Puzzle Creator strategy graph. */
    FoundryGraph,

    /** The Puzzle Creator generated options. */
    FoundryVariants,

    // ── Telemetry ──

    /** The Telemetry recording opt-in. */
    TelemetryOptIn,

    /** The Telemetry JSONL export actions. */
    TelemetryExport,

    // ── Import & Thesis Export ──

    /** The puzzle dataset import picker. */
    ImportCases,

    /** The import summary. */
    ImportSummary,
}

/**
 * Where each [TourAnchorId] sits right now, in root coordinates. [bounds] is clipped by every ancestor (a scrolled list
 * hides part of it); [fullBounds] is the anchor's whole unclipped box, so the tour can tell how much of it is showing.
 *
 * Every write comes from a layout callback and stores only a changed value, so nothing reads or writes these maps per
 * frame while the tour is closed. Each entry remembers its owner: a screen leaving composition removes only its own
 * anchor, never one an incoming screen registered for the same id.
 *
 * The registry can also [reveal] an anchor that sits below the fold: every [tourAnchor] registers a
 * [BringIntoViewRequester] (which scrolls any `verticalScroll` parent), and a lazy list whose off-screen items are not
 * composed yet registers a scroller ([registerScroller]) that scrolls the owning item into composition first.
 */
@Stable
class TourAnchorRegistry {
    private val bounds: SnapshotStateMap<TourAnchorId, Rect> = mutableStateMapOf()
    private val fullBounds: SnapshotStateMap<TourAnchorId, Rect> = mutableStateMapOf()
    private val owners = mutableMapOf<TourAnchorId, Any>()
    private val requesters: SnapshotStateMap<TourAnchorId, OwnedRequester> = mutableStateMapOf()
    private val scrollers = mutableMapOf<Any, suspend (TourAnchorId) -> Boolean>()

    /** The clipped bounds of [id] in root coordinates, or null while nothing on screen carries it. */
    operator fun get(id: TourAnchorId): Rect? = bounds[id]

    /** The unclipped bounds of [id] in root coordinates, or null while nothing on screen carries it. */
    fun fullBoundsOf(id: TourAnchorId): Rect? = fullBounds[id]

    fun register(id: TourAnchorId, rect: Rect, full: Rect = rect, owner: Any = id) {
        owners[id] = owner
        if (bounds[id] != rect) bounds[id] = rect
        if (fullBounds[id] != full) fullBounds[id] = full
    }

    /** Removes [id] (its bounds and its requester); with an [owner], only what that owner still holds. */
    fun unregister(id: TourAnchorId, owner: Any? = null) {
        if (owner == null || requesters[id]?.owner === owner) requesters.remove(id)
        if (owner != null && owners[id] !== owner) return
        owners.remove(id)
        bounds.remove(id)
        fullBounds.remove(id)
    }

    /** Lets [reveal] scroll [id] into view through [requester] while [owner] holds it. */
    fun registerRequester(id: TourAnchorId, requester: BringIntoViewRequester, owner: Any) {
        requesters[id] = OwnedRequester(owner, requester)
    }

    /** Whether a composed element carrying [id] can be brought into view. */
    fun hasRequester(id: TourAnchorId): Boolean = requesters[id] != null

    /**
     * Registers [scrollTo] for [owner] (a lazy list): given an anchor, it scrolls the item that carries it into
     * composition and returns true, or returns false when the anchor is not one of its own.
     */
    fun registerScroller(owner: Any, scrollTo: suspend (TourAnchorId) -> Boolean) {
        scrollers[owner] = scrollTo
    }

    fun unregisterScroller(owner: Any) {
        scrollers.remove(owner)
    }

    /**
     * Scrolls [id] into view: the registered scrollers run first (the first that owns [id] scrolls its lazy item into
     * composition), then the anchor's own requester brings it fully into view inside every scrolling parent. Waits up to
     * [settleMillis] for a requester that has not been composed yet (a screen the tour just switched to). Returns
     * whether anything could act on [id].
     */
    suspend fun reveal(id: TourAnchorId, settleMillis: Long = REVEAL_SETTLE_MS): Boolean {
        var scrolled = false
        for (scrollTo in scrollers.values.toList()) {
            if (scrollTo(id)) {
                scrolled = true
                break
            }
        }
        val requester = requesters[id]?.requester
            ?: withTimeoutOrNull(settleMillis) { snapshotFlow { requesters[id]?.requester }.filterNotNull().first() }
        requester?.bringIntoView()
        return scrolled || requester != null
    }

    private class OwnedRequester(val owner: Any, val requester: BringIntoViewRequester)
}

/** How long [TourAnchorRegistry.reveal] waits for an anchor's screen to compose it. */
const val REVEAL_SETTLE_MS = 1_500L

/** The app root's [TourAnchorRegistry]; null outside it (previews and screen tests), where [tourAnchor] does nothing. */
val LocalTourRegistry = staticCompositionLocalOf<TourAnchorRegistry?> { null }

/** Whether the guided tour is running: screens close their own popovers and leave keyboard focus to the tour. */
val LocalTourActive = compositionLocalOf { false }

/**
 * Records this element's bounds as [id] for the guided tour while it is composed, and registers a
 * [BringIntoViewRequester] so the tour can scroll it into view inside any scrolling parent. A no-op without a registry.
 */
fun Modifier.tourAnchor(id: TourAnchorId): Modifier = composed {
    val registry = LocalTourRegistry.current ?: return@composed Modifier
    val owner = remember { Any() }
    val requester = remember { BringIntoViewRequester() }
    DisposableEffect(registry, id) {
        registry.registerRequester(id, requester, owner)
        onDispose { registry.unregister(id, owner) }
    }
    Modifier.bringIntoViewRequester(requester).onGloballyPositioned { coordinates ->
        val full = Rect(coordinates.positionInRoot(), coordinates.size.toSize())
        registry.register(id, coordinates.boundsInRoot(), full, owner)
    }
}

/**
 * Registers [scrollTo] with the root's [TourAnchorRegistry] while this composable is in composition (a lazy-list
 * screen whose below-the-fold anchors are not composed until scrolled to). A no-op without a registry.
 */
@Composable
fun TourScroller(scrollTo: suspend (TourAnchorId) -> Boolean) {
    val registry = LocalTourRegistry.current ?: return
    val latest by rememberUpdatedState(scrollTo)
    DisposableEffect(registry) {
        val owner = Any()
        registry.registerScroller(owner) { id -> latest(id) }
        onDispose { registry.unregisterScroller(owner) }
    }
}

/**
 * The part of an anchor worth spotlighting inside [viewport], or null when the tour should center its card instead: no
 * anchor, a visible part under [minSize] px on either side, or less than [minVisibleFraction] of the whole anchor
 * showing. [clipped] and [full] are in the same coordinates as [viewport].
 */
fun visibleSpotlight(
    clipped: Rect?,
    full: Rect?,
    viewport: Rect,
    minSize: Float = MIN_SPOTLIGHT_PX,
    minVisibleFraction: Float = MIN_VISIBLE_FRACTION,
): Rect? {
    if (clipped == null) return null
    val inView = clipped.intersect(viewport)
    if (inView.width < minSize || inView.height < minSize) return null
    val whole = full ?: clipped
    val area = whole.width * whole.height
    if (area <= 0f) return null
    return if (inView.width * inView.height / area < minVisibleFraction) null else inView
}

const val MIN_SPOTLIGHT_PX = 16f
const val MIN_VISIBLE_FRACTION = 0.6f
