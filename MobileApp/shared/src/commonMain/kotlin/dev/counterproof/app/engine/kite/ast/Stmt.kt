package dev.counterproof.app.engine.kite.ast

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class AssignOp(val symbol: String) {
    SET("="),
    ADD("+="),
    SUB("-="),
    MUL("*="),
    DIV("/="),
    REM("%="),
}

@Serializable
enum class RangeKind(val symbol: String) {
    /** `a..b`, inclusive. */
    RANGE_TO(".."),

    /** `a until b`, end-exclusive. */
    UNTIL("until"),

    /** `a downTo b`, inclusive, descending. */
    DOWN_TO("downTo"),
}

@Serializable
enum class GuardKind(val keyword: String) {
    REQUIRE("require"),
    CHECK("check"),
}

/** What a `for` loop iterates over. */
@Serializable
sealed interface ForIterable {
    /** `start..end`, `start until end` or `start downTo end`, with an optional `step`. */
    @Serializable
    @SerialName("range")
    data class Range(val start: Expr, val end: Expr, val kind: RangeKind, val step: Expr?) : ForIterable

    /** An array, a String, a list, or `x.indices`. */
    @Serializable
    @SerialName("each")
    data class Each(val collection: Expr) : ForIterable
}

/** One `c1, c2 -> body` branch of a `when` statement. */
@Serializable
@SerialName("arm")
data class WhenArm(val constants: List<Expr>, val body: List<Stmt>, override val id: Int, override val span: SourceSpan) : Node

@Serializable
sealed interface Stmt : Node {
    @Serializable
    @SerialName("vardecl")
    data class VarDecl(
        val name: String,
        val mutable: Boolean,
        val declaredType: KiteType?,
        val init: Expr,
        override val id: Int,
        override val span: SourceSpan,
    ) : Stmt

    /** `target op value`; [target] is an [Expr.Name] or an [Expr.Index]. */
    @Serializable
    @SerialName("assign")
    data class Assign(val target: Expr, val op: AssignOp, val value: Expr, override val id: Int, override val span: SourceSpan) : Stmt

    /** `target++` (when [increment]) or `target--`; statements only. */
    @Serializable
    @SerialName("incdec")
    data class IncDec(val target: Expr, val increment: Boolean, override val id: Int, override val span: SourceSpan) : Stmt

    @Serializable
    @SerialName("if")
    data class If(
        val condition: Expr,
        val thenBody: List<Stmt>,
        val elseBody: List<Stmt>?,
        override val id: Int,
        override val span: SourceSpan,
    ) : Stmt

    @Serializable
    @SerialName("while")
    data class While(val condition: Expr, val body: List<Stmt>, override val id: Int, override val span: SourceSpan) : Stmt

    /** `for (variable in iterable) body`. The loop variable is declared by this node: its declaration id is [id]. */
    @Serializable
    @SerialName("for")
    data class For(
        val variable: String,
        val iterable: ForIterable,
        val body: List<Stmt>,
        override val id: Int,
        override val span: SourceSpan,
    ) : Stmt

    @Serializable
    @SerialName("when")
    data class When(
        val subject: Expr,
        val arms: List<WhenArm>,
        val elseBody: List<Stmt>?,
        override val id: Int,
        override val span: SourceSpan,
    ) : Stmt

    @Serializable
    @SerialName("return")
    data class Return(val value: Expr?, override val id: Int, override val span: SourceSpan) : Stmt

    @Serializable
    @SerialName("break")
    data class Break(override val id: Int, override val span: SourceSpan) : Stmt

    @Serializable
    @SerialName("continue")
    data class Continue(override val id: Int, override val span: SourceSpan) : Stmt

    /** `require(c)` / `check(c)`, optionally with `{ "message" }`. */
    @Serializable
    @SerialName("guard")
    data class Guard(
        val kind: GuardKind,
        val condition: Expr,
        val message: String?,
        override val id: Int,
        override val span: SourceSpan,
    ) : Stmt

    @Serializable
    @SerialName("expr")
    data class ExprStmt(val expr: Expr, override val id: Int, override val span: SourceSpan) : Stmt

    /** An authored target comment `//@target <Boolean expr>`; it never changes program behaviour. */
    @Serializable
    @SerialName("target")
    data class TargetGhost(val condition: Expr, override val id: Int, override val span: SourceSpan) : Stmt
}
