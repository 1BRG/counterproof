package dev.counterproof.app.engine.kite.sema

import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.FunDecl
import dev.counterproof.app.engine.kite.ast.Program
import dev.counterproof.app.engine.kite.ast.SourceSpan
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.children
import dev.counterproof.app.engine.kite.ast.expressions

enum class DeclKind { FUNCTION, PARAM, VAL, VAR, LOOP }

/** A declaration: a function, a parameter, a `val` / `var` ([Stmt.VarDecl] id) or a loop variable ([Stmt.For] id). */
data class DeclInfo(val id: Int, val name: String, val kind: DeclKind, val span: SourceSpan)

/**
 * Name binding for a program.
 *
 * [bindings] maps the node id of every resolved [Expr.Name] to the id of its declaration, and the node id of every
 * call of a user function to that [FunDecl]'s id. Calls of built-ins and the type names in `Int.MAX_VALUE` are not bound.
 */
data class Resolution(
    val functions: Map<String, FunDecl>,
    val declarations: Map<Int, DeclInfo>,
    val bindings: Map<Int, Int>,
)

data class ResolveResult(val resolution: Resolution, val diagnostics: List<Diagnostic>)

/**
 * Binds names to declarations with lexical block scoping and enforces the structural rules that need no types:
 * unique function names, no redeclaration in one scope, read-only `val`s / parameters / loop variables, and
 * `break` / `continue` only inside loops. Functions may call each other in any order and recurse.
 */
class Resolver(private val program: Program) {
    private val diagnostics = mutableListOf<Diagnostic>()
    private val functions = mutableMapOf<String, FunDecl>()
    private val declarations = mutableMapOf<Int, DeclInfo>()
    private val bindings = mutableMapOf<Int, Int>()
    private val scopes = mutableListOf<MutableMap<String, DeclInfo>>()
    private var loopDepth = 0

    fun resolve(): ResolveResult {
        for (function in program.functions) declareFunction(function)
        for (function in program.functions) resolveFunction(function)
        return ResolveResult(Resolution(functions.toMap(), declarations.toMap(), bindings.toMap()), diagnostics.toList())
    }

    private fun declareFunction(function: FunDecl) {
        when {
            function.name in functions ->
                report(function.span, "Function '${function.name}' is already declared (Kite has no overloading)")

            Builtins.isGlobalFunction(function.name) || Builtins.staticReceiver(function.name) != null ->
                report(function.span, "'${function.name}' is a built-in and cannot be redeclared")

            else -> {
                functions[function.name] = function
                declarations[function.id] = DeclInfo(function.id, function.name, DeclKind.FUNCTION, function.span)
            }
        }
    }

    private fun resolveFunction(function: FunDecl) {
        loopDepth = 0
        scopes.clear()
        scopes += mutableMapOf()
        for (param in function.params) declare(param.name, param.id, DeclKind.PARAM, param.span)
        block(function.body)
        scopes.removeAt(scopes.lastIndex)
    }

    private fun block(body: List<Stmt>) {
        scopes += mutableMapOf()
        for (stmt in body) stmt(stmt)
        scopes.removeAt(scopes.lastIndex)
    }

    private fun stmt(s: Stmt) {
        when (s) {
            is Stmt.VarDecl -> {
                expr(s.init)
                declare(s.name, s.id, if (s.mutable) DeclKind.VAR else DeclKind.VAL, s.span)
            }

            is Stmt.Assign -> {
                assignTarget(s.target)
                expr(s.value)
            }

            is Stmt.IncDec -> assignTarget(s.target)

            is Stmt.If -> {
                expr(s.condition)
                block(s.thenBody)
                s.elseBody?.let { block(it) }
            }

            is Stmt.While -> {
                expr(s.condition)
                loop { block(s.body) }
            }

            is Stmt.For -> {
                s.iterable.expressions().forEach { expr(it) }
                scopes += mutableMapOf()
                declare(s.variable, s.id, DeclKind.LOOP, s.span)
                loop { block(s.body) }
                scopes.removeAt(scopes.lastIndex)
            }

            is Stmt.When -> {
                expr(s.subject)
                for (arm in s.arms) {
                    arm.constants.forEach { expr(it) }
                    block(arm.body)
                }
                s.elseBody?.let { block(it) }
            }

            is Stmt.Return -> s.value?.let { expr(it) }

            is Stmt.Break -> if (loopDepth == 0) report(s.span, "'break' is only allowed inside a loop")

            is Stmt.Continue -> if (loopDepth == 0) report(s.span, "'continue' is only allowed inside a loop")

            is Stmt.Guard -> expr(s.condition)

            is Stmt.ExprStmt -> expr(s.expr)

            is Stmt.TargetGhost -> expr(s.condition)
        }
    }

    private inline fun loop(body: () -> Unit) {
        loopDepth++
        body()
        loopDepth--
    }

    private fun assignTarget(target: Expr) {
        if (target !is Expr.Name) {
            expr(target)
            return
        }
        val decl = lookup(target.name)
        if (decl == null) {
            report(target.span, "Unresolved reference '${target.name}'")
            return
        }
        bindings[target.id] = decl.id
        when (decl.kind) {
            DeclKind.VAL -> report(target.span, "Val '${target.name}' cannot be reassigned; declare it with 'var'")
            DeclKind.PARAM -> report(target.span, "Function parameter '${target.name}' cannot be reassigned")
            DeclKind.LOOP -> report(target.span, "Loop variable '${target.name}' cannot be reassigned")
            DeclKind.VAR, DeclKind.FUNCTION -> Unit
        }
    }

    private fun expr(e: Expr) {
        when (e) {
            is Expr.Name -> {
                val decl = lookup(e.name)
                when {
                    decl != null -> bindings[e.id] = decl.id
                    e.name in functions -> report(e.span, "Function references are not supported; call '${e.name}(...)'")
                    Builtins.staticReceiver(e.name) != null -> report(e.span, "'${e.name}' is a type, not a value")
                    else -> report(e.span, "Unresolved reference '${e.name}'")
                }
            }

            is Expr.Member -> {
                val target = e.target
                val isTypeReceiver = target is Expr.Name && Builtins.staticReceiver(target.name) != null && lookup(target.name) == null
                if (!isTypeReceiver) expr(target)
            }

            is Expr.Call -> {
                e.receiver?.let { expr(it) }
                if (e.receiver == null) {
                    val function = functions[e.callee]
                    when {
                        function != null -> bindings[e.id] = function.id
                        Builtins.isGlobalFunction(e.callee) -> Unit
                        else -> report(e.span, "Unresolved function '${e.callee}'")
                    }
                }
                e.args.forEach { expr(it) }
            }

            else -> e.children().forEach { expr(it) }
        }
    }

    private fun declare(name: String, id: Int, kind: DeclKind, span: SourceSpan) {
        val scope = scopes.last()
        if (name in scope) {
            report(span, "'$name' is already declared in this scope")
            return
        }
        val info = DeclInfo(id, name, kind, span)
        scope[name] = info
        declarations[id] = info
    }

    private fun lookup(name: String): DeclInfo? {
        for (i in scopes.indices.reversed()) {
            scopes[i][name]?.let { return it }
        }
        return null
    }

    private fun report(span: SourceSpan, message: String) {
        diagnostics += Diagnostic(span, message)
    }
}
