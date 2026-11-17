package dev.counterproof.app.engine.kite.sema

import dev.counterproof.app.engine.kite.ast.AssignOp
import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.FunDecl
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.Program
import dev.counterproof.app.engine.kite.ast.SourceSpan
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.expressions
import dev.counterproof.app.engine.kite.ast.forEachExpr
import dev.counterproof.app.engine.kite.ast.forEachStmt

/**
 * Enforces the contract rules of blueprint Section 3.1: `fun contract(...)` returns no value and never writes to
 * its parameters.
 *
 * A write is an element assignment or `++`/`--` (`a[i] = v`), a mutating method (`a.sort()`, `a.fill(v)`,
 * `list.add(x)`, `map.put(k, v)`, ...), `swap(a, i, j)`, or passing the parameter to a helper function that writes to
 * it (computed interprocedurally as a fixpoint). Local aliases (`val b = a`) are followed.
 */
class Purity(private val program: Program, private val resolution: Resolution) {
    fun check(): List<Diagnostic> {
        val contract = program.functions.firstOrNull { it.name == CONTRACT } ?: return emptyList()
        val diagnostics = mutableListOf<Diagnostic>()
        if (contract.returnType != KiteType.Unit) {
            diagnostics += Diagnostic(contract.span, "'contract' must not return a value; remove ': ${contract.returnType}'")
        }
        val summaries = mutatedParameters()
        MutationScan(contract, summaries) { params, span, action ->
            for (index in params.sorted()) {
                diagnostics += Diagnostic(span, "'contract' must not modify its parameter '${contract.params[index].name}' ($action)")
            }
        }.run()
        return diagnostics
    }

    /** For every function, the indices of the parameters it may write to, directly or through calls. */
    private fun mutatedParameters(): Map<String, Set<Int>> {
        val summaries = mutableMapOf<String, Set<Int>>()
        for (function in program.functions) summaries[function.name] = emptySet()
        var changed = true
        while (changed) {
            changed = false
            for (function in program.functions) {
                val mutated = mutableSetOf<Int>()
                MutationScan(function, summaries) { params, _, _ -> mutated += params }.run()
                if (mutated != summaries[function.name]) {
                    summaries[function.name] = mutated.toSet()
                    changed = true
                }
            }
        }
        return summaries
    }

    private inner class MutationScan(
        private val function: FunDecl,
        private val summaries: Map<String, Set<Int>>,
        private val onMutation: (params: Set<Int>, span: SourceSpan, action: String) -> Unit,
    ) {
        /** Declaration id to the parameter indices it may alias. */
        private val aliases = mutableMapOf<Int, Set<Int>>()

        fun run() {
            function.params.forEachIndexed { index, param -> aliases[param.id] = setOf(index) }
            var changed = true
            while (changed) {
                changed = false
                forEachStmt(function.body) { s ->
                    if (s is Stmt.VarDecl && merge(s.id, aliasOf(s.init))) changed = true
                    if (s is Stmt.Assign && s.op == AssignOp.SET) {
                        val decl = (s.target as? Expr.Name)?.let { resolution.bindings[it.id] }
                        if (decl != null && merge(decl, aliasOf(s.value))) changed = true
                    }
                }
            }
            forEachStmt(function.body) { s -> scan(s) }
        }

        private fun scan(s: Stmt) {
            when (s) {
                is Stmt.Assign -> (s.target as? Expr.Index)?.let { report(aliasOf(it.target), s.span, "element assignment") }
                is Stmt.IncDec -> (s.target as? Expr.Index)?.let { report(aliasOf(it.target), s.span, "element ${if (s.increment) "++" else "--"}") }
                else -> Unit
            }
            for (root in s.expressions()) forEachExpr(root) { e -> if (e is Expr.Call) call(e) }
        }

        private fun call(e: Expr.Call) {
            val receiver = e.receiver
            if (receiver != null) {
                if (Builtins.isMutatingMethod(e.callee)) report(aliasOf(receiver), e.span, "${e.callee}()")
                return
            }
            val function = resolution.functions[e.callee]
            if (function != null && resolution.bindings[e.id] == function.id) {
                val mutated = summaries[e.callee].orEmpty()
                for (index in mutated.sorted()) {
                    e.args.getOrNull(index)?.let { report(aliasOf(it), e.span, "passed to '${e.callee}', which modifies it") }
                }
                return
            }
            val index = Builtins.named(e.callee).firstOrNull { it.form == BuiltinForm.FUNCTION && it.mutatedArgument != null }?.mutatedArgument
            if (index != null) e.args.getOrNull(index)?.let { report(aliasOf(it), e.span, "${e.callee}()") }
        }

        private fun report(params: Set<Int>, span: SourceSpan, action: String) {
            if (params.isNotEmpty()) onMutation(params, span, action)
        }

        private fun aliasOf(e: Expr): Set<Int> = when (e) {
            is Expr.Name -> resolution.bindings[e.id]?.let { aliases[it] }.orEmpty()
            is Expr.IfExpr -> aliasOf(e.thenExpr) + aliasOf(e.elseExpr)
            else -> emptySet()
        }

        private fun merge(declId: Int, params: Set<Int>): Boolean {
            if (params.isEmpty()) return false
            val old = aliases[declId].orEmpty()
            val merged = old + params
            if (merged.size == old.size) return false
            aliases[declId] = merged
            return true
        }
    }

    companion object {
        const val CONTRACT = "contract"
    }
}
