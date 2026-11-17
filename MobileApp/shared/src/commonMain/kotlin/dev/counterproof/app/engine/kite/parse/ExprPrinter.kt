package dev.counterproof.app.engine.kite.parse

import dev.counterproof.app.engine.kite.ast.BinaryOp
import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.UnaryOp

/**
 * Prints an expression back as canonical Kite source with the fewest parentheses that keep its meaning
 * (`a[i] >= a[i - 1]`). Used for atom texts and diagnostics; the output re-parses to an equal tree.
 */
object ExprPrinter {
    /** Prints [expr], parenthesized if it binds looser than [minPrecedence]. */
    fun print(expr: Expr, minPrecedence: Int = Precedence.LOWEST): String {
        val out = StringBuilder()
        child(out, expr, minPrecedence)
        return out.toString()
    }

    private fun precedence(e: Expr): Int = when (e) {
        is Expr.Binary -> Precedence.of(e.op)
        is Expr.InRange -> Precedence.CONTAINMENT
        is Expr.Unary -> Precedence.PREFIX
        is Expr.IfExpr -> Precedence.LOWEST
        is Expr.IntLit -> if (e.value < 0) Precedence.PREFIX else Precedence.POSTFIX
        is Expr.LongLit -> if (e.value < 0) Precedence.PREFIX else Precedence.POSTFIX
        else -> Precedence.POSTFIX
    }

    private fun child(out: StringBuilder, e: Expr, minPrecedence: Int) {
        if (precedence(e) < minPrecedence) {
            out.append('(')
            write(out, e)
            out.append(')')
        } else {
            write(out, e)
        }
    }

    private fun write(out: StringBuilder, e: Expr) {
        when (e) {
            is Expr.IntLit -> out.append(e.value)

            is Expr.LongLit -> out.append(e.value).append('L')

            is Expr.BoolLit -> out.append(e.value)

            is Expr.CharLit -> out.append('\'').append(escape(e.value.toString(), '\'')).append('\'')

            is Expr.StringLit -> out.append('"').append(escape(e.value, '"')).append('"')

            is Expr.Name -> out.append(e.name)

            is Expr.Unary -> {
                out.append(e.op.symbol)
                val operand = e.operand
                val needsParens = e.op == UnaryOp.NEG &&
                    ((operand is Expr.Unary && operand.op == UnaryOp.NEG) || precedence(operand) == Precedence.PREFIX)
                if (needsParens) child(out, operand, Precedence.POSTFIX) else child(out, operand, Precedence.PREFIX)
            }

            is Expr.Binary -> {
                val p = Precedence.of(e.op)
                child(out, e.left, p)
                if (e.op == BinaryOp.RANGE) out.append("..") else out.append(' ').append(e.op.symbol).append(' ')
                child(out, e.right, p + 1)
            }

            is Expr.Call -> {
                e.receiver?.let {
                    child(out, it, Precedence.POSTFIX)
                    out.append('.')
                }
                out.append(e.callee)
                e.typeArg?.let { out.append('<').append(it).append('>') }
                out.append('(')
                e.args.forEachIndexed { i, arg ->
                    if (i > 0) out.append(", ")
                    child(out, arg, Precedence.LOWEST)
                }
                out.append(')')
            }

            is Expr.Index -> {
                child(out, e.target, Precedence.POSTFIX)
                out.append('[')
                child(out, e.index, Precedence.LOWEST)
                out.append(']')
            }

            is Expr.Member -> {
                child(out, e.target, Precedence.POSTFIX)
                out.append('.').append(e.name)
            }

            is Expr.IfExpr -> {
                out.append("if (")
                child(out, e.condition, Precedence.LOWEST)
                out.append(") ")
                child(out, e.thenExpr, Precedence.LOWEST)
                out.append(" else ")
                child(out, e.elseExpr, Precedence.LOWEST)
            }

            is Expr.InRange -> {
                child(out, e.value, Precedence.CONTAINMENT)
                out.append(if (e.negated) " !in " else " in ")
                child(out, e.low, Precedence.RANGE)
                out.append("..")
                child(out, e.high, Precedence.RANGE + 1)
            }
        }
    }

    private fun escape(text: String, quote: Char): String {
        val out = StringBuilder()
        for (c in text) {
            when (c) {
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\t' -> out.append("\\t")
                '\r' -> out.append("\\r")
                '\b' -> out.append("\\b")
                '$' -> out.append("\\$")
                quote -> out.append('\\').append(c)
                else -> out.append(c)
            }
        }
        return out.toString()
    }
}
