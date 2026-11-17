package dev.counterproof.app.engine.kite.sema

import dev.counterproof.app.engine.kite.ast.AssignOp
import dev.counterproof.app.engine.kite.ast.BinaryOp
import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.ForIterable
import dev.counterproof.app.engine.kite.ast.FunDecl
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.Program
import dev.counterproof.app.engine.kite.ast.SourceSpan
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.UnaryOp
import dev.counterproof.app.engine.kite.ast.elementType
import dev.counterproof.app.engine.kite.ast.isAssignableTo
import dev.counterproof.app.engine.kite.ast.isIntegral
import dev.counterproof.app.engine.kite.ast.isListElement

/**
 * [exprTypes] maps the node id of every well-typed expression to its type. Two kinds of node carry no entry:
 * the type name in `Int.MAX_VALUE` (it is not a value) and an `x.indices` used as a `for` iterable.
 */
data class TypeCheckResult(val exprTypes: Map<Int, KiteType>, val diagnostics: List<Diagnostic>)

/**
 * Assigns a [KiteType] to every expression and rejects everything outside the Kite subset that the parser and
 * resolver let through: implicit Int/Long mixing (Kite is stricter than Kotlin here), non-Boolean conditions, shift
 * distances that are not Int, writes to read-only lists and strings, `..` outside `for` / `in`, and non-Unit
 * functions that can finish without returning. `error("...")` counts as a path that never returns.
 */
class TypeChecker(private val program: Program, private val resolution: Resolution) {
    private val exprTypes = mutableMapOf<Int, KiteType>()
    private val declTypes = mutableMapOf<Int, KiteType>()
    private val diagnostics = mutableListOf<Diagnostic>()
    private var returnType: KiteType = KiteType.Unit

    fun check(): TypeCheckResult {
        for (function in program.functions) {
            for (param in function.params) declTypes[param.id] = param.type
        }
        for (function in program.functions) checkFunction(function)
        val ordered = diagnostics.sortedWith(compareBy({ it.span.line }, { it.span.column }))
        return TypeCheckResult(exprTypes.toMap(), ordered)
    }

    private fun checkFunction(function: FunDecl) {
        returnType = function.returnType
        block(function.body)
        if (function.returnType != KiteType.Unit && !terminates(function.body)) {
            report(function.span, "Function '${function.name}' must return a value of type ${function.returnType} on every path")
        }
    }

    // ---------------------------------------------------------------- statements

    private fun block(body: List<Stmt>) {
        for (s in body) stmt(s)
    }

    private fun stmt(s: Stmt) {
        when (s) {
            is Stmt.VarDecl -> varDecl(s)

            is Stmt.Assign -> assign(s)

            is Stmt.IncDec -> {
                val type = lvalue(s.target)
                if (type != null && !type.isIntegral) {
                    report(s.span, "'${if (s.increment) "++" else "--"}' needs an Int or Long target, found $type")
                }
            }

            is Stmt.If -> {
                condition(s.condition, "The 'if' condition")
                block(s.thenBody)
                s.elseBody?.let { block(it) }
            }

            is Stmt.While -> {
                condition(s.condition, "The 'while' condition")
                block(s.body)
            }

            is Stmt.For -> forStmt(s)

            is Stmt.When -> whenStmt(s)

            is Stmt.Return -> returnStmt(s)

            is Stmt.Break, is Stmt.Continue -> Unit

            is Stmt.Guard -> condition(s.condition, "The '${s.kind.keyword}' condition")

            is Stmt.ExprStmt -> expr(s.expr)

            is Stmt.TargetGhost -> condition(s.condition, "The //@target condition")
        }
    }

    private fun varDecl(s: Stmt.VarDecl) {
        val declared = s.declaredType
        val actual = expr(s.init, declared)
        if (actual == KiteType.Unit) {
            report(s.init.span, "This expression has no value (Unit) and cannot initialize '${s.name}'")
            return
        }
        if (declared != null) {
            if (actual != null && !actual.isAssignableTo(declared)) report(s.init.span, mismatch(declared, actual))
            declTypes[s.id] = declared
        } else if (actual != null) {
            declTypes[s.id] = actual
        }
    }

