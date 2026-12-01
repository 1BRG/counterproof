package dev.counterproof.app.presentation.screens.bench

import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.engine.slice.InputRef
import dev.counterproof.app.presentation.components.replay.TraceAction
import dev.counterproof.app.presentation.components.replay.TraceUi
import dev.counterproof.app.presentation.navigation.AppWindowClass

/**
 * The Bench screen (blueprint Section 7.1). Arbitrate cases are fuzzed and ruled in the Rulings (the Inspector's
 * Rulings tab on Expanded, a pushed route otherwise); the Bench shows their struck lanes live from Room. Stress cases
 * are swept in the Wind Tunnel (the Inspector's Tunnel tab on Expanded, a pushed route otherwise).
 */
data class BenchUiState(
    val loading: Boolean = true,
    val case: CaseHeaderUi? = null,
    val lanes: List<LaneUi> = emptyList(),
    val selectedLane: Int = 0,
    val params: List<ParamUi> = emptyList(),
    val selectedParam: Int = 0,
    val gauge: GaugeUi = GaugeUi(),
    val contractMessage: String? = null,
    val outputs: List<OutputChipUi> = emptyList(),
    val split: SplitUi? = null,
    val history: List<AttemptChipUi> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val reduction: ReductionUi? = null,
    /** The committed probe's forensic recording (Epic 6); null before the first commit or for an Out of Contract probe. */
    val trace: TraceUi? = null,
    val witness: WitnessUi? = null,
    val ghost: GhostUi? = null,
    val panel: BenchPanel = BenchPanel.Probe,
    val inspector: InspectorTab = InspectorTab.Trace,
    val rigor: RatingUi = RatingUi(),
    val revealsLeft: Int = 1,
    val busy: BenchBusy = BenchBusy.Idle,
    /** A committed witness of this session has not been reduced yet. */
    val canReduce: Boolean = false,
    val reduceMotion: Boolean = false,
    /** Why the open case could not be shown (missing or not compiling). */
    val error: String? = null,
    /** The session the Debrief shows: set when this Bench concluded one, or when the Inspector was asked to show one. */
    val lastSessionId: String? = null,
    /** The concluded session's headline numbers, for the dock's Debrief row. */
    val debrief: DebriefSummaryUi? = null,
    /** The capsule the Inspector's Capsule tab shows (sealed here, or requested through the Inspector router). */
    val lastCapsuleId: String? = null,
    /** A Lineage case opened from the Lineage screen: the pair `(S_i, S_i+1)` being separated; null = any pair. */
    val lineagePair: Int? = null,
    /** The Hint popover's one-tap brush, chosen for one parameter of one probe; null until the Hint asks for it. */
    val hintBrush: HintBrushUi? = null,
    /**
     * The gauge shows the last Run and the input on the builder has changed since. Only a match vs a bot sets it: there
     * closeness is never read live, so dragging to 100 % cannot find the bug for free.
     */
    val gaugeStale: Boolean = false,
) {
    /** Seal needs a stored witness and an idle Bench. */
    val canSeal: Boolean get() = witness != null && busy == BenchBusy.Idle

    /** The open case is fuzzed and ruled rather than probed by hand. */
    val isArbitrate: Boolean get() = case?.claim == ClaimKind.ARBITRATE

    /** The open case is a Stress claim: its budget is judged in the Wind Tunnel. */
    val isStress: Boolean get() = case?.claim == ClaimKind.STRESS

    /** A Match vs Bot is offered on the open case: Find the Bug and Version History only ([offersBotMatch]). */
    val supportsBotMatch: Boolean get() = offersBotMatch(case?.claim)

    /** The open case is a Lineage claim: each adjacent pair of revisions must be separated (the Lineage screen). */
    val isLineage: Boolean get() = case?.claim == ClaimKind.LINEAGE

    /** "S1 zero seed → S2 prefix only" for a focused Lineage pair; null otherwise. */
    val lineagePairText: String?
        get() {
            val p = lineagePair ?: return null
            val a = lanes.getOrNull(p) ?: return null
            val b = lanes.getOrNull(p + 1) ?: return null
            return "${a.label} → ${b.label}"
        }

    /** No case is open and nothing is loading. */
    val isEmpty: Boolean get() = !loading && case == null && error == null

    /** The lanes drawn in the Source pane and the outputs row. */
    val visibleLanes: List<LaneUi> get() = lanes.filter { it.visible }

    val canRun: Boolean get() = case != null && busy == BenchBusy.Idle

    /** The input elements the Slice names, outlined in the Structure Builder while the Slice is on. */
    val builderHighlight: Set<InputRef>
        get() = trace?.slice?.takeIf { it.enabled }?.inputs?.toSet() ?: emptySet()
}

