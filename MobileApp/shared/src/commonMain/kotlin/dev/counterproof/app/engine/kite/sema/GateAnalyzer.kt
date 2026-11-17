package dev.counterproof.app.engine.kite.sema

import dev.counterproof.app.engine.kite.ast.BinaryOp
import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.ForIterable
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.Program
import dev.counterproof.app.engine.kite.ast.RangeKind
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.UnaryOp
import dev.counterproof.app.engine.kite.ast.children
import dev.counterproof.app.engine.kite.parse.ExprPrinter
import dev.counterproof.app.engine.kite.parse.Precedence
import kotlinx.serialization.Serializable

/** The comparison an atom performs; [BOOL] is a bare Boolean value (a name, a call, a BooleanArray element...). */
@Serializable
enum class AtomKind { EQ, NE, LT, LE, GT, GE, BOOL }

/**
 * One atomic condition. [siteId] is the node id of the branching construct that owns it: the `if` / `while` /
 * `for` / `when` / guard / `//@target` statement, an if-expression, or a free-standing `&&` / `||` / `in` expression.
 * [text] is the atom in canonical Kite source (`a[i] >= a[i - 1]`).
 */
@Serializable
data class AtomInfo(val atomId: Int, val siteId: Int, val kind: AtomKind, val text: String)

/**
 * [nodeAtoms] maps the node id that evaluates an atom to its atom ids: a comparison or Boolean leaf maps to one
 * atom, an [Expr.InRange] to two (`value >= low`, `value <= high`), a `when` branch constant to its `subject == c`
 * atom, and a [Stmt.For] to its implicit non-empty test.
 */
data class GateAnalysis(val atoms: List<AtomInfo>, val nodeAtoms: Map<Int, List<Int>>)

/**
 * Epic 1 part of the gate analysis (blueprint Section 4.1): numbers every atomic condition of a program with
 * sequential ids in a deterministic pre-order walk. Conditions are split at `&&`, `||` and `!`; `x in a..b` gives two
 * atoms; each `for` loop contributes one atom for its non-empty test (`start <= end`, `start < end`, `start >= end`,
 * or `size > 0`). Guard chains are added in Epic 4.
 */
object GateAnalyzer {
    fun analyze(program: Program, exprTypes: Map<Int, KiteType> = emptyMap()): GateAnalysis {
        val walker = Walker(exprTypes)
        for (function in program.functions) walker.block(function.body)
        return GateAnalysis(walker.atoms.toList(), walker.nodeAtoms.mapValues { it.value.toList() })
    }

    private class Walker(private val exprTypes: Map<Int, KiteType>) {
        val atoms = mutableListOf<AtomInfo>()
        val nodeAtoms = mutableMapOf<Int, MutableList<Int>>()

        fun block(body: List<Stmt>) {
            for (s in body) stmt(s)
        }

        private fun stmt(s: Stmt) {
            when (s) {
                is Stmt.VarDecl -> expr(s.init)

                is Stmt.Assign -> {
                    expr(s.target)
                    expr(s.value)
                }

                is Stmt.IncDec -> expr(s.target)

                is Stmt.If -> {
                    condition(s.condition, s.id)
                    block(s.thenBody)
                    s.elseBody?.let { block(it) }
                }

                is Stmt.While -> {
                    condition(s.condition, s.id)
                    block(s.body)
                }

                is Stmt.For -> {
                    loopAtom(s)
                    when (val iterable = s.iterable) {
                        is ForIterable.Range -> {
                            expr(iterable.start)
                            expr(iterable.end)
                            iterable.step?.let { expr(it) }
                        }

                        is ForIterable.Each -> expr(iterable.collection)
                    }
                    block(s.body)
                }

                is Stmt.When -> {
                    expr(s.subject)
                    val subject = ExprPrinter.print(s.subject, Precedence.EQUALITY + 1)
                    for (arm in s.arms) {
                        for (constant in arm.constants) {
                            atom(constant.id, s.id, AtomKind.EQ, "$subject == ${ExprPrinter.print(constant, Precedence.EQUALITY + 1)}")
                        }
                        block(arm.body)
                    }
                    s.elseBody?.let { block(it) }
                }

                is Stmt.Return -> s.value?.let { expr(it) }

                is Stmt.Break, is Stmt.Continue -> Unit

                is Stmt.Guard -> condition(s.condition, s.id)

                is Stmt.ExprStmt -> expr(s.expr)

                is Stmt.TargetGhost -> condition(s.condition, s.id)
            }
        }