    private fun assign(s: Stmt.Assign) {
        val target = lvalue(s.target)
        val value = expr(s.value, target)
        if (target == null || value == null) return
        when (s.op) {
            AssignOp.SET -> if (!value.isAssignableTo(target)) report(s.value.span, mismatch(target, value))
            AssignOp.ADD -> if (target != KiteType.String || value != KiteType.String) arithmetic(s.op.symbol, target, value, s.span)
            else -> arithmetic(s.op.symbol, target, value, s.span)
        }
    }

    /** The type of an assignment target; reports writes to strings and read-only lists. */
    private fun lvalue(target: Expr): KiteType? {
        if (target !is Expr.Index) return expr(target)
        val container = expr(target.target)
        index(target.index)
        if (container == null) return null
        val element = container.elementType()
        return when {
            container == KiteType.String -> {
                report(target.span, "Strings are immutable; build a new String instead of assigning to s[i]")
                null
            }

            container is KiteType.ListOf && !container.mutable -> {
                report(
                    target.span,
                    "Cannot assign to an element of read-only $container; declare it as ${container.copy(mutable = true)}",
                )
                null
            }

            element == null || Builtins.find("set", BuiltinForm.OPERATOR, container) == null -> {
                report(target.span, "Cannot assign through an index on $container")
                null
            }

            else -> {
                exprTypes[target.id] = element
                element
            }
        }
    }

    private fun forStmt(s: Stmt.For) {
        val variable: KiteType? = when (val iterable = s.iterable) {
            is ForIterable.Range -> {
                val start = expr(iterable.start)
                val end = expr(iterable.end)
                val step = iterable.step?.let { expr(it) }
                when {
                    start == null || end == null -> null

                    !start.isIntegral || start != end -> {
                        report(iterable.start.span, mismatchMessage(iterable.kind.symbol, start, end, "Int or Long"))
                        null
                    }

                    else -> {
                        val stepExpr = iterable.step
                        if (stepExpr != null && step != null && step != start) {
                            report(stepExpr.span, "'step' must be $start like the range bounds, found $step")
                        }
                        start
                    }
                }
            }

            is ForIterable.Each -> eachElement(iterable.collection)
        }
        if (variable != null) declTypes[s.id] = variable
        block(s.body)
    }

    private fun eachElement(collection: Expr): KiteType? {
        if (collection is Expr.Member && collection.name == "indices") {
            val target = expr(collection.target) ?: return null
            if (Builtins.find("indices", BuiltinForm.PROPERTY, target) == null) {
                report(collection.span, "$target has no 'indices'")
                return null
            }
            return KiteType.Int
        }
        val type = expr(collection) ?: return null
        val element = type.elementType()
        if (element == null) report(collection.span, "Cannot iterate over $type; use a range, an array, a String, a list or x.indices")
        return element
    }

    private fun whenStmt(s: Stmt.When) {
        val subject = expr(s.subject)
        if (subject != null && subject !in WHEN_SUBJECTS) {
            report(s.subject.span, "'when' subjects must be Int, Long, Char, String or Boolean, found $subject")
        }
        for (arm in s.arms) {
            for (constant in arm.constants) {
                val type = expr(constant)
                when {
                    !isConstant(constant) ->
                        report(constant.span, "'when' branches must be constants (literals or Int/Long.MAX_VALUE / MIN_VALUE)")

                    subject != null && type != null && type != subject ->
                        report(constant.span, mismatchMessage("when", subject, type, "matching"))
                }
            }
            block(arm.body)
        }
        s.elseBody?.let { block(it) }
    }

    private fun returnStmt(s: Stmt.Return) {
        val value = s.value
        if (returnType == KiteType.Unit) {
            if (value != null) {
                expr(value)
                report(value.span, "This function returns no value; remove the value after 'return'")
            }
            return
        }
        if (value == null) {
            report(s.span, "Missing return value of type $returnType")
            return
        }
        val type = expr(value, returnType) ?: return
        if (!type.isAssignableTo(returnType)) report(value.span, mismatch(returnType, type))
    }

    private fun condition(e: Expr, what: String) {
        val type = expr(e) ?: return
        if (type != KiteType.Boolean) report(e.span, "$what must be Boolean, found $type")
    }

    // ---------------------------------------------------------------- expressions

