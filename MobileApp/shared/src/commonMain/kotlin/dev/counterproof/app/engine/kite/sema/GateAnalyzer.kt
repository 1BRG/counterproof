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
import dev.counterproof.app.engine.proximity.ChainTable
import dev.counterproof.app.engine.proximity.Gate
import dev.counterproof.app.engine.proximity.GateChain
import dev.counterproof.app.engine.proximity.GateChains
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
 * atom, and a [Stmt.For] to its implicit non-empty test. [chains] holds the compile-time gate chains.
 */
data class GateAnalysis(val atoms: List<AtomInfo>, val nodeAtoms: Map<Int, List<Int>>, val chains: ChainTable = ChainTable.Empty)

/**
 * The gate analysis of blueprint Section 4.1.
 *
 * **Atoms.** Every atomic condition of a program gets a sequential id in a deterministic pre-order walk. Conditions
 * are split at `&&`, `||` and `!`; `x in a..b` gives two atoms; each `for` loop contributes one atom for its non-empty
 * test (`start <= end`, `start < end`, `start >= end`, or `size > 0`).
 *
 * **Gate chains** ([ChainTable]), built from the AST:
 * 1. A statement starts from the chain of its enclosing statement (empty at the top of a function).
 * 2. The then-branch of `if (c)` appends `chain(c, true)`, the else-branch `chain(c, false)`.
 * 3. A `while (c)` body appends `chain(c, true)`; a `for` body appends its non-empty atom as a true gate; a `when`
 *    arm appends "every earlier constant false, then one of its constants true".
 * 4. After a sibling that always exits when its condition holds (`if (c) return`, `break`, `continue`, `error(...)`),
 *    the following statements append `chain(c, false)`; after `require(c)` / `check(c)` they append `chain(c, true)`.
 * 5. Everything inside a helper is prefixed with the shortest chain of any call site, to a depth of three calls.
 *    `solve`, `contract` and functions nobody else calls are roots with an empty prefix.
 *
 * Compound conditions expand by short-circuit order (`p && q` false = `p` false, or `p` true then `q` false, ...).
 * Alternatives are capped at eight per target, shortest first (see [GateChains]).
 */
object GateAnalyzer {
    fun analyze(program: Program, exprTypes: Map<Int, KiteType> = emptyMap(), bindings: Map<Int, Int> = emptyMap()): GateAnalysis {
        val walker = Walker(exprTypes)
        for (function in program.functions) walker.block(function.body)
        val nodeAtoms = walker.nodeAtoms.mapValues { it.value.toList() }
        val chains = ChainBuilder(program, nodeAtoms, walker.atoms.size, bindings).build()
        return GateAnalysis(walker.atoms.toList(), nodeAtoms, chains)
    }

    /** Names whose function is always a chain root (an entry point of a lane or of the contract). */
    val ENTRY_POINTS: Set<String> = setOf("solve", Purity.CONTRACT)

    /** How many call levels a helper's chain prefix follows (blueprint rule 5). */
    const val CALL_PREFIX_DEPTH = 3

    private class CallSite(val caller: Int, val callee: Int, val chains: List<GateChain>)

