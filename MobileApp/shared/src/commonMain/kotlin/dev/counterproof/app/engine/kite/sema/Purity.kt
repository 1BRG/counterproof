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
 * Write-effect rules that need no runtime support:
 *
 * 1. `fun contract(...)` returns no value and never writes to its parameters (blueprint Section 3.1).
 * 2. A `//@target` condition has no side effects: it may not call a mutating built-in (`add`, `sort`, `put`,
 *    `swap`, ...) or a helper function that writes to one of its parameters. The VM evaluates the condition in ghost
 *    mode and discards what it allocates, but it cannot undo a write to an object that existed before.
 *
 * A write is an element assignment or `++`/`--` (`a[i] = v`), a mutating method (`a.sort()`, `a.fill(v)`,
 * `list.add(x)`, `map.put(k, v)`, ...), `swap(a, i, j)`, or passing the parameter to a helper function that writes to
 * it. Local aliases (`val b = a`, `if (c) a else b`) and aliases returned by helpers (`fun id(a: IntArray) = a`) are
 * followed. Function summaries are computed interprocedurally as a fixpoint.
 */
class Purity(private val program: Program, private val resolution: Resolution) {
    /** The parameters a function may write to ([mutated]) and those its return value may alias ([returned]). */
    private data class Summary(val mutated: Set<Int> = emptySet(), val returned: Set<Int> = emptySet())

    fun check(): List<Diagnostic> {
        val summaries = summaries()
        val diagnostics = mutableListOf<Diagnostic>()
        program.functions.firstOrNull { it.name == CONTRACT }?.let { contract -> checkContract(contract, summaries, diagnostics) }
        for (function in program.functions) checkTargets(function, summaries, diagnostics)
        return diagnostics
    }

    private fun checkContract(contract: FunDecl, summaries: Map<String, Summary>, diagnostics: MutableList<Diagnostic>) {
        if (contract.returnType != KiteType.Unit) {
            diagnostics += Diagnostic(contract.span, "'contract' must not return a value; remove ': ${contract.returnType}'")
        }
        MutationScan(contract, summaries) { params, span, action ->
            for (index in params.sorted()) {
                diagnostics += Diagnostic(span, "'contract' must not modify its parameter '${contract.params[index].name}' ($action)")
            }
        }.run()
    }

    private fun checkTargets(function: FunDecl, summaries: Map<String, Summary>, diagnostics: MutableList<Diagnostic>) {
        forEachStmt(function.body) { s ->
            if (s !is Stmt.TargetGhost) return@forEachStmt
            forEachExpr(s.condition) { e ->
                if (e !is Expr.Call) return@forEachExpr
                val effect = writeEffect(e, summaries) ?: return@forEachExpr
                diagnostics += Diagnostic(e.span, "A //@target condition must not have side effects ($effect)")
            }
        }
    }

    /** Why [call] may write to an object it can reach, or null when it cannot. */
    private fun writeEffect(call: Expr.Call, summaries: Map<String, Summary>): String? {
        if (call.receiver != null) return if (Builtins.isMutatingMethod(call.callee)) "${call.callee}() modifies its receiver" else null
        val function = userFunction(call)
        if (function != null) {
            return if (summaries[function.name]?.mutated.orEmpty().isNotEmpty()) "'${function.name}' modifies its arguments" else null
        }
        return if (mutatedArgumentOf(call.callee) != null) "${call.callee}() modifies its argument" else null
    }

    /** For every function, the parameters it may write to and those its result may alias, directly or through calls. */
    private fun summaries(): Map<String, Summary> {
        val summaries = mutableMapOf<String, Summary>()
        for (function in program.functions) summaries[function.name] = Summary()
        var changed = true
        while (changed) {
            changed = false
            for (function in program.functions) {
                val mutated = mutableSetOf<Int>()
                val scan = MutationScan(function, summaries) { params, _, _ -> mutated += params }
                scan.run()
                val next = Summary(mutated.toSet(), scan.returned.toSet())
                if (next != summaries[function.name]) {
                    summaries[function.name] = next
                    changed = true
                }
            }
        }
        return summaries
    }

    private fun userFunction(call: Expr.Call): FunDecl? {
        if (call.receiver != null) return null
        val function = resolution.functions[call.callee] ?: return null
        return if (resolution.bindings[call.id] == function.id) function else null
    }

    private fun mutatedArgumentOf(name: String): Int? = Builtins.named(name).firstOrNull { it.form == BuiltinForm.FUNCTION && it.mutatedArgument != null }?.mutatedArgument

    private inner class MutationScan(
        private val function: FunDecl,
        private val summaries: Map<String, Summary>,
        private val onMutation: (params: Set<Int>, span: SourceSpan, action: String) -> Unit,
    ) {
        /** Declaration id to the parameter indices it may alias. */
        private val aliases = mutableMapOf<Int, Set<Int>>()

        /** The parameter indices a value returned by [function] may alias (filled by [run]). */
        val returned = mutableSetOf<Int>()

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
            forEachStmt(function.body) { s ->
                scan(s)
                if (s is Stmt.Return) s.value?.let { returned += aliasOf(it) }
            }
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
            val function = userFunction(e)
            if (function != null) {
                for (index in summaries[function.name]?.mutated.orEmpty().sorted()) {
                    e.args.getOrNull(index)?.let { report(aliasOf(it), e.span, "passed to '${e.callee}', which modifies it") }
                }
                return
            }
            val index = mutatedArgumentOf(e.callee)
            if (index != null) e.args.getOrNull(index)?.let { report(aliasOf(it), e.span, "${e.callee}()") }
        }

        private fun report(params: Set<Int>, span: SourceSpan, action: String) {
            if (params.isNotEmpty()) onMutation(params, span, action)
        }

        private fun aliasOf(e: Expr): Set<Int> = when (e) {
            is Expr.Name -> resolution.bindings[e.id]?.let { aliases[it] }.orEmpty()

            is Expr.IfExpr -> aliasOf(e.thenExpr) + aliasOf(e.elseExpr)

            is Expr.Call -> {
                val callee = userFunction(e)
                if (callee == null) {
                    emptySet()
                } else {
                    summaries[callee.name]?.returned.orEmpty().flatMapTo(mutableSetOf()) { i -> e.args.getOrNull(i)?.let { aliasOf(it) }.orEmpty() }
                }
            }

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