data class CaseHeaderUi(
    val id: String,
    val title: String,
    val statement: String,
    val claim: ClaimKind,
    val family: String,
    val resilience: Int,
    val closed: Boolean,
)

/** One lane. A sealed lane carries no [lines] until its case is closed. */
data class LaneUi(
    val index: Int,
    val label: String,
    val role: LaneRole,
    val sealed: Boolean,
    val struck: Boolean = false,
    val visible: Boolean = true,
    val lines: List<String> = emptyList(),
    /** Execution count per line, normalised to 0..1 (Epic 6 fills it from the trace). */
    val lineHeat: List<Float> = emptyList(),
)

data class BrushUi(val id: String, val label: String)

/**
 * The brush the Hint offers for parameter [param] of [probe]: a valid setup that does not split (never the answer).
 * [brushId] and [label] are null when no brush qualifies, and the popover then shows no Apply button.
 */
data class HintBrushUi(val param: Int, val probe: Probe, val brushId: String?, val label: String?)

data class ParamUi(
    val name: String,
    val type: ParamType,
    val value: ProbeValue,
    /** The largest element count the touch builder offers. */
    val builderMax: Int? = null,
    val brushes: List<BrushUi> = emptyList(),
)

data class GaugeUi(
    val proximity: Float = 0f,
    val gateIndex: Int = 0,
    val gateCount: Int = 1,
    /** Null for a sealed lane's gate until a Reveal is spent. */
    val gateText: String? = null,
    val gateLane: Int? = null,
    val gateLine: Int? = null,
    val targetKind: TargetKind = TargetKind.Frontier,
    val split: Boolean = false,
    val valid: Boolean = true,
    /** The device is too slow for full Gauge fuel; the reading runs at half fuel. */
    val coarse: Boolean = false,
)

data class OutputChipUi(val lane: Int, val text: String, val isTrap: Boolean, val block: Int)

/**
 * A split. Once a trace is recorded, [step], [line], [laneA] and [laneB] place the first state divergence on the
 * Execution lanes and the timeline (null for an unaligned pair, or before recording).
 */
data class SplitUi(
    val kind: SplitKind,
    val text: String,
    val step: Long? = null,
    val line: Int? = null,
    val laneA: Int? = null,
    val laneB: Int? = null,
) {
    /** The marker's flag: "line 6: took different branches", "line 4: mid = -1 vs 1". */
    val flag: String
        get() {
            val l = line ?: return text
            val suffix = " at line $l"
            return if (text.endsWith(suffix)) "line $l: ${text.removeSuffix(suffix)}" else "line $l: $text"
        }
}

data class AttemptChipUi(val ordinal: Int, val grade: AttemptGrade?, val proximity: Float, val isCurrent: Boolean)

/** A reduction in progress or just finished: the frame on screen and the one before it. */
data class ReductionUi(
    val probe: Probe,
    val previous: Probe?,
    val pass: String,
    val fromElements: Int,
    val toElements: Int,
    val evaluations: Int,
    val frame: Int,
    val done: Boolean = false,
    val minimal: Boolean = false,
)

