package dev.counterproof.app.presentation.screens.bench

import androidx.compose.runtime.Composable
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.closeness_line
import dev.counterproof.app.generated.resources.gauge_budget
import dev.counterproof.app.generated.resources.gauge_gate
import dev.counterproof.app.generated.resources.mode_compare
import dev.counterproof.app.generated.resources.mode_find_bug
import dev.counterproof.app.generated.resources.mode_stress
import dev.counterproof.app.generated.resources.mode_versions
import dev.counterproof.app.generated.resources.solve_buggy_code
import dev.counterproof.app.generated.resources.solve_expected
import dev.counterproof.app.generated.resources.solve_status_bug_found
import dev.counterproof.app.generated.resources.solve_status_close
import dev.counterproof.app.generated.resources.solve_status_cold
import dev.counterproof.app.generated.resources.solve_status_counterexample
import dev.counterproof.app.generated.resources.solve_status_invalid
import dev.counterproof.app.generated.resources.solve_status_minimal
import dev.counterproof.app.generated.resources.solve_status_shrinking
import dev.counterproof.app.generated.resources.solve_status_warmer
import dev.counterproof.app.presentation.components.studio.CodeLineHighlight
import dev.counterproof.app.presentation.components.studio.CodeLineUi
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * The single warm-white action of the Solve dock, morphing with progress (North Star Phase 2): `Run` while hunting,
 * `Shrink` once a bug is found and can be reduced, `Save Proof` once a counterexample is stored. Compare & Vote and
 * Stress Test cases point at their own panels instead.
 */
enum class SolveCta { Run, Shrinking, Shrink, SaveProof, OpenVotes, OpenBenchmark }

/**
 * The outputs differ on the input on the builder right now: the last commit split and the live reading still agrees,
 * so editing a fresh input turns the dock back to `Run`.
 */
val BenchUiState.bugFound: Boolean get() = split != null && gauge.split

/**
 * The dock's primary action for this state. [phone] points Compare & Vote and Stress Test at their pushed panels. In a
 * match vs a bot ([inBout]) the dock always runs the input (the only move that spends a turn), whatever the mode.
 */
fun BenchUiState.solveCta(phone: Boolean, inBout: Boolean = false): SolveCta = when {
    inBout -> SolveCta.Run
    phone && isArbitrate -> SolveCta.OpenVotes
    phone && isStress -> SolveCta.OpenBenchmark
    busy == BenchBusy.Reducing -> SolveCta.Shrinking
    !bugFound -> SolveCta.Run
    canReduce -> SolveCta.Shrink
    witness != null -> SolveCta.SaveProof
    else -> SolveCta.Run
}

/** `Results` is earned once this Solve concluded a session (there is something to show). */
val BenchUiState.hasResults: Boolean get() = lastSessionId != null

/** The 1-based line the code views centre on: the trace playhead, else the live checkpoint, else the mismatch. */
fun BenchUiState.codeFocusLine(): Int? {
    trace?.playheadLine(selectedLane)?.let { if (it > 0) return it }
    if (gauge.gateLane == selectedLane) gauge.gateLine?.let { return it }
    split?.line?.takeIf { split.laneA == selectedLane || split.laneB == selectedLane }?.let { return it }
    return null
}

/** A [size]-line window of [lineCount] lines centred on [focus] (1-based, inclusive); the top when [focus] is null. */
fun codeWindow(lineCount: Int, focus: Int?, size: Int = 4): IntRange {
    if (lineCount <= 0) return IntRange.EMPTY
    if (lineCount <= size) return 1..lineCount
    val centre = (focus ?: 1).coerceIn(1, lineCount)
    val first = (centre - (size - 1) / 2 - 1).coerceIn(1, lineCount - size + 1)
    return first until first + size
}

/**
 * The selected implementation's lines as [CodeLineUi]s for [range] (all lines when null): the focus line Active (or
 * Mismatch on the mismatch line, Root Cause inside the Root Cause slice), heat from the trace, `N×` run counts.
 */
fun BenchUiState.codeLines(range: IntRange? = null): List<CodeLineUi> {
    val lane = lanes.getOrNull(selectedLane) ?: return emptyList()
    if (lane.lines.isEmpty()) return emptyList()
    val focus = codeFocusLine()
    val counts = trace?.lane(selectedLane)?.lineCounts.orEmpty()
    val slice = trace?.slice?.takeIf { it.enabled && it.lane == selectedLane }?.lines
    val mismatch = split?.line?.takeIf { bugFound && (split.laneA == selectedLane || split.laneB == selectedLane) }
    val shown = range ?: 1..lane.lines.size
    return shown.mapNotNull { n ->
        val text = lane.lines.getOrNull(n - 1) ?: return@mapNotNull null
        val heat = lane.lineHeat.getOrNull(n - 1) ?: 0f
        val highlight = when {
            n == focus && n == mismatch -> CodeLineHighlight.Mismatch
            n == focus -> CodeLineHighlight.Active
            slice != null && n in slice -> CodeLineHighlight.RootCause
            heat >= HEAT_HIGH -> CodeLineHighlight.HeatHigh
            heat > 0f && counts.isNotEmpty() -> CodeLineHighlight.HeatLow
            else -> CodeLineHighlight.None
        }
        CodeLineUi(n, text, highlight, counts[n]?.let { "$it×" })
    }
}

