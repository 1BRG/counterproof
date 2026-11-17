package dev.counterproof.app.engine.kite.ast

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class UnaryOp(val symbol: String) {
    NEG("-"),
    NOT("!"),
}

@Serializable
enum class BinaryOp(val symbol: String) {
    OR("||"),
    AND("&&"),
    EQ("=="),
    NE("!="),
    LT("<"),
    LE("<="),
    GT(">"),
    GE(">="),
    SHL("shl"),
    SHR("shr"),
    USHR("ushr"),
    BIT_AND("and"),
    BIT_OR("or"),
    BIT_XOR("xor"),

    /** `a until b`; only valid as a `for` iterable. */
    UNTIL("until"),

    /** `a downTo b`; only valid as a `for` iterable. */
    DOWN_TO("downTo"),

    /** `range step k`; only valid as a `for` iterable. */
    STEP("step"),

    /** `a..b`; only valid as a `for` iterable or the right side of `in` / `!in`. */
    RANGE(".."),
    ADD("+"),
    SUB("-"),
    MUL("*"),
    DIV("/"),
    REM("%"),
    ;

    val isComparison: Boolean get() = this == EQ || this == NE || this == LT || this == LE || this == GT || this == GE

    val isLogical: Boolean get() = this == AND || this == OR

    val isRange: Boolean get() = this == RANGE || this == UNTIL || this == DOWN_TO || this == STEP
}

@Serializable
sealed interface Expr : Node {
    @Serializable
    @SerialName("int")
    data class IntLit(val value: Int, override val id: Int, override val span: SourceSpan) : Expr

    @Serializable
    @SerialName("long")
    data class LongLit(val value: Long, override val id: Int, override val span: SourceSpan) : Expr

    @Serializable
    @SerialName("bool")
    data class BoolLit(val value: Boolean, override val id: Int, override val span: SourceSpan) : Expr

    @Serializable
    @SerialName("char")
    data class CharLit(val value: Char, override val id: Int, override val span: SourceSpan) : Expr

    @Serializable
    @SerialName("str")
    data class StringLit(val value: String, override val id: Int, override val span: SourceSpan) : Expr

    @Serializable
    @SerialName("name")
    data class Name(val name: String, override val id: Int, override val span: SourceSpan) : Expr

    @Serializable
    @SerialName("unary")
    data class Unary(val op: UnaryOp, val operand: Expr, override val id: Int, override val span: SourceSpan) : Expr

    @Serializable
    @SerialName("binary")
    data class Binary(val op: BinaryOp, val left: Expr, val right: Expr, override val id: Int, override val span: SourceSpan) : Expr

    /**
     * A call. [receiver] is null for top-level functions and constructors (`maxOf(a, b)`, `IntArray(n)`, user
     * functions) and set for methods (`a.fill(0)`). [typeArg] is the `T` of `listOf<T>(...)` / `mutableListOf<T>()`.
     */
    @Serializable
    @SerialName("call")
    data class Call(
        val callee: String,
        val receiver: Expr?,
        val typeArg: KiteType?,
        val args: List<Expr>,
        override val id: Int,
        override val span: SourceSpan,
    ) : Expr

    @Serializable
    @SerialName("index")
    data class Index(val target: Expr, val index: Expr, override val id: Int, override val span: SourceSpan) : Expr

    /** Property access such as `a.size`, or a constant such as `Int.MAX_VALUE` (target is `Name("Int")`). */
    @Serializable
    @SerialName("member")
    data class Member(val target: Expr, val name: String, override val id: Int, override val span: SourceSpan) : Expr

    @Serializable
    @SerialName("ifx")
    data class IfExpr(val condition: Expr, val thenExpr: Expr, val elseExpr: Expr, override val id: Int, override val span: SourceSpan) : Expr

    /** `value in low..high` (or `!in` when [negated]); compiles to the two atoms `value >= low` and `value <= high`. */
    @Serializable
    @SerialName("in")
    data class InRange(
        val value: Expr,
        val low: Expr,
        val high: Expr,
        val negated: Boolean,
        override val id: Int,
        override val span: SourceSpan,
    ) : Expr
}
