package dev.counterproof.app.presentation

import dev.counterproof.app.presentation.screens.distill.DistillPreviewData
import dev.counterproof.app.presentation.screens.distill.DistillSourceFormatter
import dev.counterproof.app.presentation.screens.distill.DistillSourceFormatter.Consensus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Export Tests preview of a suite with no tests and no checks: a commented consensus, never an empty class. */
class DistillConsensusTest {
    private val f = DistillSourceFormatter

    /** What the emitter writes when nothing told the options apart. */
    private val agreedSource = """
        // Distilled by Counterproof from 0 discriminating probes. Case: merge-intervals. Seed: 7.

        class MergeIntervalsDistilledTest {
        }
    """.trimIndent()

    /** What the emitter writes when the only disagreement was ruled both acceptable. */
    private val openClauseSource = """
        // Distilled by Counterproof from 0 discriminating probes. Case: merge-intervals.

        class MergeIntervalsDistilledTest {
            // OPEN CLAUSE: lanes disagree here and you ruled both acceptable.
            // solve(listOf(Interval(0, 1), Interval(1, 1))) -> [[0, 1]]  or  [[0, 1], [1, 1]]
        }
    """.trimIndent()

    @Test
    fun noTestsNoChecksAndNoClausesIsFullAgreement() {
        assertEquals(Consensus.FullAgreement, f.consensusOf(testCount = 0, obligationCount = 0, source = agreedSource))
    }

    @Test
    fun noTestsNoChecksWithClausesIsOpenClausesOnly() {
        assertEquals(Consensus.OpenClausesOnly(1), f.consensusOf(testCount = 0, obligationCount = 0, source = openClauseSource))
    }

    @Test
    fun anyTestOrCheckIsANormalSuite() {
        assertEquals(Consensus.None, f.consensusOf(testCount = 4, obligationCount = 9, source = DistillPreviewData.source))
        assertEquals(Consensus.None, f.consensusOf(testCount = 0, obligationCount = 2, source = agreedSource))
        assertEquals(Consensus.None, f.consensusOf(testCount = 1, obligationCount = 0, source = agreedSource))
    }

    @Test
    fun anEmptySourceIsNeverAConsensus() {
        assertEquals(Consensus.None, f.consensusOf(testCount = 0, obligationCount = 0, source = ""))
    }

    @Test
    fun fullAgreementDisplaysACommentedExplanationInsteadOfAnEmptyClass() {
        val shown = f.display(testCount = 0, obligationCount = 0, source = agreedSource)

        assertTrue(shown.lines().all { it.startsWith("//") }, shown)
        assertTrue("All options agreed: 0 distinguishing tests were needed." in shown, shown)
        assertTrue("No kotlin.test suite was exported." in shown, shown)
        assertFalse("discriminating probe" in shown, shown)
        assertFalse("class " in shown, shown)
        assertTrue(shown.lines().all { it.length <= DistillSourceFormatter.MAX_LINE }, shown)
    }

    @Test
    fun openClausesOnlyKeepsTheClauseNotesUnderTheExplanation() {
        val shown = f.display(testCount = 0, obligationCount = 0, source = openClauseSource)

        assertTrue(shown.lines().all { it.isEmpty() || it.startsWith("//") }, shown)
        assertTrue(shown.startsWith("// Counterproof · Compare & Vote consensus (open clauses)"), shown)
        assertTrue("// OPEN CLAUSE: lanes disagree here and you ruled both acceptable." in shown.lines(), shown)
        assertTrue("// solve(listOf(Interval(0, 1), Interval(1, 1))) -> [[0, 1]]  or  [[0, 1], [1, 1]]" in shown.lines(), shown)
        assertFalse("discriminating probe" in shown, shown)
        assertFalse("class " in shown, shown)
    }

    @Test
    fun aNormalSuiteDisplaysExactlyAsFormat() {
        val shown = f.display(testCount = 4, obligationCount = 9, source = DistillPreviewData.source)

        assertEquals(f.format(DistillPreviewData.source), shown)
        assertTrue("class MergeIntervalsDistilledTest {" in shown, shown)
    }

    @Test
    fun theUiStateReportsItsConsensus() {
        assertEquals(Consensus.None, DistillPreviewData.merge.consensus)
        assertEquals(Consensus.FullAgreement, DistillPreviewData.merge.copy(testCount = 0, obligationCount = 0, source = agreedSource).consensus)
    }
}