private const val HEAT_HIGH = 0.85f

/** Closeness as a whole percent (a found bug is 100). */
val BenchUiState.closenessPercent: Int
    get() = if (bugFound) 100 else (gauge.proximity.coerceIn(0f, 1f) * 100).roundToInt()

/** The user-facing name of an implementation: `Buggy Code` / `Expected` for the two roles, else its own label. */
@Composable
fun laneDisplayName(lane: LaneUi): String = when (lane.role) {
    LaneRole.SUSPECT -> stringResource(Res.string.solve_buggy_code)
    LaneRole.REFERENCE -> stringResource(Res.string.solve_expected)
    else -> lane.label
}

/**
 * Whether a Match vs Bot is offered on a puzzle of this mode: only Find the Bug and Version History. Compare & Vote is
 * ruled rather than probed, and Stress Test is judged in the Open Benchmark / Wind Tunnel, not turn by turn.
 */
fun offersBotMatch(claim: ClaimKind?): Boolean = claim == ClaimKind.REFUTE || claim == ClaimKind.LINEAGE

/** The puzzle mode's name: Find the Bug, Compare & Vote, Stress Test, Version History. */
fun modeName(claim: ClaimKind): StringResource = when (claim) {
    ClaimKind.ARBITRATE -> Res.string.mode_compare
    ClaimKind.STRESS -> Res.string.mode_stress
    ClaimKind.LINEAGE -> Res.string.mode_versions
    else -> Res.string.mode_find_bug
}

/**
 * The closeness status line: `Bug found!`, `Close! · line 12`, `Warmer`, a shrink in progress, the stored minimal input,
 * or the rule an invalid input breaks. [detailed] (Desktop) adds `Checkpoint 1 of 3`.
 */
@Composable
fun closenessStatus(state: BenchUiState, detailed: Boolean): ClosenessStatus {
    val gauge = state.gauge
    state.contractMessage?.let { return ClosenessStatus(stringResource(Res.string.solve_status_invalid, it), null) }
    if (gauge.targetKind == TargetKind.Contract) {
        return ClosenessStatus(stringResource(Res.string.solve_status_invalid, gauge.gateText.orEmpty()), null)
    }
    val reduction = state.reduction
    if (state.busy == BenchBusy.Reducing && reduction != null) {
        return ClosenessStatus(stringResource(Res.string.solve_status_shrinking, reduction.fromElements, reduction.toElements), null)
    }
    val witness = state.witness
    if (state.bugFound && witness != null) {
        val res = if (witness.minimal) Res.string.solve_status_minimal else Res.string.solve_status_counterexample
        return ClosenessStatus(stringResource(res, witness.minimalText), null, hit = true)
    }
    if (state.bugFound) return ClosenessStatus(stringResource(Res.string.solve_status_bug_found), null, hit = true)
    if (gauge.targetKind == TargetKind.Budget) {
        return ClosenessStatus(stringResource(Res.string.gauge_budget, "${state.closenessPercent}%"), null)
    }
    val head = when {
        gauge.proximity >= CLOSE -> stringResource(Res.string.solve_status_close)
        gauge.proximity >= WARMER -> stringResource(Res.string.solve_status_warmer)
        else -> stringResource(Res.string.solve_status_cold)
    }
    val parts = buildList {
        if (detailed && gauge.gateCount > 1) add(stringResource(Res.string.gauge_gate, (gauge.gateIndex + 1).coerceAtMost(gauge.gateCount), gauge.gateCount))
        if (gauge.gateText != null) gauge.gateLine?.let { add(stringResource(Res.string.closeness_line, it)) }
    }
    return ClosenessStatus(head, parts.joinToString(" · ").ifEmpty { null }, close = gauge.proximity >= CLOSE)
}

/** [head] (`Close!`, coloured when [close] or [hit]) and the quieter [detail] (`line 12`). */
data class ClosenessStatus(val head: String, val detail: String?, val close: Boolean = false, val hit: Boolean = false) {
    val text: String get() = if (detail == null) head else "$head · $detail"
}

private const val CLOSE = 0.6f
private const val WARMER = 0.25f

/** The display label of a revision pair strip item: `v1`, `v2`, … */
fun versionLabel(index: Int): String = "v${index + 1}"

/** Whether the selected lane is shown as a hidden Expected implementation. */
val LaneUi.isHidden: Boolean get() = sealed && lines.isEmpty()
