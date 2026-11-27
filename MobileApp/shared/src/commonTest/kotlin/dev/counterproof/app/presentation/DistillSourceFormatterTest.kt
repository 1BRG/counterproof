package dev.counterproof.app.presentation

import dev.counterproof.app.presentation.screens.distill.DistillSourceFormatter
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Export Tests preview's display-only wrapping of long assertion lines. */
class DistillSourceFormatterTest {
    private val f = DistillSourceFormatter

    @Test
    fun longAssertEqualsWrapsExpectedAndCallOntoIndentedLines() {
        val line = "        assertEquals(listOf(Interval(0, 1), Interval(2, 3)), solve(listOf(Interval(2, 3), Interval(0, 1))))"
        assertEquals(
            """
            |        assertEquals(
            |            listOf(Interval(0, 1), Interval(2, 3)),
            |            solve(listOf(Interval(2, 3), Interval(0, 1))),
            |        )
            """.trimMargin(),
            f.format(line),
        )
    }

    @Test
    fun shortLinesAndOtherStatementsStayAsEmitted() {
        val source = listOf(
            "    assertEquals(1, solve(2))",
            "        assertFailsWith<ArithmeticException> { solve(listOf(Interval(0, 0), Interval(1, 1), Interval(2, 2))) }",
            "        // solve([[0, 1], [1, 1]]) -> [[0, 1]]  or  [[0, 1], [1, 1]] and a long trailing note",
        ).joinToString("\n")
        assertEquals(source, f.format(source))
    }

    @Test
    fun commasInsideStringsAndNestedCallsDoNotSplit() {
        val line = "        assertContentEquals(intArrayOf(1, 2, 3), solve(\"a, b), c\", listOf(Interval(0, 1))))"
        assertEquals(
            """
            |        assertContentEquals(
            |            intArrayOf(1, 2, 3),
            |            solve("a, b), c", listOf(Interval(0, 1))),
            |        )
            """.trimMargin(),
            f.format(line),
        )
    }

    @Test
    fun anUnbalancedOrChainedLineIsLeftAlone() {
        val line = "        assertEquals(listOf(Interval(0, 1)), solve(listOf(Interval(0, 1)))) + somethingElse(1, 2)"
        assertEquals(line, f.format(line))
    }
}
