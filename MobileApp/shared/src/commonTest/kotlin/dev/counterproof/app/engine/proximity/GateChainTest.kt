package dev.counterproof.app.engine.proximity

import dev.counterproof.app.engine.KiteTestSupport.compileOk
import dev.counterproof.app.engine.kite.CheckResult
import dev.counterproof.app.engine.kite.CheckedProgram
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.forEachStmt
import dev.counterproof.app.fixtures.CaseFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/** Compile-time gate chains (blueprint Section 4.1, rules 1 to 5 and the compound-condition table). */
class GateChainTest {
    private class Fixture(val checked: CheckedProgram) {
        val table: ChainTable get() = checked.chains

        fun atom(text: String): Int = checked.atoms.singleOrNull { it.text == text }?.atomId ?: fail("No single atom '$text' in ${checked.atoms.map { it.text }}")

        fun t(text: String) = Gate(atom(text), true)

        fun f(text: String) = Gate(atom(text), false)

        /** The first statement (pre-order) starting on [line] (1-based). */
        fun stmtAt(line: Int): Stmt {
            for (fn in checked.program.functions) {
                var found: Stmt? = null
                forEachStmt(fn.body) { if (found == null && it.span.line == line) found = it }
                found?.let { return it }
            }
            fail("No statement on line $line")
        }

        fun chainsAt(line: Int): List<List<Gate>> = table.statements.getValue(stmtAt(line).id).map { it.gates }
    }

    private fun fixture(source: String): Fixture = when (val r = Kite.check(source.trimIndent())) {
        is CheckResult.Success -> Fixture(r.checked)
        is CheckResult.Failure -> fail("Does not check: ${r.diagnostics}")
    }

    @Test
    fun thenAndElseBranchesAppendTheConditionBothWays() {
        val fx = fixture(
            """
            fun solve(x: Int): Int {
                if (x > 3) {
                    return 1
                } else {
                    return 2
                }
            }
            """,
        )
        assertEquals(listOf(emptyList()), fx.chainsAt(2), "rule 1: empty at the top of a function")
        assertEquals(listOf(listOf(fx.t("x > 3"))), fx.chainsAt(3))
        assertEquals(listOf(listOf(fx.f("x > 3"))), fx.chainsAt(5))
    }

    @Test
    fun loopBodiesAppendTheirCondition() {
        val fx = fixture(
            """
            fun solve(a: IntArray, n: Int): Int {
                var s = 0
                while (n > s) {
                    s++
                }
                for (x in a) {
                    s += x
                }
                return s
            }
            """,
        )
        assertEquals(listOf(listOf(fx.t("n > s"))), fx.chainsAt(4))
        assertEquals(listOf(listOf(fx.t("a.size > 0"))), fx.chainsAt(7))
        assertEquals(listOf(emptyList()), fx.chainsAt(9), "a loop is not an early exit")
    }

    @Test
    fun siblingEarlyExitsAndGuardsConditionTheStatementsAfterThem() {
        val fx = fixture(
            """
            fun solve(x: Int, a: IntArray): Int {
                if (x < 0) {
                    return 0
                }
                require(x <= 100) { "small" }
                var y = x
                for (v in a) {
                    if (v == 5) {
                        continue
                    }
                    y += v
                }
                if (y > 9) {
                    y = 9
                } else {
                    error("too small")
                }
                return y
            }
            """,
        )
        assertEquals(listOf(listOf(fx.f("x < 0"))), fx.chainsAt(5))
        assertEquals(listOf(listOf(fx.f("x < 0"), fx.t("x <= 100"))), fx.chainsAt(6))
        assertEquals(listOf(listOf(fx.f("x < 0"), fx.t("x <= 100"), fx.t("a.size > 0"), fx.f("v == 5"))), fx.chainsAt(11))
        assertEquals(listOf(listOf(fx.f("x < 0"), fx.t("x <= 100"), fx.t("y > 9"))), fx.chainsAt(18), "the else-branch always exits")
        val guard = assertIs<Stmt.Guard>(fx.stmtAt(5))
        assertEquals(listOf(listOf(fx.f("x < 0"), fx.t("x <= 100"))), fx.table.satisfy.getValue(guard.id).map { it.gates })
    }

