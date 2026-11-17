package dev.counterproof.app.engine.kite.parse

import dev.counterproof.app.engine.kite.ast.BinaryOp

/** Binding powers of the Pratt parser, Kotlin's precedence from lowest to highest. All binary levels are left-associative. */
object Precedence {
    const val LOWEST = 0
    const val DISJUNCTION = 1
    const val CONJUNCTION = 2
    const val EQUALITY = 3
    const val COMPARISON = 4
    const val CONTAINMENT = 5
    const val NAMED_INFIX = 6
    const val RANGE = 7
    const val ADDITIVE = 8
    const val MULTIPLICATIVE = 9
    const val PREFIX = 10
    const val POSTFIX = 11

    fun of(op: BinaryOp): Int = when (op) {
        BinaryOp.OR -> DISJUNCTION

        BinaryOp.AND -> CONJUNCTION

        BinaryOp.EQ, BinaryOp.NE -> EQUALITY

        BinaryOp.LT, BinaryOp.LE, BinaryOp.GT, BinaryOp.GE -> COMPARISON

        BinaryOp.SHL, BinaryOp.SHR, BinaryOp.USHR, BinaryOp.BIT_AND, BinaryOp.BIT_OR, BinaryOp.BIT_XOR,
        BinaryOp.UNTIL, BinaryOp.DOWN_TO, BinaryOp.STEP,
        -> NAMED_INFIX

        BinaryOp.RANGE -> RANGE

        BinaryOp.ADD, BinaryOp.SUB -> ADDITIVE

        BinaryOp.MUL, BinaryOp.DIV, BinaryOp.REM -> MULTIPLICATIVE
    }
}
