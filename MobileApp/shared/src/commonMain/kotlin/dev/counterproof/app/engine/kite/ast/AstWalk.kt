package dev.counterproof.app.engine.kite.ast

/** Direct sub-expressions in source (and pre-order) order. */
fun Expr.children(): List<Expr> = when (this) {
    is Expr.IntLit, is Expr.LongLit, is Expr.BoolLit, is Expr.CharLit, is Expr.StringLit, is Expr.Name -> emptyList()
    is Expr.Unary -> listOf(operand)
    is Expr.Binary -> listOf(left, right)
    is Expr.Call -> listOfNotNull(receiver) + args
    is Expr.Index -> listOf(target, index)
    is Expr.Member -> listOf(target)
    is Expr.IfExpr -> listOf(condition, thenExpr, elseExpr)
    is Expr.InRange -> listOf(value, low, high)
}

/** The expressions of a `for` iterable in source order. */
fun ForIterable.expressions(): List<Expr> = when (this) {
    is ForIterable.Range -> listOfNotNull(start, end, step)
    is ForIterable.Each -> listOf(collection)
}

/** The expressions owned directly by this statement (not those inside nested bodies), in source order. */
fun Stmt.expressions(): List<Expr> = when (this) {
    is Stmt.VarDecl -> listOf(init)
    is Stmt.Assign -> listOf(target, value)
    is Stmt.IncDec -> listOf(target)
    is Stmt.If -> listOf(condition)
    is Stmt.While -> listOf(condition)
    is Stmt.For -> iterable.expressions()
    is Stmt.When -> listOf(subject) + arms.flatMap { it.constants }
    is Stmt.Return -> listOfNotNull(value)
    is Stmt.Break, is Stmt.Continue -> emptyList()
    is Stmt.Guard -> listOf(condition)
    is Stmt.ExprStmt -> listOf(expr)
    is Stmt.TargetGhost -> listOf(condition)
}

/** The nested statement bodies of this statement, in source order. */
fun Stmt.bodies(): List<List<Stmt>> = when (this) {
    is Stmt.If -> listOfNotNull(thenBody, elseBody)
    is Stmt.While -> listOf(body)
    is Stmt.For -> listOf(body)
    is Stmt.When -> arms.map { it.body } + listOfNotNull(elseBody)
    else -> emptyList()
}

/** Visits [expr] and every sub-expression in pre-order. */
fun forEachExpr(expr: Expr, visit: (Expr) -> Unit) {
    visit(expr)
    for (child in expr.children()) forEachExpr(child, visit)
}

/** Visits every statement of [body], recursing into nested bodies, in pre-order. */
fun forEachStmt(body: List<Stmt>, visit: (Stmt) -> Unit) {
    for (stmt in body) {
        visit(stmt)
        for (nested in stmt.bodies()) forEachStmt(nested, visit)
    }
}