    private fun expr(e: Expr, expected: KiteType? = null): KiteType? {
        val type: KiteType? = when (e) {
            is Expr.IntLit -> KiteType.Int
            is Expr.LongLit -> KiteType.Long
            is Expr.BoolLit -> KiteType.Boolean
            is Expr.CharLit -> KiteType.Char
            is Expr.StringLit -> KiteType.String
            is Expr.Name -> resolution.bindings[e.id]?.let { declTypes[it] }
            is Expr.Unary -> unary(e)
            is Expr.Binary -> binary(e)
            is Expr.Call -> call(e, expected)
            is Expr.Index -> indexExpr(e)
            is Expr.Member -> member(e)
            is Expr.IfExpr -> ifExpr(e, expected)
            is Expr.InRange -> inRange(e)
        }
        if (type != null) exprTypes[e.id] = type
        return type
    }

    private fun unary(e: Expr.Unary): KiteType? {
        val operand = expr(e.operand) ?: return null
        return when (e.op) {
            UnaryOp.NEG -> if (operand.isIntegral) {
                operand
            } else {
                report(e.span, "Unary '-' needs an Int or Long operand, found $operand")
                null
            }

            UnaryOp.NOT -> if (operand == KiteType.Boolean) {
                KiteType.Boolean
            } else {
                report(e.span, "'!' needs a Boolean operand, found $operand")
                null
            }
        }
    }

    private fun binary(e: Expr.Binary): KiteType? {
        val left = expr(e.left)
        val right = expr(e.right)
        if (e.op.isRange) {
            report(e.span, "Ranges ('${e.op.symbol}') are only allowed in 'for' loops and in 'x in a..b' tests")
            return null
        }
        if (left == null || right == null) return null
        val symbol = e.op.symbol
        return when (e.op) {
            BinaryOp.AND, BinaryOp.OR -> {
                if (left != KiteType.Boolean) report(e.left.span, "The operands of '$symbol' must be Boolean, found $left")
                if (right != KiteType.Boolean) report(e.right.span, "The operands of '$symbol' must be Boolean, found $right")
                KiteType.Boolean
            }

            BinaryOp.EQ, BinaryOp.NE -> when {
                left != right -> fail(e.span, mismatchMessage(symbol, left, right, "matching"))
                left !in EQUATABLE -> fail(e.span, "'$symbol' is not supported on $left (it would compare references)")
                else -> KiteType.Boolean
            }

            BinaryOp.LT, BinaryOp.LE, BinaryOp.GT, BinaryOp.GE ->
                if (left == right && left in ORDERED) KiteType.Boolean else fail(e.span, mismatchMessage(symbol, left, right, "Int, Long or Char"))

            BinaryOp.ADD ->
                if (left == KiteType.String && right == KiteType.String) KiteType.String else arithmetic(symbol, left, right, e.span)

            BinaryOp.SUB, BinaryOp.MUL, BinaryOp.DIV, BinaryOp.REM -> arithmetic(symbol, left, right, e.span)

            BinaryOp.SHL, BinaryOp.SHR, BinaryOp.USHR -> when {
                !left.isIntegral -> fail(e.left.span, "'$symbol' needs an Int or Long on the left, found $left")

                right != KiteType.Int -> fail(
                    e.right.span,
                    "Shift distance must be Int, found $right" + if (right == KiteType.Long) "; use .toInt()" else "",
                )

                else -> left
            }

            BinaryOp.BIT_AND, BinaryOp.BIT_OR, BinaryOp.BIT_XOR ->
                if (left == right && (left.isIntegral || left == KiteType.Boolean)) {
                    left
                } else {
                    fail(e.span, mismatchMessage(symbol, left, right, "Int, Long or Boolean"))
                }

            BinaryOp.RANGE, BinaryOp.UNTIL, BinaryOp.DOWN_TO, BinaryOp.STEP -> null
        }
    }

