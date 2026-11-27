package dev.counterproof.app.presentation.screens.bench

import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.proximity.TargetKind
import dev.counterproof.app.presentation.components.common.VisibleSource
import dev.counterproof.app.presentation.screens.replay.ReplayPreviewData

/** Fixtures for `@Preview`s, store screenshots and headless UI tests (blueprint Section 7.2). */
object BenchPreviewData {
    private val longestRunSuspect = """
        fun solve(a: IntArray): Int {
            var best = 1
            var run = 1
            for (i in 1 until a.size) {
                //@target a[i] == a[i - 1]
                if (a[i] >= a[i - 1]) {
                    run++
                } else {
                    run = 1
                }
                best = maxOf(best, run)
            }
            return best
        }
    """.trimIndent().let { VisibleSource.of(it).lines } // as the ViewModel shows it: never a `//@target` directive

    private val longestRunHeader = CaseHeaderUi(
        id = "longest-run",
        title = "Longest increasing run",
        statement = "Return the length of the longest strictly increasing run.",
        claim = ClaimKind.REFUTE,
        family = "duplicates",
        resilience = 950,
        closed = false,
    )

    private val refuteLanes = listOf(
        LaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = longestRunSuspect),
        LaneUi(1, "Reference", LaneRole.REFERENCE, sealed = true),
    )

    private val intArray = ParamType.IntArrP(1, 64, -1000, 1000)

    private val brushes = listOf(
        BrushUi("all-equal", "All equal"),
        BrushUi("sorted-up", "Sorted up"),
        BrushUi("sorted-down", "Sorted down"),
        BrushUi("two-values", "Two values"),
        BrushUi("random", "Random"),
    )

    private fun ints(vararg xs: Int) = ProbeValue.IntArrV(xs.toList())

    val empty = BenchUiState(loading = false)

    val loading = BenchUiState(loading = true)

    /** `longest-run` on its first gate: `[3, 9, 4]`, proximity 0.88 (the blueprint's worked example). */
    val gauge = BenchUiState(
        loading = false,
        case = longestRunHeader,
        lanes = refuteLanes,
        params = listOf(ParamUi("a", intArray, ints(3, 9, 4), builderMax = 12, brushes = brushes)),
        gauge = GaugeUi(0.88f, 1, 2, "a[i] == a[i - 1]", gateLane = 0, gateLine = 5, targetKind = TargetKind.Authored),
        outputs = listOf(OutputChipUi(0, "2", isTrap = false, block = 0), OutputChipUi(1, "2", isTrap = false, block = 0)),
        history = listOf(
            AttemptChipUi(1, AttemptGrade.Hold, 0f, isCurrent = false),
            AttemptChipUi(2, AttemptGrade.Advance, 0.88f, isCurrent = true),
        ),
        canUndo = true,
    )

    /** `longest-run` split and reduced: the minimal witness `[0, 0]`, Gauge full. */
    val split = gauge.copy(
        params = listOf(ParamUi("a", intArray, ints(0, 0), builderMax = 12, brushes = brushes)),
        gauge = GaugeUi(1f, 2, 2, "a[i] == a[i - 1]", gateLane = 0, gateLine = 5, targetKind = TargetKind.Authored, split = true),
        outputs = listOf(OutputChipUi(0, "2", isTrap = false, block = 0), OutputChipUi(1, "1", isTrap = false, block = 1)),
        split = SplitUi(SplitKind.OUTPUT, "Suspect 2 · Reference 1", step = 4, line = 5, laneA = 0, laneB = 1),
        trace = ReplayPreviewData.trace,
        history = listOf(
            AttemptChipUi(1, AttemptGrade.Hold, 0f, isCurrent = false),
            AttemptChipUi(2, AttemptGrade.Advance, 0.88f, isCurrent = false),
            AttemptChipUi(3, AttemptGrade.NearMiss, 0.95f, isCurrent = false),
            AttemptChipUi(4, AttemptGrade.MinimalWitness, 1f, isCurrent = true),
        ),
        witness = WitnessUi("preview#w4", foundElements = 2, minimalElements = 2, minimal = true, minimalText = "[0, 0]"),
    )

    private val isTreeSuspect = """
        fun isolatedNodes(g: Graph): Int {
          var count = 0
          for (u in 0 until g.n) {
            if (g.adj[u].isEmpty()) {
              count += 1
            }
          }
          return count
        }

        fun solve(g: Graph): Boolean {
          return g.m == g.n - 1
        }
    """.trimIndent().lines()

    /**
     * The North Star reference puzzle, "Is the graph a tree?": a graph input one edge short of connected, close to the
     * checkpoint on line 12 (62%), as drawn in the phone and desktop Solve frames.
     */
    val graph = BenchUiState(
        loading = false,
        case = CaseHeaderUi(
            id = "is-tree",
            title = "Is the graph a tree?",
            statement = "Return true if the undirected graph is a tree: connected and without a cycle.",
            claim = ClaimKind.REFUTE,
            family = "graph-structure",
            resilience = 1283,
            closed = false,
        ),
        lanes = listOf(
            LaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = isTreeSuspect),
            LaneUi(1, "Reference", LaneRole.REFERENCE, sealed = true),
        ),
        params = listOf(
            ParamUi(
                "g",
                ParamType.GraphP(1, 12, 24, false, 1, 1, simple = true),
                ProbeValue.GraphV(3, listOf(EdgeV(1, 2)), directed = false),
                builderMax = 8,
                brushes = listOf(
                    BrushUi("triangle-isolated", "Triangle + isolated"),
                    BrushUi("connected", "Connected"),
                    BrushUi("cycle", "Cycle"),
                    BrushUi("random", "Random"),
                    BrushUi("tree-k", "Tree + k"),
                ),
            ),
        ),
        gauge = GaugeUi(0.62f, 0, 3, "g.m == g.n - 1", gateLane = 0, gateLine = 12, targetKind = TargetKind.Authored),
        outputs = listOf(OutputChipUi(0, "false", isTrap = false, block = 0), OutputChipUi(1, "false", isTrap = false, block = 0)),
        history = listOf(
            AttemptChipUi(1, AttemptGrade.Hold, 0.3f, isCurrent = false),
            AttemptChipUi(2, AttemptGrade.Advance, 0.62f, isCurrent = true),
        ),
        canUndo = true,
    )

    /** A reduction mid-collapse: nine elements on their way to four. */
    val reduction = gauge.copy(
        busy = BenchBusy.Reducing,
        gauge = split.gauge,
        split = split.split,
        // A mid-shrink input still splits the code: Buggy and Expected disagree (2 vs 1), as on the split preview.
        outputs = listOf(OutputChipUi(0, "2", isTrap = false, block = 0), OutputChipUi(1, "1", isTrap = false, block = 1)),
        history = split.history.dropLast(1) + AttemptChipUi(4, AttemptGrade.Witness, 1f, isCurrent = true),
        reduction = ReductionUi(
            probe = Probe(ints(3, 3, 9, 4)),
            previous = Probe(ints(7, 3, 3, 9, 4, 4, 8, 1, 6)),
            pass = "drop-chunks",
            fromElements = 9,
            toElements = 4,
            evaluations = 14,
            frame = 3,
        ),
    )
}
