package dev.counterproof.app.presentation.components.guide

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize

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
 */
@Stable
class TourAnchorRegistry {
    private val bounds: SnapshotStateMap<TourAnchorId, Rect> = mutableStateMapOf()
    private val fullBounds: SnapshotStateMap<TourAnchorId, Rect> = mutableStateMapOf()
    private val owners = mutableMapOf<TourAnchorId, Any>()

    /** The clipped bounds of [id] in root coordinates, or null while nothing on screen carries it. */
    operator fun get(id: TourAnchorId): Rect? = bounds[id]

    /** The unclipped bounds of [id] in root coordinates, or null while nothing on screen carries it. */
    fun fullBoundsOf(id: TourAnchorId): Rect? = fullBounds[id]

    fun register(id: TourAnchorId, rect: Rect, full: Rect = rect, owner: Any = id) {
        owners[id] = owner
        if (bounds[id] != rect) bounds[id] = rect
        if (fullBounds[id] != full) fullBounds[id] = full
    }

    /** Removes [id]; with an [owner], only when that owner still holds it. */
    fun unregister(id: TourAnchorId, owner: Any? = null) {
        if (owner != null && owners[id] !== owner) return
        owners.remove(id)
        bounds.remove(id)
        fullBounds.remove(id)
    }
}

/** The app root's [TourAnchorRegistry]; null outside it (previews and screen tests), where [tourAnchor] does nothing. */
val LocalTourRegistry = staticCompositionLocalOf<TourAnchorRegistry?> { null }

/** Whether the guided tour is running: screens close their own popovers and leave keyboard focus to the tour. */
val LocalTourActive = compositionLocalOf { false }

/** Records this element's bounds as [id] for the guided tour while it is composed. A no-op without a registry. */
fun Modifier.tourAnchor(id: TourAnchorId): Modifier = composed {
    val registry = LocalTourRegistry.current ?: return@composed Modifier
    val owner = remember { Any() }
    DisposableEffect(registry, id) { onDispose { registry.unregister(id, owner) } }
    Modifier.onGloballyPositioned { coordinates ->
        val full = Rect(coordinates.positionInRoot(), coordinates.size.toSize())
        registry.register(id, coordinates.boundsInRoot(), full, owner)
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