/** The witness stored for this session. */
data class WitnessUi(
    val id: String,
    val foundElements: Int,
    val minimalElements: Int,
    val minimal: Boolean,
    val minimalText: String,
)

data class GhostUi(val text: String)

/** A concluded session in one line: "Efficiency 83 · Rigor 1500 → 1562". Ratings are null when it was not rated. */
data class DebriefSummaryUi(
    val sessionId: String,
    val efficiency: Int?,
    val ratingBefore: Int?,
    val ratingAfter: Int?,
    val band: String?,
) {
    val rigorText: String? get() = if (ratingBefore != null && ratingAfter != null) "$ratingBefore → $ratingAfter" else null
}

data class RatingUi(val rating: Int = 1500, val deviation: Int = 350)

enum class BenchPanel { Source, Probe, Trace }

enum class InspectorTab { Trace, Debrief, Rulings, Tunnel, Capsule }

enum class BenchBusy { Idle, Running, Reducing, Sealing }

enum class HapticKind { GateTick, SplitConfirm, ContractReject }

sealed interface BenchUiEvent {
    /** While dragging: the Gauge only. */
    data class ProbeChanged(val param: Int, val value: ProbeValue) : BenchUiEvent

    /** On release: run, store, grade. */
    data object ProbeCommitted : BenchUiEvent

    /** The Hint popover is showing for parameter [param]: choose its one-tap brush for the current probe. */
    data class HintRequested(val param: Int) : BenchUiEvent

    data class BrushApplied(val param: Int, val brushId: String) : BenchUiEvent
    data class ParamSelected(val index: Int) : BenchUiEvent
    data class LaneSelected(val index: Int) : BenchUiEvent
    data class LaneVisibilityToggled(val index: Int) : BenchUiEvent
    data class HistorySelected(val ordinal: Int) : BenchUiEvent
    data class PanelSelected(val panel: BenchPanel) : BenchUiEvent
    data class InspectorSelected(val tab: InspectorTab) : BenchUiEvent
    data object Undo : BenchUiEvent
    data object Redo : BenchUiEvent
    data object RunPressed : BenchUiEvent
    data object ReducePressed : BenchUiEvent

    /**
     * Seals the stored witness as a proof capsule. On [AppWindowClass.Expanded] the Inspector's Capsule tab shows it;
     * otherwise [BenchEffect.OpenCapsule] pushes the Capsule route.
     */
    data class SealPressed(val windowClass: AppWindowClass = AppWindowClass.Compact) : BenchUiEvent
    data object RevealGate : BenchUiEvent

    /** Ctrl+O: open the Capsule screen in Import mode ([BenchEffect.OpenCapsule] with an empty id). */
    data object ImportCapsule : BenchUiEvent

    /** Ctrl+E: open the Telemetry screen (export and the raw log), [BenchEffect.OpenTelemetry]. */
    data object OpenTelemetry : BenchUiEvent

    /**
     * F on an Arbitrate case: asks the case's Rulings (the single owner of the live fuzzer) to start or pause, and shows
     * them: the Inspector's Rulings tab on [AppWindowClass.Expanded], otherwise [BenchEffect.OpenRulings].
     */
    data class ToggleFuzz(val windowClass: AppWindowClass = AppWindowClass.Compact) : BenchUiEvent

    /** The dock's "Open Rulings" on an Arbitrate case: the Rulings tab on Expanded, else [BenchEffect.OpenRulings]. */
    data class OpenRulings(val windowClass: AppWindowClass = AppWindowClass.Compact) : BenchUiEvent

    /** The dock's "Open Lineage" on a Lineage case: [BenchEffect.OpenLineage] (always pushed). */
    data object OpenLineage : BenchUiEvent

