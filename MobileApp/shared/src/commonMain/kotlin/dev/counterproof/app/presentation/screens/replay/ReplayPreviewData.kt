package dev.counterproof.app.presentation.screens.replay

import dev.counterproof.app.domain.model.SplitKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.slice.InputRef
import dev.counterproof.app.engine.slice.Slice
import dev.counterproof.app.presentation.components.common.VisibleSource
import dev.counterproof.app.presentation.components.replay.ForkableType
import dev.counterproof.app.presentation.components.replay.LaneWave
import dev.counterproof.app.presentation.components.replay.SliceUi
import dev.counterproof.app.presentation.components.replay.TraceLaneUi
import dev.counterproof.app.presentation.components.replay.TraceUi
import dev.counterproof.app.presentation.components.replay.WatchLaneUi
import dev.counterproof.app.presentation.components.replay.WatchUi
import dev.counterproof.app.presentation.components.replay.WatchVarUi
import dev.counterproof.app.presentation.screens.bench.LaneUi
import dev.counterproof.app.presentation.screens.bench.SplitUi

/**
 * Deterministic Trace Replay fixtures for `@Preview`s, store screenshots and headless UI tests: `longest-run` on its
 * minimal witness `[0, 0]`, paused at the mismatch (step 4, line 5) with Root Cause on. Lines are numbered as shown,
 * after [VisibleSource] drops the `//@target` directive (which never reaches the screen).
 */
object ReplayPreviewData {
    private val suspectSource = """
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
    """.trimIndent().let { VisibleSource.of(it).lines }

    private val suspectCounts = mapOf(2 to 1, 3 to 1, 4 to 2, 5 to 1, 6 to 1, 10 to 1, 12 to 1)
    private val suspectHeat = List(suspectSource.size) { i -> (suspectCounts[i + 1] ?: 0) / 2f }

    private val suspect = TraceLaneUi(
        index = 0,
        label = "Suspect",
        steps = 8,
        wave = LaneWave.of(intArrayOf(2, 3, 4, 5, 6, 10, 4, 12)),
        output = "2",
        isTrap = false,
        lineCounts = suspectCounts,
        lineHeat = suspectHeat,
    )

    private val reference = TraceLaneUi(
        index = 1,
        label = "Reference",
        steps = 8,
        wave = LaneWave.of(intArrayOf(2, 3, 4, 5, 8, 10, 4, 12)),
        output = "1",
        isTrap = false,
        sealed = true,
    )

    private val inputs = listOf(InputRef(0, InputRef.WHOLE), InputRef(0, 0), InputRef(0, 1))

    // Steps 1 to 4 of the Suspect (bits 1-4).
    private val suspectSlice = Slice(longArrayOf(0b11110L), 4, setOf(2, 3, 4, 5), inputs.toSet(), 4)

    val split = SplitUi(SplitKind.STATE, "took different branches at line 5", step = 4, line = 5, laneA = 0, laneB = 1)

    val trace = TraceUi(
        lanes = listOf(suspect, reference),
        maxSteps = 8,
        playhead = 4,
        scrubbable = true,
        selectedLane = 0,
        split = split,
        slice = SliceUi(
            enabled = true,
            lane = 0,
            stepCount = 4,
            totalSteps = 8,
            lines = setOf(2, 3, 4, 5),
            totalLines = 6,
            inputs = inputs,
            inputLabels = listOf("a.size", "a[0]", "a[1]"),
            criterion = 4,
            masks = mapOf(0 to suspectSlice),
        ),
        watch = WatchUi(
            listOf(
                WatchLaneUi(
                    lane = 0,
                    label = "Suspect",
                    step = 4,
                    functionName = "solve",
                    line = 5,
                    callStack = listOf("solve"),
                    locals = listOf(
                        WatchVarUi("a", 0, "[0, 0]", 0, ForkableType.None, written = false),
                        WatchVarUi("best", 1, "1", 1, ForkableType.Int, written = false),
                        WatchVarUi("run", 2, "1", 1, ForkableType.Int, written = false),
                        WatchVarUi("i", 3, "1", 1, ForkableType.Int, written = false),
                    ),
                ),
                WatchLaneUi(lane = 1, label = "Reference", step = 4, functionName = "solve", line = 5, sealed = true),
            ),
        ),
    )

    val loading = ReplayUiState(loading = true)

    val state = ReplayUiState(
        loading = false,
        caseId = "longest-run",
        title = "Longest increasing run",
        statement = "Return the length of the longest strictly increasing run.",
        witnessText = "[0, 0]",
        minimal = true,
        splitText = "Suspect 2 · Reference 1",
        lanes = listOf(
            LaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = suspectSource, lineHeat = suspectHeat),
            LaneUi(1, "Reference", LaneRole.REFERENCE, sealed = true),
        ),
        trace = trace,
    )
}