    @Test
    fun helperChainsArePrefixedByTheirShortestCallSiteToDepthThree() {
        val fx = fixture(
            """
            fun d(x: Int): Int {
                return x
            }
            fun c(x: Int): Int {
                if (x > 4) {
                    return d(x)
                }
                return 0
            }
            fun b(x: Int): Int {
                if (x > 3) {
                    return c(x)
                }
                return 0
            }
            fun a(x: Int): Int {
                if (x > 2) {
                    return b(x)
                }
                return 0
            }
            fun solve(x: Int): Int {
                if (x > 1) {
                    return a(x)
                }
                return 0
            }
            """,
        )
        assertEquals(listOf(listOf(fx.t("x > 1"), fx.t("x > 2"))), fx.chainsAt(18))
        assertEquals(listOf(listOf(fx.t("x > 1"), fx.t("x > 2"), fx.t("x > 3"))), fx.chainsAt(12))
        assertEquals(listOf(listOf(fx.t("x > 1"), fx.t("x > 2"), fx.t("x > 3"), fx.t("x > 4"))), fx.chainsAt(6))
        assertEquals(listOf(emptyList()), fx.chainsAt(2), "d is four calls deep: beyond the prefix depth")

        val shortest = fixture(
            """
            fun h(x: Int): Int {
                return x * 2
            }
            fun solve(p: Boolean, q: Boolean, r: Boolean, x: Int): Int {
                if (p && q && x > 0) {
                    return h(x)
                }
                if (r) {
                    return h(x + 1)
                }
                return 0
            }
            """,
        )
        // Call site 1 needs [p, q, x > 0]; call site 2 needs only [!p, r] (after the exiting if): the shorter wins.
        assertEquals(listOf(listOf(shortest.f("p"), shortest.t("r"))), shortest.chainsAt(2), "one prefix: the shortest call-site chain")
    }

    @Test
    fun compoundConditionsExpandByShortCircuitOrder() {
        val and = fixture("fun solve(p: Boolean, q: Boolean): Int {\n    if (p && q) {\n        return 1\n    } else {\n        return 2\n    }\n}")
        assertEquals(listOf(listOf(and.t("p"), and.t("q"))), and.chainsAt(3))
        assertEquals(listOf(listOf(and.f("p")), listOf(and.t("p"), and.f("q"))), and.chainsAt(5))
        assertEquals(listOf(listOf(and.t("p"))), and.table.atomReach[and.atom("q")].map { it.gates }, "q is evaluated only after p held")

        val or = fixture("fun solve(p: Boolean, q: Boolean): Int {\n    if (p || q) {\n        return 1\n    } else {\n        return 2\n    }\n}")
        assertEquals(listOf(listOf(or.t("p")), listOf(or.f("p"), or.t("q"))), or.chainsAt(3))
        assertEquals(listOf(listOf(or.f("p"), or.f("q"))), or.chainsAt(5))

        val not = fixture("fun solve(p: Boolean, q: Boolean): Int {\n    if (!(p && q)) {\n        return 1\n    }\n    return 2\n}")
        assertEquals(listOf(listOf(not.f("p")), listOf(not.t("p"), not.f("q"))), not.chainsAt(3))
        assertEquals(listOf(listOf(not.t("p"), not.t("q"))), not.chainsAt(5), "after an exiting if, its negation")

        val range = fixture("fun solve(x: Int): Int {\n    if (x in 1..5) {\n        return 1\n    }\n    if (x !in 7..9) {\n        return 2\n    }\n    return 3\n}")
        assertEquals(listOf(listOf(range.t("x >= 1"), range.t("x <= 5"))), range.chainsAt(3))
        // After `if (x in 1..5) return`: (x < 1, or x > 5), then `x !in 7..9`: (x < 7, or x > 9). Product, shortest first.
        assertEquals(
            listOf(
                listOf(range.f("x >= 1"), range.f("x >= 7")),
                listOf(range.f("x >= 1"), range.t("x >= 7"), range.f("x <= 9")),
                listOf(range.t("x >= 1"), range.f("x <= 5"), range.f("x >= 7")),
                listOf(range.t("x >= 1"), range.f("x <= 5"), range.t("x >= 7"), range.f("x <= 9")),
            ),
            range.chainsAt(6),
        )
    }

