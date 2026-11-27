package dev.counterproof.app.presentation

import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.presentation.components.studio.CodeLineHighlight
import dev.counterproof.app.presentation.screens.bench.BenchBusy
import dev.counterproof.app.presentation.screens.bench.BenchPreviewData
import dev.counterproof.app.presentation.screens.bench.ContextualAction
import dev.counterproof.app.presentation.screens.bench.SolveCta
import dev.counterproof.app.presentation.screens.bench.bugFound
import dev.counterproof.app.presentation.screens.bench.closenessPercent
import dev.counterproof.app.presentation.screens.bench.codeFocusLine
import dev.counterproof.app.presentation.screens.bench.codeLines
import dev.counterproof.app.presentation.screens.bench.codeWindow
import dev.counterproof.app.presentation.screens.bench.contextualActions
import dev.counterproof.app.presentation.screens.bench.solveCta
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The pure presentation helpers of the North Star Solve screen. */
class SolveUiTest {
    @Test
    fun `the code window centres on the focus line and stays inside the source`() {
        // The focus is the third of four rows (two lines of context above it), as in the phone frame: 10, 11, [12], 13.
        assertEquals(3..6, codeWindow(lineCount = 13, focus = 5))
        assertEquals(10..13, codeWindow(lineCount = 13, focus = 12))
        assertEquals(1..4, codeWindow(lineCount = 13, focus = 1))
        assertEquals(10..13, codeWindow(lineCount = 13, focus = 13))
        assertEquals(1..4, codeWindow(lineCount = 13, focus = null))
        assertEquals(1..3, codeWindow(lineCount = 3, focus = 2))
        assertTrue(codeWindow(lineCount = 0, focus = 4).isEmpty())
    }

    @Test
    fun `the primary action morphs Run, Shrink, Save Proof and points Compare and Stress at their panels on phone`() {
        val gauge = BenchPreviewData.gauge
        val split = BenchPreviewData.split
        assertEquals(SolveCta.Run, gauge.solveCta(phone = true))
        assertEquals(SolveCta.Shrink, split.copy(witness = null, canReduce = true).solveCta(phone = true))
        assertEquals(SolveCta.SaveProof, split.solveCta(phone = false))
        assertEquals(SolveCta.Shrinking, BenchPreviewData.reduction.solveCta(phone = true))
        // Editing a fresh input after a found bug: the live reading no longer splits, so the dock offers Run again.
        val fresh = split.copy(gauge = split.gauge.copy(split = false))
        assertFalse(fresh.bugFound)
        assertEquals(SolveCta.Run, fresh.solveCta(phone = true))

        val arbitrate = gauge.copy(case = gauge.case!!.copy(claim = ClaimKind.ARBITRATE))
        val stress = gauge.copy(case = gauge.case!!.copy(claim = ClaimKind.STRESS))
        assertEquals(SolveCta.OpenVotes, arbitrate.solveCta(phone = true))
        assertEquals(SolveCta.OpenBenchmark, stress.solveCta(phone = true))
        assertEquals(SolveCta.Run, arbitrate.solveCta(phone = false), "Desktop shows the votes beside the stage")
    }

    @Test
    fun `contextual tonal actions are earned, never shown early`() {
        val split = BenchPreviewData.split
        assertEquals(emptyList(), contextualActions(BenchPreviewData.gauge, SolveCta.Run))
        assertEquals(listOf(ContextualAction.Trace), contextualActions(split.copy(witness = null, canReduce = true), SolveCta.Shrink))
        assertEquals(emptyList(), contextualActions(split, SolveCta.SaveProof), "no Results before a session concluded")
        assertEquals(listOf(ContextualAction.Results), contextualActions(split.copy(lastSessionId = "s1"), SolveCta.SaveProof))
    }

    @Test
    fun `code lines highlight the focus line, carry run counts and never include a hidden implementation`() {
        val gauge = BenchPreviewData.gauge
        assertEquals(5, gauge.codeFocusLine())
        val lines = gauge.codeLines(codeWindow(13, 5))
        assertEquals(listOf(3, 4, 5, 6), lines.map { it.number })
        assertEquals(CodeLineHighlight.Active, lines.single { it.number == 5 }.highlight)
        assertTrue(lines.none { it.text.contains("@target") })

        // The split fixture's trace puts the playhead on line 6 and counts runs per line.
        val split = BenchPreviewData.split
        val traced = split.codeLines()
        assertEquals(split.codeFocusLine(), traced.single { it.highlight == CodeLineHighlight.Mismatch || it.highlight == CodeLineHighlight.Active }.number)
        assertTrue(traced.any { it.trailingLabel?.endsWith("×") == true })

        assertEquals(emptyList(), gauge.copy(selectedLane = 1).codeLines(), "Expected stays hidden while solving")
    }

    @Test
    fun `closeness reads 100 once the bug is found`() {
        assertEquals(88, BenchPreviewData.gauge.closenessPercent)
        assertEquals(100, BenchPreviewData.split.closenessPercent)
        assertEquals(BenchBusy.Reducing, BenchPreviewData.reduction.busy)
    }
}