        private fun loopAtom(s: Stmt.For) {
            when (val iterable = s.iterable) {
                is ForIterable.Range -> {
                    val (kind, symbol) = when (iterable.kind) {
                        RangeKind.RANGE_TO -> AtomKind.LE to "<="
                        RangeKind.UNTIL -> AtomKind.LT to "<"
                        RangeKind.DOWN_TO -> AtomKind.GE to ">="
                    }
                    val start = ExprPrinter.print(iterable.start, Precedence.COMPARISON + 1)
                    val end = ExprPrinter.print(iterable.end, Precedence.COMPARISON + 1)
                    atom(s.id, s.id, kind, "$start $symbol $end")
                }

                is ForIterable.Each -> {
                    val collection = iterable.collection
                    val owner = if (collection is Expr.Member && collection.name == "indices") collection.target else collection
                    val size = if (exprTypes[owner.id] == KiteType.String) "length" else "size"
                    atom(s.id, s.id, AtomKind.GT, "${ExprPrinter.print(owner, Precedence.POSTFIX)}.$size > 0")
                }
            }
        }

        /** Splits a branching condition into atoms owned by [site]. */
        private fun condition(e: Expr, site: Int) {
            when {
                e is Expr.Binary && e.op.isLogical -> {
                    condition(e.left, site)
                    condition(e.right, site)
                }

                e is Expr.Unary && e.op == UnaryOp.NOT -> condition(e.operand, site)

                e is Expr.InRange -> {
                    val value = ExprPrinter.print(e.value, Precedence.COMPARISON + 1)
                    atom(e.id, site, AtomKind.GE, "$value >= ${ExprPrinter.print(e.low, Precedence.COMPARISON + 1)}")
                    atom(e.id, site, AtomKind.LE, "$value <= ${ExprPrinter.print(e.high, Precedence.COMPARISON + 1)}")
                    e.children().forEach { expr(it) }
                }

                e is Expr.Binary && e.op.isComparison -> {
                    atom(e.id, site, comparisonKind(e.op), ExprPrinter.print(e))
                    e.children().forEach { expr(it) }
                }

                else -> {
                    atom(e.id, site, AtomKind.BOOL, ExprPrinter.print(e))
                    if (e is Expr.IfExpr) expr(e) else e.children().forEach { expr(it) }
                }
            }
        }

        /** Walks an expression outside a condition, finding nested branching sites. */
        private fun expr(e: Expr) {
            when {
                (e is Expr.Binary && e.op.isLogical) || e is Expr.InRange -> condition(e, e.id)

                e is Expr.IfExpr -> {
                    condition(e.condition, e.id)
                    expr(e.thenExpr)
                    expr(e.elseExpr)
                }

                else -> e.children().forEach { expr(it) }
            }
        }

        private fun atom(nodeId: Int, siteId: Int, kind: AtomKind, text: String) {
            val id = atoms.size
            atoms += AtomInfo(id, siteId, kind, text)
            nodeAtoms.getOrPut(nodeId) { mutableListOf() } += id
        }

        private fun comparisonKind(op: BinaryOp): AtomKind = when (op) {
            BinaryOp.EQ -> AtomKind.EQ
            BinaryOp.NE -> AtomKind.NE
            BinaryOp.LT -> AtomKind.LT
            BinaryOp.LE -> AtomKind.LE
            BinaryOp.GT -> AtomKind.GT
            else -> AtomKind.GE
        }
    }
}
