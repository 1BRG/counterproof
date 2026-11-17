package dev.counterproof.app.engine.kite

import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.sema.AtomInfo
import dev.counterproof.app.engine.kite.sema.AtomKind
import dev.counterproof.app.engine.kite.sema.GateAnalyzer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class GateAnalyzerTest {
    private fun check(source: String): CheckedProgram {
        val result = Kite.check(source)
        if (result is CheckResult.Failure) error("Expected <$source> to compile, got ${result.diagnostics}")
        return assertIs<CheckResult.Success>(result).checked
    }

    private fun atoms(source: String): List<Pair<AtomKind, String>> = check(source).atoms.map { it.kind to it.text }

    @Test
    fun simpleIfHasOneAtom() {
        val checked = check("fun f(x: Int) {\n    if (x > 3) {\n    }\n}")
        val ifStmt = assertIs<Stmt.If>(checked.program.functions.single().body.single())
        assertEquals(listOf(AtomInfo(0, ifStmt.id, AtomKind.GT, "x > 3")), checked.atoms)
        assertEquals(mapOf(ifStmt.condition.id to listOf(0)), checked.nodeAtoms)
    }

    @Test
    fun compoundConditionsSplitAtAndOrNot() {
        val checked = check("fun f(p: Boolean, q: Boolean, r: Boolean) {\n    if (p && q || !r) {\n    }\n}")
        val ifStmt = assertIs<Stmt.If>(checked.program.functions.single().body.single())
        assertEquals(
            listOf(
                AtomInfo(0, ifStmt.id, AtomKind.BOOL, "p"),
                AtomInfo(1, ifStmt.id, AtomKind.BOOL, "q"),
                AtomInfo(2, ifStmt.id, AtomKind.BOOL, "r"),
            ),
            checked.atoms,
        )
        assertEquals(
            listOf(AtomKind.LT, AtomKind.EQ, AtomKind.NE, AtomKind.LE),
            atoms("fun f(a: Int, b: Int) {\n    while (a < b && (a == 0 || b != 1) && !(a <= 2)) {\n    }\n}").map { it.first },
        )
    }

    @Test
    fun inRangeProducesTwoAtoms() {
        val checked = check("fun f(x: Int, n: Int) {\n    if (x !in 1..n + 1) {\n    }\n}")
        assertEquals(listOf(AtomKind.GE to "x >= 1", AtomKind.LE to "x <= n + 1"), checked.atoms.map { it.kind to it.text })
        val inRange = assertIs<Expr.InRange>(assertIs<Stmt.If>(checked.program.functions.single().body.single()).condition)
        assertEquals(listOf(0, 1), checked.nodeAtoms[inRange.id])
    }

    @Test
    fun forLoopsContributeANonEmptyAtom() {
        val checked = check("fun f(n: Int) {\n    for (i in 1 until n) {\n    }\n}")
        val loop = assertIs<Stmt.For>(checked.program.functions.single().body.single())
        assertEquals(listOf(AtomInfo(0, loop.id, AtomKind.LT, "1 < n")), checked.atoms)
        assertEquals(listOf(0), checked.nodeAtoms[loop.id])

        val source = """
            fun f(a: IntArray, s: String, xs: List<Int>, n: Int) {
                for (i in 0..n) {
                }
                for (i in n downTo 0 step 2) {
                }
                for (x in a) {
                }
                for (c in s) {
                }
                for (i in s.indices) {
                }
                for (x in xs) {
                }
            }
        """.trimIndent()
        assertEquals(
            listOf(
                AtomKind.LE to "0 <= n",
                AtomKind.GE to "n >= 0",
                AtomKind.GT to "a.size > 0",
                AtomKind.GT to "s.length > 0",
                AtomKind.GT to "s.length > 0",
                AtomKind.GT to "xs.size > 0",
            ),
            atoms(source),
        )
    }

    @Test
    fun contractGuardsAreNumberedInOrder() {
        val source = """
            fun contract(a: IntArray) {
                require(a.size in 1..64) { "length must be 1 to 64" }
                for (x in a) require(x in -1000..1000) { "values must be within -1000..1000" }
            }
        """.trimIndent()
        val checked = check(source)
        val body = checked.program.functions.single().body
        val guard = assertIs<Stmt.Guard>(body[0])
        val loop = assertIs<Stmt.For>(body[1])
        val inner = assertIs<Stmt.Guard>(loop.body.single())
        assertEquals(
            listOf(
                AtomInfo(0, guard.id, AtomKind.GE, "a.size >= 1"),
                AtomInfo(1, guard.id, AtomKind.LE, "a.size <= 64"),
                AtomInfo(2, loop.id, AtomKind.GT, "a.size > 0"),
                AtomInfo(3, inner.id, AtomKind.GE, "x >= -1000"),
                AtomInfo(4, inner.id, AtomKind.LE, "x <= 1000"),
            ),
            checked.atoms,
        )
    }

    @Test
    fun targetCommentsAreAtomSites() {
        val checked = check("fun f(a: IntArray, i: Int) {\n    //@target a[i] == a[i - 1]\n}")
        val target = assertIs<Stmt.TargetGhost>(checked.program.functions.single().body.single())
        assertEquals(listOf(AtomInfo(0, target.id, AtomKind.EQ, "a[i] == a[i - 1]")), checked.atoms)
    }

    @Test
    fun longestRunLaneAtoms() {
        val source = """
            fun solve(a: IntArray): Int {
                var best = 1
                var run = 1
                for (i in 1 until a.size) {
                    if (a[i] >= a[i - 1]) {
                        run++
                    } else {
                        run = 1
                    }
                    best = maxOf(best, run)
                }
                return best
            }
        """.trimIndent()
        assertEquals(listOf(AtomKind.LT to "1 < a.size", AtomKind.GE to "a[i] >= a[i - 1]"), atoms(source))
    }

    @Test
    fun whenArmsAndFreeStandingConditions() {
        val source = """
            fun f(c: Char, a: Int, b: Int): Boolean {
                when (c) {
                    'a', 'e' -> return true
                    'z' -> return false
                }
                val ok = a > 0 && b > 0
                val pick = if (a == b) a else b
                return ok
            }
        """.trimIndent()
        val checked = check(source)
        assertEquals(
            listOf(
                AtomKind.EQ to "c == 'a'",
                AtomKind.EQ to "c == 'e'",
                AtomKind.EQ to "c == 'z'",
                AtomKind.GT to "a > 0",
                AtomKind.GT to "b > 0",
                AtomKind.EQ to "a == b",
            ),
            checked.atoms.map { it.kind to it.text },
        )
        val decl = assertIs<Stmt.VarDecl>(checked.program.functions.single().body[1])
        assertEquals(decl.init.id, checked.atoms[3].siteId)
        assertEquals(decl.init.id, checked.atoms[4].siteId)
    }

    @Test
    fun numberingIsDeterministic() {
        val program = check(LANE_SOURCE).program
        val first = GateAnalyzer.analyze(program)
        repeat(3) { assertEquals(first, GateAnalyzer.analyze(program)) }
        assertEquals(first.atoms.indices.toList(), first.atoms.map { it.atomId })
    }

    private companion object {
        val LANE_SOURCE = """
            fun solve(a: IntArray, k: Int): Int {
                var count = 0
                for (i in a.indices) {
                    if (a[i] > k && (i == 0 || a[i - 1] != a[i])) count++
                    while (count > 10 || !(k in 0..5)) {
                        count -= 1
                    }
                }
                return count
            }
        """.trimIndent()
    }
}