    /** The dock's "Open Wind Tunnel" on a Stress case: the Tunnel tab on Expanded, else [BenchEffect.OpenTunnel]. */
    data class OpenTunnel(val windowClass: AppWindowClass = AppWindowClass.Compact) : BenchUiEvent

    /**
     * Opens Trace Replay: on [AppWindowClass.Expanded] the Inspector's Trace tab; otherwise the full Replay route of the
     * stored witness, or the Trace panel when there is none.
     */
    data class OpenReplay(val windowClass: AppWindowClass = AppWindowClass.Compact) : BenchUiEvent

    // ── Trace Replay (Epic 6) ──
    data class TraceSeek(val step: Long) : BenchUiEvent
    data class TraceStepBy(val delta: Int) : BenchUiEvent
    data object TraceJumpToSplit : BenchUiEvent
    data object TraceToggleSlice : BenchUiEvent
    data object TraceTogglePlay : BenchUiEvent
    data object TraceCycleSpeed : BenchUiEvent
    data class TraceHoverVar(val name: String?) : BenchUiEvent
    data class TraceFork(val lane: Int, val slot: Int, val name: String, val newValue: Long) : BenchUiEvent
    data object TraceClearFork : BenchUiEvent

    /**
     * Shows the last concluded session's Debrief: the Inspector tab on [AppWindowClass.Expanded], otherwise
     * [BenchEffect.OpenDebrief] (the modal sheet).
     */
    data class OpenDebrief(val windowClass: AppWindowClass = AppWindowClass.Compact) : BenchUiEvent
    data object GhostSkipped : BenchUiEvent
    data object AbandonCase : BenchUiEvent
}

/** One-off effects, delivered through a channel. */
sealed interface BenchEffect {
    data class Haptic(val kind: HapticKind) : BenchEffect

    /** A session concluded (or the dock's Debrief row was tapped) on Compact or Medium: show the Debrief sheet. */
    data class OpenDebrief(val sessionId: String) : BenchEffect

    /** Push the Capsule route; an empty [capsuleId] opens it in Import mode. */
    data class OpenCapsule(val capsuleId: String) : BenchEffect

    /** Push the Telemetry route (Ctrl+E). */
    data object OpenTelemetry : BenchEffect

    /** Push the Replay route for [witnessId], with the playhead on [initialStep] when it is set. */
    data class OpenReplay(val witnessId: String, val initialStep: Long? = null) : BenchEffect

    /** Push the Rulings route of [caseId] (Compact and Medium, or a case that is not the Bench's). */
    data class OpenRulings(val caseId: String) : BenchEffect

    /** Push the Wind Tunnel route of [caseId] (Compact and Medium, or a case that is not the Bench's). */
    data class OpenTunnel(val caseId: String) : BenchEffect

    /** Push the Lineage route of [caseId]. */
    data class OpenLineage(val caseId: String) : BenchEffect
    data class Message(val text: String) : BenchEffect
}

/** A trace component's action as a Bench event (lane selection goes through [BenchUiEvent.LaneSelected]). */
fun TraceAction.toBenchEvent(): BenchUiEvent = when (this) {
    is TraceAction.Seek -> BenchUiEvent.TraceSeek(step)
    is TraceAction.StepBy -> BenchUiEvent.TraceStepBy(delta)
    TraceAction.JumpToSplit -> BenchUiEvent.TraceJumpToSplit
    TraceAction.ToggleSlice -> BenchUiEvent.TraceToggleSlice
    TraceAction.TogglePlay -> BenchUiEvent.TraceTogglePlay
    TraceAction.CycleSpeed -> BenchUiEvent.TraceCycleSpeed
    is TraceAction.SelectLane -> BenchUiEvent.LaneSelected(index)
    is TraceAction.HoverVar -> BenchUiEvent.TraceHoverVar(name)
    is TraceAction.Fork -> BenchUiEvent.TraceFork(lane, slot, name, newValue)
    TraceAction.ClearFork -> BenchUiEvent.TraceClearFork
}