    private fun call(e: Expr.Call, expected: KiteType?): KiteType? {
        val receiverExpr = e.receiver
        if (receiverExpr == null) {
            val function = resolution.functions[e.callee]
            if (function != null && resolution.bindings[e.id] == function.id) return userCall(e, function)
        }
        val receiver = receiverExpr?.let { expr(it) }
        val typeArg = e.typeArg
        if (typeArg != null) {
            if (receiverExpr != null || (e.callee != "listOf" && e.callee != "mutableListOf")) {
                e.args.forEach { expr(it) }
                return fail(e.span, "Type arguments are only allowed on listOf<T>() and mutableListOf<T>() (Kite has no user generics)")
            }
            if (!typeArg.isListElement) {
                e.args.forEach { expr(it) }
                return fail(e.span, "List element type must be one of Int, Long, Boolean, String, Interval, Edge (found $typeArg)")
            }
        }
        val args = e.args.map { expr(it) }
        if (receiverExpr != null && receiver == null) return null
        if (args.any { it == null }) return null
        val form = if (receiverExpr == null) BuiltinForm.FUNCTION else BuiltinForm.METHOD
        return when (val match = Builtins.resolve(e.callee, form, receiver, typeArg, args.filterNotNull(), expected)) {
            null -> {
                if (receiver != null) {
                    val message = if (Builtins.find(e.callee, BuiltinForm.PROPERTY, receiver) != null) {
                        "'${e.callee}' is a property of $receiver; write it without parentheses"
                    } else {
                        "Unknown function '${e.callee}' on $receiver"
                    }
                    report(e.span, message)
                }
                null
            }

            is BuiltinMatch.Error -> fail(e.span, match.message)

            is BuiltinMatch.Ok -> match.type
        }
    }

    private fun userCall(e: Expr.Call, function: FunDecl): KiteType {
        if (e.typeArg != null) report(e.span, "'${function.name}' is not generic (Kite has no user generics)")
        if (e.args.size != function.params.size) {
            e.args.forEach { expr(it) }
            report(e.span, "'${function.name}' expects ${function.params.size} argument(s) but got ${e.args.size}")
            return function.returnType
        }
        for ((arg, param) in e.args.zip(function.params)) {
            val type = expr(arg, param.type) ?: continue
            if (!type.isAssignableTo(param.type)) {
                report(arg.span, "Argument '${param.name}' of '${function.name}': ${mismatch(param.type, type)}")
            }
        }
        return function.returnType
    }

    private fun indexExpr(e: Expr.Index): KiteType? {
        val container = expr(e.target)
        index(e.index)
        if (container == null) return null
        if (Builtins.find("get", BuiltinForm.OPERATOR, container) == null) return fail(e.span, "Cannot index into $container")
        return container.elementType()
    }

    private fun index(e: Expr) {
        val type = expr(e) ?: return
        if (type != KiteType.Int) report(e.span, "An index must be Int, found $type" + if (type == KiteType.Long) "; use .toInt()" else "")
    }

    private fun member(e: Expr.Member): KiteType? {
        val target = e.target
        if (target is Expr.Name && resolution.bindings[target.id] == null) {
            val static = Builtins.staticReceiver(target.name)
            if (static != null) {
                val constant = Builtins.find(e.name, BuiltinForm.CONSTANT, null, static)
                    ?: return fail(e.span, "Unknown constant '${target.name}.${e.name}'")
                return Builtins.resultType(constant, null)
            }
        }
        val type = expr(target) ?: return null
        val property = Builtins.find(e.name, BuiltinForm.PROPERTY, type)
        if (property == null) {
            val message = if (Builtins.find(e.name, BuiltinForm.METHOD, type) != null) {
                "'${e.name}' is a function; call it as ${e.name}()"
            } else {
                "Unknown property '${e.name}' on $type"
            }
            return fail(e.span, message)
        }
        if (property.result == TypePattern.IndexRange) {
            return fail(e.span, "'.indices' is only allowed as a for-loop iterable: for (i in x.indices)")
        }
        return Builtins.resultType(property, type)
    }

    private fun ifExpr(e: Expr.IfExpr, expected: KiteType?): KiteType? {
        condition(e.condition, "The 'if' condition")
        val thenType = expr(e.thenExpr, expected)
        val elseType = expr(e.elseExpr, expected)
        val thenFails = isErrorCall(e.thenExpr)
        val elseFails = isErrorCall(e.elseExpr)
        return when {
            thenFails && elseFails -> null
            thenFails -> elseType
            elseFails -> thenType
            thenType == null || elseType == null -> null
            thenType == KiteType.Unit || elseType == KiteType.Unit -> fail(e.span, "Both branches of an if-expression must produce a value")
            elseType.isAssignableTo(thenType) -> thenType
            thenType.isAssignableTo(elseType) -> elseType
            else -> fail(e.span, mismatchMessage("if", thenType, elseType, "matching"))
        }
    }

