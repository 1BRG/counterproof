package dev.counterproof.app.presentation.screens.bench

import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.proximity.TargetKind

/** The Bench screen (blueprint Section 7.1). `trace` (Epic 6) and `fuzz` (Epic 8) join when their engines land. */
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
) {
    /** No case is open and nothing is loading. */
    val isEmpty: Boolean get() = !loading && case == null && error == null

    /** The lanes drawn in the Source pane and the outputs row. */
    val visibleLanes: List<LaneUi> get() = lanes.filter { it.visible }

    val canRun: Boolean get() = case != null && busy == BenchBusy.Idle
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

data class SplitUi(val kind: SplitKind, val text: String)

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

    /** Epic 7 (capsules). */
    data object SealPressed : BenchUiEvent
    data object RevealGate : BenchUiEvent

    /** Epic 8 (Arbitrate fuzzer). */
    data object ToggleFuzz : BenchUiEvent

    /** Epic 6 (Replay). */
    data object OpenReplay : BenchUiEvent

    /** Epic 7 (Debrief). */
    data object OpenDebrief : BenchUiEvent
    data object GhostSkipped : BenchUiEvent
    data object AbandonCase : BenchUiEvent
}

/** One-off effects, delivered through a channel. */
sealed interface BenchEffect {
    data class Haptic(val kind: HapticKind) : BenchEffect
    data class OpenDebrief(val sessionId: String) : BenchEffect
    data class OpenCapsule(val capsuleId: String) : BenchEffect
    data class Message(val text: String) : BenchEffect
}