    @Test
    fun alternativesAreCappedAtEightShortestFirst() {
        val cond = (1..10).joinToString(" || ") { "x == $it" }
        val fx = fixture("fun solve(x: Int): Int {\n    if ($cond) {\n        return 1\n    }\n    return 0\n}")
        val chains = fx.chainsAt(3)
        assertEquals(GateChains.MAX_ALTERNATIVES, chains.size)
        assertEquals((1..8).toList(), chains.map { it.size })
        assertEquals(listOf(fx.t("x == 1")), chains[0])

        val product = fixture("fun solve(a: Boolean, b: Boolean, c: Boolean, d: Boolean, e: Boolean, f: Boolean, g: Boolean, h: Boolean): Int {\n    if ((a || b) && (c || d) && (e || f) && (g || h)) {\n        return 1\n    }\n    return 0\n}")
        val alts = product.chainsAt(3)
        assertEquals(8, alts.size, "16 alternatives are capped at 8")
        assertTrue(alts.zipWithNext().all { (x, y) -> x.size <= y.size }, "shortest first")
        assertEquals(listOf(product.t("a"), product.t("c"), product.t("e"), product.t("g")), alts[0])
    }

    @Test
    fun whenArmsRequireEveryEarlierConstantFalse() {
        val fx = fixture(
            """
            fun solve(c: Int): Int {
                when (c) {
                    1, 2 -> return 10
                    3 -> return 20
                    else -> return 30
                }
            }
            """,
        )
        assertEquals(listOf(listOf(fx.t("c == 1")), listOf(fx.f("c == 1"), fx.t("c == 2"))), fx.chainsAt(3))
        assertEquals(listOf(listOf(fx.f("c == 1"), fx.f("c == 2"), fx.t("c == 3"))), fx.chainsAt(4))
        assertEquals(listOf(listOf(fx.f("c == 1"), fx.f("c == 2"), fx.f("c == 3"))), fx.chainsAt(5))
    }

    @Test
    fun longestRunTargetHasTheTwoGatesOfTheWorkedExample() {
        val case = CaseFixtures.longestRun()
        val target = case.lanes[0].target ?: fail("no target")
        val chunk = case.lanes[0].chunk
        assertEquals(1, target.chains.size)
        assertEquals(listOf("1 < a.size" to true, "a[i] == a[i - 1]" to true), target.chains[0].gates.map { chunk.atoms[it.atomId].text to it.wanted })
        assertEquals(listOf(chunk.sites.single { it.kind == "target" }.siteId), target.sites)
        assertEquals(null, case.lanes[1].target, "the Reference has no ghost line")
    }

    @Test
    fun contractChainsAreKeyedByCompiledGuardSite() {
        val compiled = compileOk(
            """
            fun contract(a: IntArray) {
                require(a.size in 1..64) { "length must be 1 to 64" }
                for (x in a) require(x in -1000..1000) { "values must be within -1000..1000" }
            }
            """,
        )
        val bySite = compiled.checked.chains.satisfyBySite(compiled.checked, compiled.chunk)
        val guards = compiled.chunk.sites.filter { it.kind == "guard" }.map { it.siteId }
        assertEquals(guards, bySite.keys.toList())
        val text = { g: Gate -> compiled.chunk.atoms[g.atomId].text }
        assertEquals(listOf(listOf("a.size >= 1", "a.size <= 64")), bySite.getValue(guards[0]).map { c -> c.gates.map(text) })
        assertEquals(
            listOf(listOf("a.size >= 1", "a.size <= 64", "a.size > 0", "x >= -1000", "x <= 1000")),
            bySite.getValue(guards[1]).map { c -> c.gates.map(text) },
        )
    }
}
