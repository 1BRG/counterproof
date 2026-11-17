package dev.counterproof.app.engine.kite.lex

import dev.counterproof.app.engine.kite.ast.SourceSpan

enum class TokenKind {
    IDENT,
    INT,
    LONG,
    CHAR,
    STRING,

    FUN,
    VAL,
    VAR,
    IF,
    ELSE,
    WHILE,
    FOR,
    WHEN,
    RETURN,
    BREAK,
    CONTINUE,
    IN,
    NOT_IN,
    UNTIL,
    DOWN_TO,
    STEP,
    SHL,
    SHR,
    USHR,
    AND,
    OR,
    XOR,
    TRUE,
    FALSE,
    REQUIRE,
    CHECK,

    /** A Kotlin keyword that Kite does not support (`class`, `null`, `try`, ...); the parser rejects it with a message. */
    RESERVED,

    PLUS,
    MINUS,
    STAR,
    SLASH,
    PERCENT,
    ASSIGN,
    PLUS_ASSIGN,
    MINUS_ASSIGN,
    STAR_ASSIGN,
    SLASH_ASSIGN,
    PERCENT_ASSIGN,
    INC,
    DEC,
    EQ_EQ,
    NOT_EQ,
    LT,
    LE,
    GT,
    GE,
    AND_AND,
    OR_OR,
    BANG,
    DOT_DOT,
    DOT,
    COMMA,
    COLON,
    COLON_COLON,
    SEMICOLON,
    ARROW,
    QUESTION,
    AT,
    LPAREN,
    RPAREN,
    LBRACKET,
    RBRACKET,
    LBRACE,
    RBRACE,

    /** The `//@target` directive opening an authored target condition; the condition's tokens follow. */
    TARGET,

    /** Zero-length marker at the end of a `//@target` line. */
    TARGET_END,

    EOF,
}

/**
 * One lexical token.
 *
 * [offset] is the 0-based index of the first character in the source. [newlineBefore] is true when a line
 * break separates this token from the previous one (Kite, like Kotlin, ends statements at line breaks).
 * [value] holds the magnitude of [TokenKind.INT] / [TokenKind.LONG] literals (unsigned, so `2147483648` and
 * `9223372036854775808L` can be negated into the minimum values) and the code of [TokenKind.CHAR] literals.
 * [literal] holds the decoded text of [TokenKind.STRING] and [TokenKind.CHAR] literals.
 */
data class Token(
    val kind: TokenKind,
    val text: String,
    val span: SourceSpan,
    val offset: Int,
    val newlineBefore: Boolean,
    val value: ULong = 0uL,
    val literal: String = "",
) {
    /** Offset just past the last character. */
    val end: Int get() = offset + text.length
}

object Keywords {
    val kite: Map<String, TokenKind> = mapOf(
        "fun" to TokenKind.FUN,
        "val" to TokenKind.VAL,
        "var" to TokenKind.VAR,
        "if" to TokenKind.IF,
        "else" to TokenKind.ELSE,
        "while" to TokenKind.WHILE,
        "for" to TokenKind.FOR,
        "when" to TokenKind.WHEN,
        "return" to TokenKind.RETURN,
        "break" to TokenKind.BREAK,
        "continue" to TokenKind.CONTINUE,
        "in" to TokenKind.IN,
        "until" to TokenKind.UNTIL,
        "downTo" to TokenKind.DOWN_TO,
        "step" to TokenKind.STEP,
        "shl" to TokenKind.SHL,
        "shr" to TokenKind.SHR,
        "ushr" to TokenKind.USHR,
        "and" to TokenKind.AND,
        "or" to TokenKind.OR,
        "xor" to TokenKind.XOR,
        "true" to TokenKind.TRUE,
        "false" to TokenKind.FALSE,
        "require" to TokenKind.REQUIRE,
        "check" to TokenKind.CHECK,
    )

    /** Kotlin keywords outside the Kite subset. They lex as [TokenKind.RESERVED] so the parser can explain the rejection. */
    val reserved: Set<String> = setOf(
        "class",
        "interface",
        "object",
        "null",
        "try",
        "catch",
        "finally",
        "throw",
        "do",
        "is",
        "as",
        "this",
        "super",
        "typealias",
        "import",
        "package",
    )
}
