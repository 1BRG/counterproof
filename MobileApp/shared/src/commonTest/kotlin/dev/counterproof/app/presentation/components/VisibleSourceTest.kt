package dev.counterproof.app.presentation.components

import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.presentation.components.common.VisibleSource
import dev.counterproof.app.presentation.screens.replay.state.TraceController
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Blueprint Section 6.2: `//@target` never reaches a person, and every engine line number is renumbered to match. */
class VisibleSourceTest {
    private val source = """
        fun solve(a: IntArray): Int {
            var best = 1
            for (i in 1 until a.size) {
                //@target a[i] == a[i - 1]

                if (a[i] >= a[i - 1]) { //@target i > 3
                    best++
                }
            }
            return best
            //@target best > 9
        }
    """.trimIndent()

    @Test
    fun `directive lines go, inline directives are trimmed, and lines are numbered without gaps`() {
        val v = VisibleSource.of(source)

        assertEquals(
            listOf(
                "fun solve(a: IntArray): Int {",
                "    var best = 1",
                "    for (i in 1 until a.size) {",
                "",
                "        if (a[i] >= a[i - 1]) {",
                "            best++",
                "        }",
                "    }",
                "    return best",
                "}",
            ),
            v.lines,
        )
        assertTrue(v.lines.none { "@target" in it })
        // Kept lines map to their own text.
        val raw = source.lines()
        for (original in raw.indices.map { it + 1 }) {
            val text = raw[original - 1]
            if ("@target" in text && text.substringBefore("//@target").isBlank()) continue
            val d = v.displayLine(original)!!
            assertEquals(text.substringBefore("//@target").trimEnd(), v.lines[d - 1], "original line $original")
        }
        // The displayed numbers are exactly 1..size, each used once by a kept line.
        val shown = raw.indices.filter { "@target" !in raw[it] || raw[it].substringBefore("//@target").isNotBlank() }.map { v.displayLine(it + 1) }
        assertEquals((1..v.lines.size).toList(), shown)
    }

    @Test
    fun `a removed directive points at the statement it guards, or the line before it at the end`() {
        val v = VisibleSource.of(source)

        // Line 4 is a directive, line 5 is blank: the guarded statement is the `if` on line 6 (display line 5).
        assertEquals(5, v.displayLine(4))
        assertEquals("        if (a[i] >= a[i - 1]) {", v.lines[v.displayLine(4)!! - 1])
        // Line 11 is a directive followed by `}` (display 10).
        assertEquals(10, v.displayLine(11))
        // A directive on the very last line points back to the last non-blank visible line.
        val atEnd = VisibleSource.of("fun f(): Int {\n    return 1\n}\n//@target true\n")
        assertEquals(listOf("fun f(): Int {", "    return 1", "}"), atEnd.lines)
        assertEquals(3, atEnd.displayLine(4))
        assertNull(atEnd.displayLine(0))
        assertNull(atEnd.displayLine(99))
    }

    @Test
    fun `heat, counts and slice lines are re-keyed by display line and removed lines drop out`() {
        val v = VisibleSource.of(source)
        val heat = List(12) { (it + 1) / 12f } // heat[line - 1] for 12 original lines
        val remapped = v.remapHeat(heat)

        assertEquals(v.lines.size, remapped.size)
        assertEquals(heat[5], remapped[4], "original line 6 is display line 5")
        assertEquals(heat[11], remapped[9], "the closing brace keeps its own heat, not the directive's")
        assertEquals(mapOf(2 to 1, 5 to 3), v.remapCounts(mapOf(2 to 1, 4 to 7, 6 to 3)))
        assertEquals(setOf(5, 9), v.remapLines(setOf(4, 6, 10, 11)))
    }

    @Test
    fun `identity passes engine numbers through`() {
        val id = VisibleSource.Identity
        assertEquals(7, id.displayLine(7))
        assertNull(id.displayLine(0))
        val heat = listOf(0.5f)
        assertSame(heat, id.remapHeat(heat))
        assertEquals(mapOf(3 to 1), id.remapCounts(mapOf(3 to 1)))
        assertEquals(setOf(3), id.remapLines(setOf(3)))
    }

    @Test
    fun `no bundled lane shows a directive, and every directive maps onto real code`() = runTest {
        for (spec in CaseFixtures.loadCorpus()) {
            for ((lane, text) in spec.laneSources.withIndex()) {
                val v = VisibleSource.of(text)
                val raw = text.trimEnd().lines()
                assertTrue(v.lines.none { "@target" in it }, "${spec.id} lane $lane")
                val directives = raw.indices.filter { "//@target" in raw[it] }
                assertEquals(raw.size - directives.size, v.lines.size, "${spec.id} lane $lane: only directive lines go")
                for (i in directives) {
                    val d = v.displayLine(i + 1)!!
                    assertTrue(v.lines[d - 1].isNotBlank(), "${spec.id} lane $lane: the directive on line ${i + 1} lands on code")
                }
            }
        }
    }

    @Test
    fun `divergence sentences are renumbered per lane`() {
        // Lane 0 lost its line 5; lane 1 is untouched.
        val lane0 = VisibleSource.of("a\nb\nc\nd\n//@target x\nf\ng")
        val map: (Int, Int) -> Int? = { lane, line -> if (lane == 0) lane0.displayLine(line) else line }

        assertEquals("took different branches at line 5", TraceController.displayDivergenceText("took different branches at line 6", 0, 1, map))
        assertEquals("line 6 wrote different values", TraceController.displayDivergenceText("line 7 wrote different values", 0, 1, map))
        assertEquals(
            "ran different statements: `f` (line 5) vs `f` (line 6)",
            TraceController.displayDivergenceText("ran different statements: `f` (line 6) vs `f` (line 6)", 0, 1, map),
        )
        assertEquals(
            "lane 1 returned 2 after step 3; lane 0 continued at line 6",
            TraceController.displayDivergenceText("lane 1 returned 2 after step 3; lane 0 continued at line 7", 0, 1, map),
        )
        assertEquals("best = 2 vs 1", TraceController.displayDivergenceText("best = 2 vs 1", 0, 1, map))
    }
}
