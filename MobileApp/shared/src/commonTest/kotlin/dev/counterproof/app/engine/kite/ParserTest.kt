package dev.counterproof.app.engine.kite

import dev.counterproof.app.engine.kite.ast.AssignOp
import dev.counterproof.app.engine.kite.ast.BinaryOp
import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.ForIterable
import dev.counterproof.app.engine.kite.ast.GuardKind
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.Program
import dev.counterproof.app.engine.kite.ast.RangeKind
import dev.counterproof.app.engine.kite.ast.SourceSpan
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.children
import dev.counterproof.app.engine.kite.ast.expressions
import dev.counterproof.app.engine.kite.ast.forEachExpr
import dev.counterproof.app.engine.kite.ast.forEachStmt
import dev.counterproof.app.engine.kite.parse.ExprPrinter
import dev.counterproof.app.engine.kite.parse.Parser
import dev.counterproof.app.engine.kite.sema.Diagnostic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParserTest {
    private fun parse(source: String): Program {
        val result = Parser.parse(source)
        assertTrue(result.diagnostics.isEmpty(), "Unexpected diagnostics: ${result.diagnostics}")
        return assertNotNull(result.program)
    }

    private fun body(source: String): List<Stmt> = parse("fun f() {\n$source\n}").functions.single().body

    private fun expr(source: String): Expr = (body("val v = $source").single() as Stmt.VarDecl).init

    /** Prefix (Lisp-like) rendering that makes the tree shape explicit. */
    private fun sexpr(e: Expr): String = when (e) {
        is Expr.IntLit -> e.value.toString()

        is Expr.LongLit -> "${e.value}L"

        is Expr.BoolLit -> e.value.toString()

        is Expr.CharLit -> "'${e.value}'"

        is Expr.StringLit -> "\"${e.value}\""

        is Expr.Name -> e.name

        is Expr.Unary -> "(${e.op.symbol} ${sexpr(e.operand)})"

        is Expr.Binary -> "(${e.op.symbol} ${sexpr(e.left)} ${sexpr(e.right)})"

        is Expr.Call -> {
            val head = (e.receiver?.let { sexpr(it) + "." } ?: "") + e.callee + (e.typeArg?.let { "<$it>" } ?: "")
            "(call $head${e.args.joinToString("") { " " + sexpr(it) }})"
        }

        is Expr.Index -> "([] ${sexpr(e.target)} ${sexpr(e.index)})"

        is Expr.Member -> "(. ${sexpr(e.target)} ${e.name})"

        is Expr.IfExpr -> "(if ${sexpr(e.condition)} ${sexpr(e.thenExpr)} ${sexpr(e.elseExpr)})"

        is Expr.InRange -> "(${if (e.negated) "!in" else "in"} ${sexpr(e.value)} ${sexpr(e.low)} ${sexpr(e.high)})"
    }

    private fun shape(source: String): String = sexpr(expr(source))

    private fun parseError(source: String): Diagnostic {
        val result = Parser.parse(source)
        assertNull(result.program, "Expected a parse error for <$source>")
        return result.diagnostics.first()
    }

    private fun assertParseError(source: String, fragment: String) {
        val diagnostic = parseError(source)
        assertTrue(diagnostic.message.contains(fragment, ignoreCase = true), "Expected '$fragment' in '${diagnostic.message}'")
    }

    // ---------------------------------------------------------------- precedence

    @Test
    fun multiplicationBindsTighterThanAddition() {
        assertEquals("(+ 1 (* 2 3))", shape("1 + 2 * 3"))
        assertEquals("(- (- 1 2) 3)", shape("1 - 2 - 3"))
        assertEquals("(* (+ 1 2) 3)", shape("(1 + 2) * 3"))
        assertEquals("(% (/ a b) c)", shape("a / b % c"))
    }

    @Test
    fun logicalOperatorPrecedence() {
        assertEquals("(|| (&& a b) c)", shape("a && b || c"))
        assertEquals("(|| a (&& b c))", shape("a || b && c"))
        assertEquals("(&& (! a) b)", shape("!a && b"))
        assertEquals("(== (< a b) (< c d))", shape("a < b == c < d"))
    }

    @Test
    fun containmentParsesIntoInRange() {
        assertEquals("(in x 1 10)", shape("x in 1..10"))
        assertEquals("(!in x 0 (- n 1))", shape("x !in 0..n - 1"))
        assertEquals("(&& (in x -1000 1000) (in y 0 (. a size)))", shape("x in -1000..1000 && y in 0..a.size"))
        assertEquals("(in (. a size) 1 64)", shape("a.size in 1..64"))
    }

    @Test
    fun namedInfixIsLooserThanAdditive() {
        assertEquals("(shl a (+ 1 2))", shape("a shl 1 + 2"))
        assertEquals("(and (or a b) c)", shape("a or b and c"))
        assertEquals("(< (xor a b) c)", shape("a xor b < c"))
        assertEquals("(ushr x (* 2 k))", shape("x ushr 2 * k"))
    }

    @Test
    fun prefixAndPostfix() {
        assertEquals("(- (. a size))", shape("-a.size"))
        assertEquals("(! (call a.isEmpty))", shape("!a.isEmpty()"))
        assertEquals("(. ([] a (- i 1)) start)", shape("a[i - 1].start"))
        assertEquals("(. Int MAX_VALUE)", shape("Int.MAX_VALUE"))
        assertEquals("(call maxOf (call a.sum) 0)", shape("maxOf(a.sum(), 0)"))
        assertEquals("(call mutableListOf<Int>)", shape("mutableListOf<Int>()"))
        assertEquals("(call listOf<Interval> (call Interval 1 2))", shape("listOf<Interval>(Interval(1, 2))"))
        assertEquals("(if (> a b) a b)", shape("if (a > b) a else b"))
        assertEquals("(< a b)", shape("a < b"))
    }

    @Test
    fun genericCallKeepsTheTypeArgument() {
        val call = assertIs<Expr.Call>(expr("mutableListOf<Edge>()"))
        assertEquals(KiteType.Edge, call.typeArg)
        assertNull(call.receiver)
    }

    // ---------------------------------------------------------------- literals

    @Test
    fun minValuesAreFoldedFromNegatedMagnitudes() {
        assertEquals(Expr.IntLit(Int.MIN_VALUE, 2, SourceSpan(2, 9, 11)), expr("-2147483648"))
        val long = assertIs<Expr.LongLit>(expr("-9223372036854775808L"))
        assertEquals(Long.MIN_VALUE, long.value)
        assertEquals(-5, assertIs<Expr.IntLit>(expr("-5")).value)
        assertEquals("(- 3 -2)", shape("3 - -2"))
        assertEquals(Int.MAX_VALUE, assertIs<Expr.IntLit>(expr("2147483647")).value)
    }

    @Test
    fun outOfRangeLiteralsAreRejected() {
        assertParseError("fun f() {\n val x = 2147483648\n}", "out of Int range")
        assertParseError("fun f() {\n val x = -2147483649\n}", "out of Int range")
        assertParseError("fun f() {\n val x = 9223372036854775808L\n}", "out of Long range")
    }

    @Test
    fun negatedLiteralWithPostfixIsNotFolded() {
        assertEquals("(- (call 1.toLong))", shape("-1.toLong()"))
    }

    @Test
    fun charAndStringLiterals() {
        assertEquals(Expr.CharLit('\n', 2, SourceSpan(2, 9, 4)), expr("'\\n'"))
        assertEquals("a\"b", assertIs<Expr.StringLit>(expr("\"a\\\"b\"")).value)
    }

    // ---------------------------------------------------------------- statements

    @Test
    fun forLoopsWithRanges() {
        fun range(source: String): ForIterable.Range = assertIs<ForIterable.Range>(assertIs<Stmt.For>(body(source).single()).iterable)
        val closed = range("for (i in 0..n) { }")
        assertEquals(RangeKind.RANGE_TO, closed.kind)
        assertNull(closed.step)
        assertEquals(RangeKind.UNTIL, range("for (i in 1 until a.size) { }").kind)
        val down = range("for (i in n downTo 0 step 2) { }")
        assertEquals(RangeKind.DOWN_TO, down.kind)
        assertEquals(2, assertIs<Expr.IntLit>(down.step).value)
        val stepped = range("for (i in 0 until n - 1 step k + 1) { }")
        assertEquals("(- n 1)", sexpr(stepped.end))
        assertEquals("(+ k 1)", sexpr(assertNotNull(stepped.step)))
    }

    @Test
    fun forLoopsOverCollections() {
        val each = assertIs<ForIterable.Each>(assertIs<Stmt.For>(body("for (x in a) require(x > 0)").single()).iterable)
        assertEquals("a", sexpr(each.collection))
        val indices = assertIs<ForIterable.Each>(assertIs<Stmt.For>(body("for (i in a.indices) total += a[i]").single()).iterable)
        assertEquals("(. a indices)", sexpr(indices.collection))
    }

    @Test
    fun assignmentsAndIncrements() {
        val stmts = body("var x = 1\nx += 2\nx++\na[i] = 3\na[i]--\nx %= 4")
        assertEquals(AssignOp.ADD, assertIs<Stmt.Assign>(stmts[1]).op)
        assertTrue(assertIs<Stmt.IncDec>(stmts[2]).increment)
        assertIs<Expr.Index>(assertIs<Stmt.Assign>(stmts[3]).target)
        assertTrue(!assertIs<Stmt.IncDec>(stmts[4]).increment)
        assertEquals(AssignOp.REM, assertIs<Stmt.Assign>(stmts[5]).op)
    }

    @Test
    fun ifElseChains() {
        val stmt = assertIs<Stmt.If>(body("if (a) x = 1 else if (b) x = 2 else {\n x = 3\n}").single())
        val nested = assertIs<Stmt.If>(assertNotNull(stmt.elseBody).single())
        assertEquals(1, assertNotNull(nested.elseBody).size)
    }

    @Test
    fun whenStatements() {
        val source = """
            when (c) {
                'a', 'e' -> return 1
                'z' -> {
                    x = 2
                }
                else -> return 0
            }
        """.trimIndent()
        val stmt = assertIs<Stmt.When>(body(source).single())
        assertEquals(2, stmt.arms.size)
        assertEquals(2, stmt.arms[0].constants.size)
        assertEquals(1, assertNotNull(stmt.elseBody).size)
    }

    @Test
    fun guardsWithAndWithoutMessages() {
        val stmts = body("require(a.size in 1..64) { \"length must be 1 to 64\" }\ncheck(x > 0)\ncheck(y) { \"y\" }")
        val first = assertIs<Stmt.Guard>(stmts[0])
        assertEquals(GuardKind.REQUIRE, first.kind)
        assertEquals("length must be 1 to 64", first.message)
        assertEquals(GuardKind.CHECK, assertIs<Stmt.Guard>(stmts[1]).kind)
        assertNull(assertIs<Stmt.Guard>(stmts[1]).message)
        assertEquals("y", assertIs<Stmt.Guard>(stmts[2]).message)
    }

    @Test
    fun targetCommentsBecomeTargetGhosts() {
        val stmts = body("val i = 1\n//@target a[i] == a[i - 1]\nreturn")
        val ghost = assertIs<Stmt.TargetGhost>(stmts[1])
        assertEquals("(== ([] a i) ([] a (- i 1)))", sexpr(ghost.condition))
        assertEquals(3, ghost.span.line)
        assertIs<Stmt.Return>(stmts[2])
    }

    @Test
    fun lineBreaksEndExpressions() {
        val stmts = body("val x = a\n-b")
        assertEquals(2, stmts.size)
        assertIs<Expr.Name>(assertIs<Stmt.VarDecl>(stmts[0]).init)
        val joined = assertIs<Stmt.VarDecl>(body("val x = a &&\n b\n || c").single())
        assertEquals("(|| (&& a b) c)", sexpr(joined.init))
        val inParens = assertIs<Stmt.VarDecl>(body("val x = (a\n - b)").single())
        assertEquals("(- a b)", sexpr(inParens.init))
        val program = parse("fun f() {\n    return\n}\nfun g(): Int {\n    return 1\n}")
        assertNull(assertIs<Stmt.Return>(program.functions[0].body.single()).value)
        assertNotNull(assertIs<Stmt.Return>(program.functions[1].body.single()).value)
    }

    @Test
    fun functionsParamsAndReturnTypes() {
        val program = parse("fun contract(a: IntArray, xs: MutableList<Interval>) {\n}\nfun solve(g: Graph): List<Edge> {\n return listOf<Edge>()\n}")
        val contract = program.functions[0]
        assertEquals(KiteType.Unit, contract.returnType)
        assertEquals(listOf(KiteType.IntArray, KiteType.ListOf(KiteType.Interval, mutable = true)), contract.params.map { it.type })
        assertEquals(KiteType.ListOf(KiteType.Edge), program.functions[1].returnType)
    }

    @Test
    fun nodeIdsArePreorder() {
        val program = parse("fun f(a: Int): Int {\n    return a + 1\n}")
        val f = program.functions.single()
        assertEquals(0, f.id)
        assertEquals(1, f.params.single().id)
        val ret = assertIs<Stmt.Return>(f.body.single())
        assertEquals(2, ret.id)
        val sum = assertIs<Expr.Binary>(ret.value)
        assertEquals(listOf(3, 4, 5), listOf(sum.id, sum.left.id, sum.right.id))
    }

    @Test
    fun nodeIdsAreUniqueAndSequential() {
        val program = parse(LONGEST_RUN)
        val ids = mutableListOf<Int>()
        for (f in program.functions) {
            ids += f.id
            f.params.forEach { ids += it.id }
            forEachStmt(f.body) { s ->
                ids += s.id
                if (s is Stmt.When) s.arms.forEach { ids += it.id }
                s.expressions().forEach { root -> forEachExpr(root) { ids += it.id } }
            }
        }
        assertEquals(ids.indices.toList(), ids.sorted())
        // Parents precede their children.
        val first = assertIs<Stmt.VarDecl>(program.functions.single().body.first())
        assertTrue(first.id < first.init.id)
        assertTrue(first.init.children().isEmpty())
    }

    @Test
    fun printerRoundTrips() {
        for (source in listOf("a[i] >= a[i - 1]", "(a + b) * c", "x in -1000..1000", "-(-x)", "!(a && b) || c", "(1 + 2).toLong()", "1 - (2 - 3)")) {
            val printed = ExprPrinter.print(expr(source))
            assertEquals(shape(source), shape(printed), "Printed <$source> as <$printed>")
        }
        assertEquals("a[i] >= a[i - 1]", ExprPrinter.print(expr("a[i] >= a[i - 1]")))
    }

    // ---------------------------------------------------------------- rejected syntax

    @Test
    fun incrementInsideAnExpressionIsRejected() {
        assertParseError("fun f() {\n val y = x++\n}", "only allowed as a statement")
        assertParseError("fun f() {\n a[i++] = 1\n}", "only allowed as a statement")
        assertParseError("fun f() {\n ++x\n}", "only allowed after a variable")
    }

    @Test
    fun forbiddenDeclarationsAreRejected() {
        assertParseError("class A", "Classes")
        assertParseError("object O", "Classes")
        assertParseError("interface I", "Classes")
        assertParseError("val x = 1", "Top-level properties")
        assertParseError("fun <T> id(x: T): T {\n return x\n}", "Generic functions")
        assertParseError("fun f(x: Int = 3) {\n}", "Default parameter")
        assertParseError("fun f(x: Int?) {\n}", "Nullable")
        assertParseError("fun f(x: Double) {\n}", "Floating-point")
        assertParseError("fun f(g: (Int) -> Int) {\n}", "Function types")
        assertParseError("fun f(xs: List<IntArray>) {\n}", "List element type")
        assertParseError("fun f(m: Map<Int, Int>) {\n}", "Generic type")
        assertParseError("fun f() = 1", "Expression-bodied")
    }

    @Test
    fun forbiddenStatementsAndExpressionsAreRejected() {
        assertParseError("fun f() {\n val g = { 1 }\n}", "Lambdas")
        assertParseError("fun f(a: IntArray) {\n a.forEach { }\n}", "Lambdas")
        assertParseError("fun f() {\n val x = null\n}", "null")
        assertParseError("fun f() {\n try {\n } catch (e: Exception) {\n }\n}", "Exceptions")
        assertParseError("fun f() {\n throw Exception()\n}", "Exceptions")
        assertParseError("fun f() {\n g(x = 1)\n}", "Named arguments")
        assertParseError("fun f() {\n while (true) {\n break@loop\n }\n}", "Labels")
        assertParseError("fun f() {\n loop@ while (true) {\n }\n}", "Labels")
        assertParseError("fun f() {\n val y = a?.size\n}", "Null-safety")
        assertParseError("fun f() {\n val r = ::g\n}", "Function references")
        assertParseError("fun f() {\n fun g() {\n }\n}", "Local functions")
        assertParseError("fun f() {\n val x = 1 val y = 2\n}", "new line")
        assertParseError("fun f() {\n if (x = 1) {\n }\n}", "Assignments are statements")
        assertParseError("fun f() {\n val x = y in 0 until 5\n}", "closed range")
        assertParseError("fun f() {\n val x = if (a) 1\n}", "'else' branch")
        assertParseError("//@target x > 0\nfun f() {\n}", "inside a function")
    }

    @Test
    fun errorsCarryAccurateSpans() {
        val diagnostic = parseError("fun f() {\n    val y = x++\n}")
        assertEquals(SourceSpan(2, 14, 2), diagnostic.span)
    }

    private companion object {
        val LONGEST_RUN = """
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