    private fun inRange(e: Expr.InRange): KiteType? {
        val value = expr(e.value)
        val low = expr(e.low)
        val high = expr(e.high)
        if (value == null || low == null || high == null) return null
        val symbol = if (e.negated) "!in" else "in"
        if (value == low && low == high && value in ORDERED) return KiteType.Boolean
        val types = setOf(value, low, high)
        if (KiteType.Int in types && KiteType.Long in types) {
            return fail(e.span, "Cannot mix Int and Long in '$symbol'; convert with .toLong() or .toInt()")
        }
        return fail(e.span, "'$symbol' needs Int, Long or Char values of one type, found $value $symbol $low..$high")
    }

    // ---------------------------------------------------------------- helpers

    private fun arithmetic(symbol: String, left: KiteType, right: KiteType, span: SourceSpan): KiteType? {
        if (left.isIntegral && left == right) return left
        return fail(span, mismatchMessage(symbol, left, right, "Int or Long"))
    }

    private fun mismatchMessage(symbol: String, left: KiteType, right: KiteType, wanted: String): String = if ((left == KiteType.Int && right == KiteType.Long) || (left == KiteType.Long && right == KiteType.Int)) {
        "Cannot mix Int and Long in '$symbol'; convert one side with .toLong() or .toInt()"
    } else {
        "'$symbol' needs $wanted operands of the same type, found $left and $right"
    }

    private fun mismatch(expected: KiteType, actual: KiteType): String = if ((expected == KiteType.Int && actual == KiteType.Long) || (expected == KiteType.Long && actual == KiteType.Int)) {
        "Type mismatch: expected $expected, found $actual (Kite has no implicit Int/Long conversion; use .toLong() or .toInt())"
    } else {
        "Type mismatch: expected $expected, found $actual"
    }

    private fun isConstant(e: Expr): Boolean = when (e) {
        is Expr.IntLit, is Expr.LongLit, is Expr.BoolLit, is Expr.CharLit, is Expr.StringLit -> true

        is Expr.Member -> {
            val target = e.target
            target is Expr.Name && resolution.bindings[target.id] == null && Builtins.staticReceiver(target.name) != null
        }

        else -> false
    }

    private fun isErrorCall(e: Expr): Boolean = e is Expr.Call && e.receiver == null && e.callee == "error" && resolution.bindings[e.id] == null

    /** True when control cannot fall off the end of [body]. */
    private fun terminates(body: List<Stmt>): Boolean = body.any { terminates(it) }

    private fun terminates(s: Stmt): Boolean = when (s) {
        is Stmt.Return -> true
        is Stmt.ExprStmt -> isErrorCall(s.expr)
        is Stmt.If -> s.elseBody != null && terminates(s.thenBody) && terminates(s.elseBody)
        is Stmt.When -> s.elseBody != null && s.arms.all { terminates(it.body) } && terminates(s.elseBody)
        is Stmt.While -> s.condition is Expr.BoolLit && s.condition.value && !breaksOut(s.body)
        else -> false
    }

    /** True when [body] contains a `break` that exits the loop owning it (not one belonging to a nested loop). */
    private fun breaksOut(body: List<Stmt>): Boolean = body.any { s ->
        when (s) {
            is Stmt.Break -> true
            is Stmt.If -> breaksOut(s.thenBody) || (s.elseBody?.let { breaksOut(it) } ?: false)
            is Stmt.When -> s.arms.any { breaksOut(it.body) } || (s.elseBody?.let { breaksOut(it) } ?: false)
            else -> false
        }
    }

    private fun fail(span: SourceSpan, message: String): KiteType? {
        report(span, message)
        return null
    }

    private fun report(span: SourceSpan, message: String) {
        diagnostics += Diagnostic(span, message)
    }

    private companion object {
        val EQUATABLE = setOf(
            KiteType.Int,
            KiteType.Long,
            KiteType.Boolean,
            KiteType.Char,
            KiteType.String,
            KiteType.Interval,
            KiteType.Edge,
        )
        val ORDERED = setOf(KiteType.Int, KiteType.Long, KiteType.Char)
        val WHEN_SUBJECTS = setOf(KiteType.Int, KiteType.Long, KiteType.Char, KiteType.String, KiteType.Boolean)
    }
}