    private class ChainBuilder(
        private val program: Program,
        private val nodeAtoms: Map<Int, List<Int>>,
        atomCount: Int,
        private val bindings: Map<Int, Int>,
    ) {
        private val functionIndex: Map<Int, Int> = program.functions.withIndex().associate { it.value.id to it.index }
        private val statementFn = LinkedHashMap<Int, Int>()
        private val statements = LinkedHashMap<Int, List<GateChain>>()
        private val satisfyFn = LinkedHashMap<Int, Int>()
        private val satisfy = LinkedHashMap<Int, List<GateChain>>()
        private val atomFn = IntArray(atomCount) { -1 }
        private val atomReach = arrayOfNulls<List<GateChain>>(atomCount)
        private val callSites = ArrayList<CallSite>()
        private var fn = 0

        fun build(): ChainTable {
            for ((i, f) in program.functions.withIndex()) {
                fn = i
                block(f.body, GateChains.Unconditional)
            }
            val prefix = prefixes()
            fun prefixed(owner: Int, local: List<GateChain>): List<GateChain> = GateChains.then(listOf(prefix[owner]), local)
            return ChainTable(
                statements = statements.mapValues { (id, local) -> prefixed(statementFn.getValue(id), local) },
                atomReach = List(atomReach.size) { a ->
                    val local = atomReach[a] ?: GateChains.Unconditional
                    if (atomFn[a] >= 0) prefixed(atomFn[a], local) else local
                },
                satisfy = satisfy.mapValues { (id, local) -> prefixed(satisfyFn.getValue(id), local) },
            )
        }

        /** Rule 5: per function, the shortest chain of any call site (relaxed [CALL_PREFIX_DEPTH] times from the roots). */
        private fun prefixes(): Array<GateChain> {
            val n = program.functions.size
            val calledByOthers = BooleanArray(n)
            for (site in callSites) if (site.caller != site.callee) calledByOthers[site.callee] = true
            val root = BooleanArray(n) { program.functions[it].name in ENTRY_POINTS || !calledByOthers[it] }
            var known = arrayOfNulls<GateChain>(n)
            for (i in 0 until n) if (root[i]) known[i] = GateChain.Empty
            repeat(CALL_PREFIX_DEPTH) {
                val next = known.copyOf()
                for (site in callSites) {
                    if (root[site.callee]) continue
                    val callerPrefix = known[site.caller] ?: continue
                    val candidate = callerPrefix + site.chains.first()
                    val current = next[site.callee]
                    if (current == null || candidate.size < current.size) next[site.callee] = candidate
                }
                known = next
            }
            return Array(n) { known[it] ?: GateChain.Empty }
        }

        private fun block(body: List<Stmt>, context: List<GateChain>) {
            var c = context
            for (s in body) c = stmt(s, c)
        }

        /** Records [s] under context [c] and returns the context of the statements after it. */
        private fun stmt(s: Stmt, c: List<GateChain>): List<GateChain> {
            statements[s.id] = c
            statementFn[s.id] = fn
            return when (s) {
                is Stmt.VarDecl -> c.also { walk(s.init, c) }

                is Stmt.Assign -> c.also {
                    walk(s.target, c)
                    walk(s.value, c)
                }

                is Stmt.IncDec -> c.also { walk(s.target, c) }

                is Stmt.If -> {
                    walk(s.condition, c)
                    val whenTrue = condition(s.condition, true)
                    val whenFalse = condition(s.condition, false)
                    block(s.thenBody, GateChains.then(c, whenTrue))
                    s.elseBody?.let { block(it, GateChains.then(c, whenFalse)) }
                    val thenExits = exits(s.thenBody)
                    val elseExits = s.elseBody?.let { exits(it) } ?: false
                    when {
                        thenExits && !elseExits -> GateChains.then(c, whenFalse)
                        elseExits && !thenExits -> GateChains.then(c, whenTrue)
                        else -> c
                    }
                }

                is Stmt.While -> c.also {
                    walk(s.condition, c)
                    block(s.body, GateChains.then(c, condition(s.condition, true)))
                }

                is Stmt.For -> c.also {
                    when (val iterable = s.iterable) {
                        is ForIterable.Range -> {
                            walk(iterable.start, c)
                            walk(iterable.end, c)
                            iterable.step?.let { walk(it, c) }
                        }

                        is ForIterable.Each -> walk(iterable.collection, c)
                    }
                    val atom = nodeAtoms[s.id]?.firstOrNull()
                    if (atom == null) {
                        block(s.body, c)
                    } else {
                        reach(atom, c)
                        block(s.body, GateChains.then(c, GateChains.single(Gate(atom, true))))
                    }
                }

                is Stmt.When -> c.also { whenStmt(s, c) }

                is Stmt.Return -> c.also { s.value?.let { walk(it, c) } }

                is Stmt.Break, is Stmt.Continue -> c

                is Stmt.Guard -> {
                    walk(s.condition, c)
                    val ok = GateChains.then(c, condition(s.condition, true))
                    satisfy[s.id] = ok
                    satisfyFn[s.id] = fn
                    ok
                }

                is Stmt.ExprStmt -> c.also { walk(s.expr, c) }

                is Stmt.TargetGhost -> c.also {
                    walk(s.condition, c)
                    satisfy[s.id] = GateChains.then(c, condition(s.condition, true))
                    satisfyFn[s.id] = fn
                }
            }
        }

        /** Constants are tested in order; reaching constant k means every earlier one was false. */
        private fun whenStmt(s: Stmt.When, c: List<GateChain>) {
            walk(s.subject, c)
            val earlierFalse = ArrayList<Gate>()
            for (arm in s.arms) {
                val alternatives = ArrayList<GateChain>()
                for (constant in arm.constants) {
                    val atom = nodeAtoms[constant.id]?.firstOrNull() ?: continue
                    reach(atom, GateChains.then(c, listOf(GateChain(earlierFalse.toList()))))
                    alternatives += GateChain(earlierFalse + Gate(atom, true))
                    earlierFalse += Gate(atom, false)
                }
                val armChains = if (alternatives.isEmpty()) GateChains.Unconditional else GateChains.normalize(alternatives)
                block(arm.body, GateChains.then(c, armChains))
            }
            s.elseBody?.let { block(it, GateChains.then(c, listOf(GateChain(earlierFalse.toList())))) }
        }

        /** Walks an expression evaluated under [r], recording the reach of its atoms and of its user-function calls. */
        private fun walk(e: Expr, r: List<GateChain>) {
            when {
                e is Expr.Binary && e.op == BinaryOp.AND -> {
                    walk(e.left, r)
                    walk(e.right, GateChains.then(r, condition(e.left, true)))
                }

                e is Expr.Binary && e.op == BinaryOp.OR -> {
                    walk(e.left, r)
                    walk(e.right, GateChains.then(r, condition(e.left, false)))
                }

                e is Expr.InRange -> {
                    walk(e.value, r)
                    walk(e.low, r)
                    walk(e.high, r)
                    val atoms = nodeAtoms[e.id].orEmpty()
                    atoms.getOrNull(0)?.let { reach(it, r) }
                    atoms.getOrNull(1)?.let { high -> reach(high, GateChains.then(r, GateChains.single(Gate(atoms[0], true)))) }
                }

                e is Expr.IfExpr -> {
                    walk(e.condition, r)
                    walk(e.thenExpr, GateChains.then(r, condition(e.condition, true)))
                    walk(e.elseExpr, GateChains.then(r, condition(e.condition, false)))
                    nodeAtoms[e.id]?.forEach { reach(it, r) }
                }

                else -> {
                    e.children().forEach { walk(it, r) }
                    nodeAtoms[e.id]?.forEach { reach(it, r) }
                    if (e is Expr.Call) {
                        val callee = bindings[e.id]?.let { functionIndex[it] }
                        if (callee != null) callSites += CallSite(fn, callee, r)
                    }
                }
            }
        }

        private fun reach(atom: Int, r: List<GateChain>) {
            if (atom !in atomReach.indices) return
            atomReach[atom] = r
            atomFn[atom] = fn
        }

        /** `chain(c, wanted)` of blueprint Section 4.1, expanded by short-circuit order. */
        fun condition(e: Expr, wanted: Boolean): List<GateChain> = when {
            e is Expr.Binary && e.op == BinaryOp.AND -> if (wanted) {
                GateChains.then(condition(e.left, true), condition(e.right, true))
            } else {
                GateChains.either(condition(e.left, false), GateChains.then(condition(e.left, true), condition(e.right, false)))
            }

            e is Expr.Binary && e.op == BinaryOp.OR -> if (wanted) {
                GateChains.either(condition(e.left, true), GateChains.then(condition(e.left, false), condition(e.right, true)))
            } else {
                GateChains.then(condition(e.left, false), condition(e.right, false))
            }

            e is Expr.Unary && e.op == UnaryOp.NOT -> condition(e.operand, !wanted)

            e is Expr.InRange -> {
                val atoms = nodeAtoms[e.id].orEmpty()
                if (atoms.size < 2) {
                    GateChains.Unconditional
                } else if (wanted != e.negated) {
                    listOf(GateChain.of(Gate(atoms[0], true), Gate(atoms[1], true)))
                } else {
                    listOf(GateChain.of(Gate(atoms[0], false)), GateChain.of(Gate(atoms[0], true), Gate(atoms[1], false)))
                }
            }

            else -> nodeAtoms[e.id]?.firstOrNull()?.let { GateChains.single(Gate(it, wanted)) } ?: GateChains.Unconditional
        }

        private fun exits(body: List<Stmt>): Boolean = body.any { alwaysExits(it) }

        /** Whether [s] leaves the enclosing block on every path (`return`, `break`, `continue`, `error(...)`). */
        private fun alwaysExits(s: Stmt): Boolean = when (s) {
            is Stmt.Return, is Stmt.Break, is Stmt.Continue -> true

            is Stmt.ExprStmt -> {
                val call = s.expr
                call is Expr.Call && call.callee == "error" && call.receiver == null && bindings[call.id] == null
            }

            is Stmt.If -> s.elseBody?.let { exits(s.thenBody) && exits(it) } ?: false

            is Stmt.When -> s.elseBody?.let { e -> exits(e) && s.arms.all { exits(it.body) } } ?: false

            else -> false
        }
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
