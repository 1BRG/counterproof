package dev.counterproof.app.engine.kite

import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.expressions
import dev.counterproof.app.engine.kite.ast.forEachExpr
import dev.counterproof.app.engine.kite.ast.forEachStmt
import dev.counterproof.app.engine.kite.sema.Diagnostic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TypeCheckerTest {
    private fun ok(source: String): CheckedProgram {
        val result = Kite.check(source)
        if (result is CheckResult.Failure) error("Expected <$source> to compile, got ${result.diagnostics}")
        return assertIs<CheckResult.Success>(result).checked
    }

    private fun rejected(source: String, fragment: String): List<Diagnostic> {
        val result = Kite.check(source)
        val failure = assertIs<CheckResult.Failure>(result, "Expected <$source> to be rejected")
        assertTrue(
            failure.diagnostics.any { it.message.contains(fragment, ignoreCase = true) },
            "Expected a diagnostic containing '$fragment' for <$source>, got ${failure.diagnostics}",
        )
        return failure.diagnostics
    }

    /** Wraps statements in a Unit function with the given parameters. */
    private fun fn(params: String, body: String): String = "fun f($params) {\n$body\n}"

    // ---------------------------------------------------------------- accepted programs

    @Test
    fun blueprintContractAndLaneCompile() {
        val contract = ok(CONTRACT)
        assertEquals("contract", contract.program.functions.single().name)
        val lane = ok(LANE_0)
        val ifStmt = lane.program.functions.single().body
            .filterIsInstance<Stmt.For>().single().body.filterIsInstance<Stmt.If>().single()
        assertEquals(KiteType.Boolean, lane.exprTypes[ifStmt.condition.id])
        val compare = assertIs<Expr.Binary>(ifStmt.condition)
        assertEquals(KiteType.Int, lane.exprTypes[compare.left.id])
    }

    @Test
    fun everyExpressionGetsAType() {
        val checked = ok(LANE_0)
        val untyped = mutableListOf<Expr>()
        forEachStmt(checked.program.functions.single().body) { s ->
            for (root in s.expressions()) {
                forEachExpr(root) { if (it.id !in checked.exprTypes) untyped += it }
            }
        }
        assertTrue(untyped.isEmpty(), "Untyped expressions: $untyped")
    }

    @Test
    fun intervalsAndLists() {
        ok(
            """
            fun solve(xs: List<Interval>): Int {
                val sorted = sortedByStart(xs)
                var count = 0
                var end = Int.MIN_VALUE
                for (iv in sorted) {
                    if (iv.start > end) {
                        count++
                        end = iv.end
                    }
                }
                val byEnd: List<Interval> = sortedByEnd(listOf(Interval(1, 2), Interval(0, 5)))
                return count + byEnd.size - byEnd.lastIndex - 1
            }
            """.trimIndent(),
        )
    }

    @Test
    fun graphsArraysAndMutableLists() {
        ok(
            """
            fun solve(g: Graph, s: Int): Long {
                val seen = BooleanArray(g.n)
                val stack = mutableListOf<Int>()
                stack.add(s)
                var total = 0L
                while (stack.isNotEmpty()) {
                    val u = stack.removeLast()
                    if (seen[u]) continue
                    seen[u] = true
                    for (k in 0 until g.degree(u)) {
                        val v = g.neighbor(u, k)
                        total += g.weight(u, k).toLong()
                        if (!seen[v]) stack.add(v)
                    }
                }
                val e: Edge = g.edge(0)
                val dist = LongArray(g.n)
                dist.fill(Long.MAX_VALUE)
                dist[s] = 0L
                return total + e.w.toLong() + dist[s] + g.m.toLong()
            }
            """.trimIndent(),
        )
    }

    @Test
    fun intMapRecursionAndHelpers() {
        ok(
            """
            fun fib(n: Int): Long {
                if (n < 2) return n.toLong()
                return fib(n - 1) + fib(n - 2)
            }

            fun mode(a: IntArray): Int {
                val counts = IntMap()
                var best = 0
                for (x in a) {
                    val c = counts.get(x, 0) + 1
                    counts.put(x, c)
                    best = maxOf(best, c)
                }
                if (counts.containsKey(-1)) return -1
                return best + counts.size - counts.size
            }

            fun solve(a: IntArray): Long {
                val b = a.copyOf()
                b.sort()
                b.reverse()
                swap(b, 0, b.lastIndex)
                return fib(mode(b)) + abs(b.sum()).toLong() + minOf(1L, 2L)
            }
            """.trimIndent(),
        )
    }

    @Test
    fun stringsCharsAndWhen() {
        ok(
            """
            fun classify(c: Char): Int {
                when (c) {
                    'a', 'e', 'i', 'o', 'u' -> return 1
                    else -> return 0
                }
            }

            fun solve(s: String): Int {
                var vowels = 0
                for (i in s.indices) {
                    vowels += classify(s[i])
                }
                for (c in s) {
                    if (c in 'a'..'z') vowels++
                }
                val r = s.reversed()
                if (r == s && s.length > 0) return -vowels
                val half = s.substring(0, s.length / 2) + "x"
                return vowels + half.length + s[0].code - 'a'.code
            }
            """.trimIndent(),
        )
    }

    @Test
    fun listsWithDeclaredAndInferredTypes() {
        ok(
            """
            fun solve(a: IntArray): List<Int> {
                val out: MutableList<Int> = mutableListOf()
                for (x in a) if (x % 2 == 0) out.add(x)
                val fixed = listOf(1, 2, 3)
                if (out.isEmpty()) return fixed
                out[0] = out.last()
                out.clear()
                return out
            }
            """.trimIndent(),
        )
    }

    @Test
    fun bitsLoopsIfExpressionsAndTerminalPaths() {
        ok(
            """
            fun hash(x: Long, k: Int): Long {
                return (x shl k) xor (x ushr 3) and 255L
            }

            fun pick(i: Int): Int {
                if (i >= 0) return i
                error("negative")
            }

            fun spin(n: Int): Int {
                var i = 0
                while (true) {
                    i++
                    if (i > n) return i
                }
            }

            fun solve(a: IntArray, b: Boolean): Int {
                var total = 0
                for (i in a.size - 1 downTo 0 step 2) total += a[i]
                for (i in 0..a.lastIndex) total -= a[i]
                val m = if (a.size > 2) a[0] else pick(total)
                val flags = booleanArrayOf(true, false)
                check(flags[0] or b) { "flag" }
                return m + spin(3) + (if (b and true) 1 else 0) + hash(1L, 2).toInt()
            }
            """.trimIndent(),
        )
    }

    // ---------------------------------------------------------------- rejected constructs

    @Test
    fun mixingIntAndLongIsRejected() {
        rejected("fun f(a: Int, b: Long): Long {\n    return a + b\n}", "Cannot mix Int and Long")
        rejected(fn("a: Int, b: Long", "    val c = a < b"), "Cannot mix Int and Long")
        rejected(fn("a: Int, b: Long", "    val c = a == b"), "Cannot mix Int and Long")
        rejected(fn("x: Int", "    val c = x in 1L..10L"), "Cannot mix Int and Long")
        rejected(fn("a: Int", "    val c = maxOf(a, 2L)"), "Cannot mix Int and Long")
        rejected(fn("", "    var x = 1\n    x += 2L"), "Cannot mix Int and Long")
        rejected(fn("", "    val x: Long = 1"), "no implicit Int/Long conversion")
        rejected(fn("a: Long", "    val c = a and 1"), "Cannot mix Int and Long")
        rejected(fn("", "    val c = 1 shl 2L"), "Shift distance must be Int")
        rejected(fn("a: IntArray, i: Long", "    val c = a[i]"), "index must be Int")
        // The conversions make the same code legal.
        ok(fn("a: Int, b: Long", "    val c = a.toLong() + b\n    val d = a < b.toInt()"))
    }

    @Test
    fun floatingPointIsRejected() {
        rejected(fn("", "    val x = 1.5"), "Floating-point")
        rejected(fn("", "    val x = 2f"), "Floating-point")
        rejected("fun f(x: Double) {\n}", "Floating-point")
        rejected("fun f(x: Float) {\n}", "Floating-point")
    }

    @Test
    fun nullAndNullableTypesAreRejected() {
        rejected(fn("", "    val x = null"), "null")
        rejected("fun f(x: Int?) {\n}", "Nullable")
        rejected("fun f(): String? {\n    return \"a\"\n}", "Nullable")
        rejected(fn("s: String", "    val n = s?.length"), "Null-safety")
    }

    @Test
    fun classesObjectsAndInterfacesAreRejected() {
        rejected("class Point(val x: Int)", "Classes")
        rejected("object Registry", "Classes")
        rejected("interface Shape", "Classes")
        rejected(fn("", "    val o = object {\n    }"), "Classes")
    }

    @Test
    fun lambdasAndHigherOrderFunctionsAreRejected() {
        rejected(fn("", "    val g = { x: Int -> x }"), "Lambdas")
        rejected(fn("a: IntArray", "    a.forEach { }"), "Lambdas")
        rejected(fn("a: IntArray", "    val b = a.map { it * 2 }"), "Lambdas")
        rejected("fun f(g: (Int) -> Int) {\n}", "Function types")
        rejected(fn("", "    val r = ::f"), "Function references")
    }

    @Test
    fun userGenericsAndUnsupportedListElementsAreRejected() {
        rejected("fun <T> id(x: T): T {\n    return x\n}", "Generic functions")
        rejected("fun f(xs: List<IntArray>) {\n}", "List element type")
        rejected("fun f(xs: MutableList<Char>) {\n}", "List element type")
        rejected("fun f(xs: List<List<Int>>) {\n}", "List element type")
        rejected("fun f(m: Map<Int, Int>) {\n}", "Generic type")
        rejected(fn("", "    val xs = mutableListOf<Graph>()"), "List element type")
        rejected(fn("", "    val xs = listOf(intArrayOf(1))"), "List element type")
        rejected("fun g(x: Int): Int {\n    return x\n}\n" + fn("", "    val y = g<Int>(1)"), "user generics")
        rejected(fn("", "    val xs = mutableListOf()"), "Cannot infer the element type")
    }

    @Test
    fun exceptionsAreRejected() {
        rejected(fn("", "    try {\n    } catch (e: Exception) {\n    }"), "Exceptions")
        rejected(fn("", "    throw IllegalStateException()"), "Exceptions")
        rejected(fn("", "    val x = try { 1 } finally { }"), "Exceptions")
    }

    @Test
    fun stringTemplatesAreRejected() {
        rejected(fn("x: Int", "    val s = \"\$x\""), "String templates")
        rejected(fn("x: Int", "    val s = \"\${x + 1}\""), "String templates")
        ok(fn("x: Int", "    val s = \"cost: \\\$5\""))
    }

    @Test
    fun defaultAndNamedArgumentsAreRejected() {
        rejected("fun g(x: Int = 1) {\n}", "Default parameter")
        rejected("fun g(x: Int) {\n}\n" + fn("", "    g(x = 1)"), "Named arguments")
    }

    @Test
    fun labelsAndJumpsOutsideLoopsAreRejected() {
        rejected(fn("", "    while (true) {\n        break@loop\n    }"), "Labels")
        rejected(fn("", "    loop@ while (true) {\n    }"), "Labels")
        rejected(fn("", "    while (true) {\n        continue@loop\n    }"), "Labels")
        rejected("fun g(): Int {\n    return@g 1\n}", "Labels")
        rejected(fn("", "    break"), "'break' is only allowed inside a loop")
        rejected(fn("x: Int", "    if (x > 0) continue"), "'continue' is only allowed inside a loop")
        ok(fn("x: Int", "    while (x > 0) {\n        when (x) {\n            1 -> break\n            else -> continue\n        }\n    }"))
    }

    @Test
    fun topLevelPropertiesAreRejected() {
        rejected("val x = 1", "Top-level properties")
        rejected("var counter = 0\nfun f() {\n}", "Top-level properties")
    }

    @Test
    fun reassigningReadOnlyNamesIsRejected() {
        rejected(fn("", "    val x = 1\n    x = 2"), "Val 'x' cannot be reassigned")
        rejected(fn("", "    val x = 1\n    x++"), "Val 'x' cannot be reassigned")
        rejected(fn("n: Int", "    n = 3"), "parameter 'n' cannot be reassigned")
        rejected(fn("n: Int", "    n += 1"), "parameter 'n' cannot be reassigned")
        rejected(fn("", "    for (i in 0..3) {\n        i = 5\n    }"), "Loop variable 'i' cannot be reassigned")
        rejected(fn("", "    val x = 1\n    val x = 2"), "already declared")
        rejected(fn("", "    y = 1"), "Unresolved reference 'y'")
    }

    @Test
    fun mutatingReadOnlyListsAndStringsIsRejected() {
        rejected(fn("xs: List<Int>", "    xs[0] = 1"), "read-only List<Int>")
        rejected(fn("xs: List<Int>", "    xs.add(1)"), "read-only List<Int>")
        rejected(fn("xs: List<Int>", "    xs.removeLast()"), "read-only List<Int>")
        rejected(fn("xs: List<Int>", "    xs.clear()"), "read-only List<Int>")
        rejected(fn("", "    val xs = listOf(1, 2)\n    xs[0]++"), "read-only List<Int>")
        rejected(fn("s: String", "    s[0] = 'a'"), "Strings are immutable")
        ok(fn("xs: MutableList<Int>", "    xs[0] = 1\n    xs.add(2)\n    xs.removeLast()\n    xs.clear()"))
    }

    @Test
    fun contractParameterMutationIsRejected() {
        rejected("fun contract(a: IntArray) {\n    a[0] = 0\n}", "must not modify its parameter 'a'")
        rejected("fun contract(a: IntArray) {\n    a.sort()\n}", "must not modify its parameter 'a'")
        rejected("fun contract(a: IntArray) {\n    swap(a, 0, 1)\n}", "must not modify its parameter 'a'")
        rejected("fun contract(a: IntArray) {\n    a.fill(1)\n}", "must not modify its parameter 'a'")
        rejected("fun contract(a: IntArray) {\n    a.reverse()\n}", "must not modify its parameter 'a'")
        rejected("fun contract(a: IntArray) {\n    a[1]++\n}", "must not modify its parameter 'a'")
        rejected("fun contract(xs: MutableList<Int>) {\n    xs.add(1)\n}", "must not modify its parameter 'xs'")
        rejected("fun contract(m: IntMap) {\n    m.put(1, 2)\n}", "must not modify its parameter 'm'")
        rejected("fun contract(a: IntArray) {\n    val b = a\n    b[0] = 1\n}", "must not modify its parameter 'a'")
        rejected(
            "fun clear(x: IntArray) {\n    x.fill(0)\n}\nfun relay(y: IntArray) {\n    clear(y)\n}\nfun contract(a: IntArray, n: Int) {\n    relay(a)\n}",
            "must not modify its parameter 'a'",
        )
        rejected("fun contract(a: IntArray): Int {\n    return a.size\n}", "'contract' must not return a value")
        rejected("fun contract(a: IntArray) {\n    return 1\n}", "returns no value")
        // Reading parameters and mutating copies is fine.
        ok("fun contract(a: IntArray) {\n    val b = a.copyOf()\n    b.sort()\n    require(b[0] >= 0)\n}")
        // Other functions may mutate their own parameters.
        ok("fun solve(a: IntArray) {\n    a.sort()\n}")
    }

    @Test
    fun contractMutationThroughReturnedAliasIsRejected() {
        val id = "fun id(x: IntArray): IntArray {\n    return x\n}\n"
        rejected("${id}fun contract(a: IntArray) {\n    id(a)[0] = 1\n}", "must not modify its parameter 'a'")
        rejected("${id}fun contract(a: IntArray) {\n    val b = id(a)\n    b.sort()\n}", "must not modify its parameter 'a'")
        rejected("${id}fun contract(a: IntArray) {\n    swap(id(id(a)), 0, 1)\n}", "must not modify its parameter 'a'")
        // An alias returned through a local and an if-expression, and a helper that writes through it.
        rejected(
            "fun pick(x: IntArray, y: IntArray, c: Boolean): IntArray {\n    val t = if (c) x else y\n    return t\n}\n" +
                "fun bump(z: IntArray) {\n    pick(z, z, true)[0]++\n}\n" +
                "fun contract(a: IntArray, b: IntArray) {\n    bump(b)\n}",
            "must not modify its parameter 'b'",
        )
        // A helper that returns a fresh copy is no alias.
        ok("fun fresh(x: IntArray): IntArray {\n    return x.copyOf()\n}\nfun contract(a: IntArray) {\n    fresh(a).sort()\n}")
    }

    @Test
    fun targetConditionsMustBeSideEffectFree() {
        rejected(fn("xs: MutableList<Int>", "    //@target xs.add(1)\n    val n = xs.size"), "must not have side effects")
        rejected(fn("xs: MutableList<Int>", "    //@target xs.removeLast() == 3\n    val n = xs.size"), "must not have side effects")
        rejected(
            "fun poke(a: IntArray): Boolean {\n    a[0] = 7\n    return true\n}\nfun f(a: IntArray) {\n    //@target poke(a)\n    val n = a.size\n}",
            "'poke' modifies its arguments",
        )
        // Reading, allocating and helpers that only write their own locals are allowed.
        ok(
            "fun sortedHead(a: IntArray): Int {\n    val b = a.copyOf()\n    b.sort()\n    return b[0]\n}\n" +
                "fun f(a: IntArray) {\n    //@target sortedHead(a) == a[0] && a.size > 1\n    val n = a.size\n}",
        )
    }

    @Test
    fun missingReturnIsRejected() {
        rejected("fun f(x: Int): Int {\n    if (x > 0) return 1\n}", "must return a value of type Int")
        rejected("fun f(x: Int): Int {\n    while (x > 0) {\n        return 1\n    }\n}", "must return a value")
        rejected("fun f(x: Int): Int {\n    while (true) {\n        if (x > 0) break\n    }\n}", "must return a value")
        rejected("fun f(x: Int): Int {\n    return\n}", "Missing return value")
        rejected("fun f(x: Int): Int {\n    return 1L\n}", "Type mismatch")
        ok("fun f(x: Int): Int {\n    if (x > 0) {\n        return 1\n    } else {\n        return 2\n    }\n}")
    }

    @Test
    fun otherTypeErrors() {
        rejected(fn("x: Int", "    if (x) {\n    }"), "The 'if' condition must be Boolean")
        rejected(fn("x: Int", "    while (x + 1) {\n    }"), "The 'while' condition must be Boolean")
        rejected(fn("x: Int", "    require(x)"), "The 'require' condition must be Boolean")
        rejected(fn("x: Int", "    //@target x + 1\n    val y = x"), "//@target condition must be Boolean")
        rejected(fn("x: Int", "    val b = !x"), "'!' needs a Boolean")
        rejected(fn("x: Int", "    val b = x && true"), "must be Boolean")
        rejected(fn("a: IntArray", "    val r = a.indices"), "only allowed as a for-loop iterable")
        rejected(fn("a: IntArray, b: IntArray", "    val same = a == b"), "compare references")
        rejected(fn("", "    val r = 1..5"), "only allowed in 'for' loops")
        rejected(fn("", "    val r = g(1)"), "Unresolved function 'g'")
        rejected(fn("a: IntArray", "    val n = a.size()"), "is a property")
        rejected(fn("xs: List<Int>", "    val n = xs.last"), "is a function")
        rejected(fn("s: String", "    val n = s + 1"), "'+' needs")
        rejected(fn("x: Int", "    val y = x.toChar()"), "Unknown function 'toChar'")
        rejected(fn("", "    val y = Int.MAX"), "Unknown constant 'Int.MAX'")
        rejected(fn("x: Int", "    val y = if (x > 0) 1 else \"a\""), "'if' needs matching")
        rejected("fun g(x: Int) {\n}\n" + fn("", "    g(1, 2)"), "expects 1 argument")
        rejected("fun g() {\n}\nfun g() {\n}", "already declared")
        rejected("fun maxOf(a: Int, b: Int): Int {\n    return a\n}", "is a built-in")
        rejected(fn("x: Int", "    when (x) {\n        1L -> return\n    }"), "Cannot mix Int and Long")
        rejected(fn("x: Int, y: Int", "    when (x) {\n        y -> return\n    }"), "must be constants")
    }

    private companion object {
        val CONTRACT = """
            fun contract(a: IntArray) {
                require(a.size in 1..64) { "length must be 1 to 64" }
                for (x in a) require(x in -1000..1000) { "values must be within -1000..1000" }
            }
        """.trimIndent()

        val LANE_0 = """
            fun solve(a: IntArray): Int {
                var best = 1
                var run = 1
                for (i in 1 until a.size) {
                    if (a[i] >= a[i - 1]) {        // should be >
                        run++
                    } else {
                        run = 1
                    }
                    best = maxOf(best, run)
                }
                return best
            }
        """.trimIndent()
    }
}
