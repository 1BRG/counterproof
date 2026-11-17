package dev.counterproof.app.engine.kite.lex

import dev.counterproof.app.engine.kite.ast.SourceSpan
import dev.counterproof.app.engine.kite.sema.Diagnostic

data class LexResult(val tokens: List<Token>, val diagnostics: List<Diagnostic>)

/**
 * Turns Kite source into [Token]s with 1-based line/column spans.
 *
 * Ordinary `//` and `/* */` comments (nestable, as in Kotlin) are skipped. A line comment starting with
 * `//@target` is kept: it becomes a [TokenKind.TARGET] token, the rest of the line is tokenized normally, and a
 * zero-length [TokenKind.TARGET_END] closes it, so the parser can read the Boolean condition.
 *
 * Lexical errors (floating-point literals, string templates, unclosed literals or comments, invalid characters)
 * are collected as [Diagnostic]s; lexing continues so that every error in the file is reported.
 *
 * Identifiers are ASCII (`[A-Za-z_][A-Za-z0-9_]*`): Kotlin's Unicode letter classes come from the host's Unicode
 * tables, which differ between JVM and Android releases, and a Kite file must lex identically on every device.
 */
class Lexer(private val source: String) {
    private val tokens = mutableListOf<Token>()
    private val diagnostics = mutableListOf<Diagnostic>()
    private var pos = 0
    private var line = 1
    private var lineStart = 0
    private var newlineBefore = true
    private var inTargetLine = false

    fun tokenize(): LexResult {
        while (true) {
            skipTrivia()
            if (pos >= source.length) break
            lexToken()
        }
        if (inTargetLine) emitTargetEnd()
        tokens += Token(TokenKind.EOF, "", SourceSpan(line, column(pos), 0), pos, newlineBefore)
        return LexResult(tokens.toList(), diagnostics.toList())
    }

    // ---------------------------------------------------------------- trivia

    private fun skipTrivia() {
        while (pos < source.length) {
            val c = source[pos]
            when {
                c == '\n' -> newline()
                c == ' ' || c == '\t' || c == '\r' || c == '\u000C' -> pos++
                c == '/' && peekChar(1) == '/' -> lineComment()
                c == '/' && peekChar(1) == '*' -> blockComment()
                else -> return
            }
        }
    }

    private fun newline() {
        if (inTargetLine) emitTargetEnd()
        pos++
        line++
        lineStart = pos
        newlineBefore = true
    }

    private fun lineComment() {
        val isTarget = !inTargetLine &&
            source.startsWith(TARGET_DIRECTIVE, pos) &&
            !isIdentPart(peekChar(TARGET_DIRECTIVE.length))
        if (isTarget) {
            emit(TokenKind.TARGET, pos, pos + TARGET_DIRECTIVE.length)
            pos += TARGET_DIRECTIVE.length
            inTargetLine = true
            return
        }
        while (pos < source.length && source[pos] != '\n') pos++
    }

    private fun blockComment() {
        val startLine = line
        val startColumn = column(pos)
        pos += 2
        var depth = 1
        while (pos < source.length && depth > 0) {
            when {
                source[pos] == '\n' -> newline()

                source[pos] == '/' && peekChar(1) == '*' -> {
                    depth++
                    pos += 2
                }

                source[pos] == '*' && peekChar(1) == '/' -> {
                    depth--
                    pos += 2
                }

                else -> pos++
            }
        }
        if (depth > 0) {
            diagnostics += Diagnostic(SourceSpan(startLine, startColumn, 2), "Unclosed comment: '/*' has no matching '*/'")
        }
    }

    private fun emitTargetEnd() {
        tokens += Token(TokenKind.TARGET_END, "", SourceSpan(line, column(pos), 0), pos, false)
        inTargetLine = false
    }

    // ---------------------------------------------------------------- tokens

    private fun lexToken() {
        val c = source[pos]
        when {
            c in '0'..'9' -> lexNumber()
            isIdentStart(c) -> lexIdentifier()
            c == '"' -> lexString()
            c == '\'' -> lexChar()
            else -> lexOperator()
        }
    }

    private fun lexIdentifier() {
        val start = pos
        while (pos < source.length && isIdentPart(source[pos])) pos++
        val text = source.substring(start, pos)
        val kind = Keywords.kite[text] ?: if (text in Keywords.reserved) TokenKind.RESERVED else TokenKind.IDENT
        emit(kind, start, pos)
    }

    private fun lexNumber() {
        val start = pos
        var radix = 10
        if (source[pos] == '0' && (peekChar(1) == 'x' || peekChar(1) == 'X')) {
            radix = 16
            pos += 2
        } else if (source[pos] == '0' && (peekChar(1) == 'b' || peekChar(1) == 'B')) {
            radix = 2
            pos += 2
        }
        var value = 0uL
        var digits = 0
        var overflow = false
        var badUnderscore = false
        var lastWasUnderscore = false
        val base = radix.toULong()
        while (pos < source.length) {
            val ch = source[pos]
            if (ch == '_') {
                if (digits == 0) badUnderscore = true
                lastWasUnderscore = true
                pos++
                continue
            }
            val digit = digitValue(ch, radix)
            if (digit < 0) break
            if (!overflow) {
                val d = digit.toULong()
                if (value > (ULong.MAX_VALUE - d) / base) overflow = true else value = value * base + d
            }
            digits++
            lastWasUnderscore = false
            pos++
        }
        if (lastWasUnderscore) badUnderscore = true

        if (radix == 10 && scanFloatTail()) {
            while (isIdentPart(peekChar())) pos++
            report(start, pos, "Floating-point literals are not supported in Kite (found '${source.substring(start, pos)}'); use Int or Long")
            return
        }

        var kind = TokenKind.INT
        when (peekChar()) {
            'L' -> {
                kind = TokenKind.LONG
                pos++
            }

            'l' -> {
                pos++
                report(start, pos, "Use an uppercase 'L' suffix for Long literals")
                return
            }
        }
        if (peekChar() == 'u' || peekChar() == 'U') {
            pos++
            if (peekChar() == 'L') pos++
            report(start, pos, "Unsigned literals are not supported in Kite")
            return
        }
        if (isIdentPart(peekChar())) {
            while (isIdentPart(peekChar())) pos++
            report(start, pos, "Invalid number literal '${source.substring(start, pos)}'")
            return
        }
        when {
            digits == 0 -> report(start, pos, "Number literal '${source.substring(start, pos)}' has no digits")

            radix == 10 && digits > 1 && source[start] == '0' ->
                report(start, pos, "Leading zeros are not allowed in '${source.substring(start, pos)}' (Kotlin has no octal literals)")

            badUnderscore -> report(start, pos, "Illegal underscore in number literal '${source.substring(start, pos)}'")

            overflow -> report(start, pos, "Number literal '${source.substring(start, pos)}' is too large")

            else -> emit(kind, start, pos, value = value)
        }
    }

    /** Consumes a fractional part, exponent or float suffix after decimal digits; true if one was found. */
    private fun scanFloatTail(): Boolean {
        var isFloat = false
        if (peekChar() == '.' && peekChar(1) in '0'..'9') {
            isFloat = true
            pos++
            skipDigits()
        }
        val hasExponent = (peekChar() == 'e' || peekChar() == 'E') &&
            (peekChar(1) in '0'..'9' || ((peekChar(1) == '+' || peekChar(1) == '-') && peekChar(2) in '0'..'9'))
        if (hasExponent) {
            isFloat = true
            pos += 2
            skipDigits()
        }
        if (peekChar() == 'f' || peekChar() == 'F') {
            isFloat = true
            pos++
        }
        return isFloat
    }

    private fun skipDigits() {
        while (peekChar() in '0'..'9' || peekChar() == '_') pos++
    }

    private fun lexChar() {
        val start = pos
        pos++
        if (pos >= source.length || source[pos] == '\n') {
            report(start, pos, "Unclosed character literal")
            return
        }
        if (source[pos] == '\'') {
            pos++
            report(start, pos, "Empty character literal")
            return
        }
        val ch: Char? = if (source[pos] == '\\') readEscape() else source[pos++]
        if (peekChar() != '\'') {
            var p = pos
            while (p < source.length && source[p] != '\'' && source[p] != '\n') p++
            if (p < source.length && source[p] == '\'') {
                pos = p + 1
                report(start, pos, "Too many characters in a character literal")
            } else {
                pos = p
                report(start, pos, "Unclosed character literal")
            }
            return
        }
        pos++
        if (ch != null) emit(TokenKind.CHAR, start, pos, value = ch.code.toULong(), literal = ch.toString())
    }

    private fun lexString() {
        val start = pos
        if (source.startsWith("\"\"\"", pos)) {
            lexRawString()
            return
        }
        pos++
        val text = StringBuilder()
        var ok = true
        while (true) {
            if (pos >= source.length || source[pos] == '\n') {
                report(start, pos, "Unclosed string literal")
                return
            }
            val c = source[pos]
            when {
                c == '"' -> {
                    pos++
                    break
                }

                c == '\\' -> {
                    val escaped = readEscape()
                    if (escaped == null) ok = false else text.append(escaped)
                }

                // Kotlin starts a template at '$' + '{' or an identifier start (Unicode letters included).
                c == '$' && (peekChar(1) == '{' || isIdentStart(peekChar(1)) || peekChar(1).code > 0x7F) -> {
                    skipTemplate()
                    ok = false
                }

                else -> {
                    text.append(c)
                    pos++
                }
            }
        }
        if (ok) emit(TokenKind.STRING, start, pos, literal = text.toString())
    }

    private fun skipTemplate() {
        val start = pos
        if (peekChar(1) == '{') {
            var p = pos + 2
            while (p < source.length && source[p] != '}' && source[p] != '\n' && source[p] != '"') p++
            pos = if (p < source.length && source[p] == '}') p + 1 else p
        } else {
            pos++
            while (isIdentPart(peekChar())) pos++
        }
        report(start, pos, "String templates are not supported in Kite; concatenate with '+' or escape the dollar sign as \\$")
    }

    private fun lexRawString() {
        val startLine = line
        val startColumn = column(pos)
        pos += 3
        val close = source.indexOf("\"\"\"", pos)
        val end = if (close < 0) source.length else close + 3
        while (pos < end) {
            if (source[pos] == '\n') newline() else pos++
        }
        diagnostics += Diagnostic(
            SourceSpan(startLine, startColumn, 3),
            "Raw strings (\"\"\") are not supported in Kite; use a regular string with escapes",
        )
    }

    /** Reads an escape sequence starting at a backslash; returns null (after reporting) when it is invalid. */
    private fun readEscape(): Char? {
        val start = pos
        pos++
        if (pos >= source.length || source[pos] == '\n') {
            report(start, pos, "Unfinished escape sequence")
            return null
        }
        val e = source[pos]
        pos++
        return when (e) {
            't' -> '\t'

            'b' -> '\b'

            'n' -> '\n'

            'r' -> '\r'

            '\'' -> '\''

            '"' -> '"'

            '\\' -> '\\'

            '$' -> '$'

            'u' -> {
                val hex = if (pos + 4 <= source.length) source.substring(pos, pos + 4) else ""
                if (hex.length == 4 && hex.all { digitValue(it, 16) >= 0 }) {
                    pos += 4
                    Char(hex.toInt(16))
                } else {
                    report(start, pos, "Invalid unicode escape; expected \\uXXXX")
                    null
                }
            }

            else -> {
                report(start, pos, "Unsupported escape sequence '\\$e'")
                null
            }
        }
    }

    private fun lexOperator() {
        val start = pos
        val c = source[pos]
        val n = peekChar(1)
        when (c) {
            '+' -> when (n) {
                '=' -> op(TokenKind.PLUS_ASSIGN, 2)
                '+' -> op(TokenKind.INC, 2)
                else -> op(TokenKind.PLUS, 1)
            }

            '-' -> when (n) {
                '=' -> op(TokenKind.MINUS_ASSIGN, 2)
                '-' -> op(TokenKind.DEC, 2)
                '>' -> op(TokenKind.ARROW, 2)
                else -> op(TokenKind.MINUS, 1)
            }

            '*' -> if (n == '=') op(TokenKind.STAR_ASSIGN, 2) else op(TokenKind.STAR, 1)

            '/' -> if (n == '=') op(TokenKind.SLASH_ASSIGN, 2) else op(TokenKind.SLASH, 1)

            '%' -> if (n == '=') op(TokenKind.PERCENT_ASSIGN, 2) else op(TokenKind.PERCENT, 1)

            '=' -> when {
                n == '=' && peekChar(2) == '=' -> fail(start, 3, "Identity equality '===' is not supported; use '=='")
                n == '=' -> op(TokenKind.EQ_EQ, 2)
                else -> op(TokenKind.ASSIGN, 1)
            }

            '!' -> when {
                n == '=' && peekChar(2) == '=' -> fail(start, 3, "Identity inequality '!==' is not supported; use '!='")
                n == '=' -> op(TokenKind.NOT_EQ, 2)
                n == 'i' && peekChar(2) == 'n' && !isIdentPart(peekChar(3)) -> op(TokenKind.NOT_IN, 3)
                else -> op(TokenKind.BANG, 1)
            }

            '<' -> if (n == '=') op(TokenKind.LE, 2) else op(TokenKind.LT, 1)

            '>' -> if (n == '=') op(TokenKind.GE, 2) else op(TokenKind.GT, 1)

            '&' -> if (n == '&') op(TokenKind.AND_AND, 2) else fail(start, 1, "'&' is not a Kite operator; use 'and' for bitwise AND or '&&'")

            '|' -> if (n == '|') op(TokenKind.OR_OR, 2) else fail(start, 1, "'|' is not a Kite operator; use 'or' for bitwise OR or '||'")

            '.' -> when {
                n == '.' && peekChar(2) == '<' -> fail(start, 3, "'..<' is not supported; use 'until'")

                n == '.' -> op(TokenKind.DOT_DOT, 2)

                n in '0'..'9' -> {
                    pos++
                    skipDigits()
                    while (isIdentPart(peekChar())) pos++
                    report(start, pos, "Floating-point literals are not supported in Kite (found '${source.substring(start, pos)}'); use Int or Long")
                }

                else -> op(TokenKind.DOT, 1)
            }

            ':' -> if (n == ':') op(TokenKind.COLON_COLON, 2) else op(TokenKind.COLON, 1)

            ';' -> op(TokenKind.SEMICOLON, 1)

            ',' -> op(TokenKind.COMMA, 1)

            '(' -> op(TokenKind.LPAREN, 1)

            ')' -> op(TokenKind.RPAREN, 1)

            '[' -> op(TokenKind.LBRACKET, 1)

            ']' -> op(TokenKind.RBRACKET, 1)

            '{' -> op(TokenKind.LBRACE, 1)

            '}' -> op(TokenKind.RBRACE, 1)

            '?' -> op(TokenKind.QUESTION, 1)

            '@' -> op(TokenKind.AT, 1)

            '^' -> fail(start, 1, "'^' is not a Kite operator; use 'xor'")

            '~' -> fail(start, 1, "'~' is not a Kite operator; use 'xor -1' to invert bits")

            else -> if (c.code > 0x7F) {
                fail(start, 1, "Non-ASCII character '$c' outside a string or character literal (Kite identifiers are ASCII)")
            } else {
                fail(start, 1, "Unexpected character '$c'")
            }
        }
    }

    private fun op(kind: TokenKind, length: Int) {
        val start = pos
        pos += length
        emit(kind, start, pos)
    }

    private fun fail(start: Int, length: Int, message: String) {
        pos = start + length
        report(start, pos, message)
    }

    // ---------------------------------------------------------------- helpers

    private fun emit(kind: TokenKind, start: Int, end: Int, value: ULong = 0uL, literal: String = "") {
        tokens += Token(
            kind = kind,
            text = source.substring(start, end),
            span = SourceSpan(line, column(start), end - start),
            offset = start,
            newlineBefore = newlineBefore,
            value = value,
            literal = literal,
        )
        newlineBefore = false
    }

    private fun report(start: Int, end: Int, message: String) {
        diagnostics += Diagnostic(SourceSpan(line, column(start), maxOf(1, end - start)), message)
    }

    private fun column(offset: Int): Int = offset - lineStart + 1

    private fun peekChar(ahead: Int = 0): Char = if (pos + ahead < source.length) source[pos + ahead] else '\u0000'

    private companion object {
        const val TARGET_DIRECTIVE = "//@target"

        fun isIdentStart(c: Char): Boolean = c == '_' || c in 'a'..'z' || c in 'A'..'Z'

        fun isIdentPart(c: Char): Boolean = isIdentStart(c) || c in '0'..'9'

        fun digitValue(c: Char, radix: Int): Int {
            val d = when (c) {
                in '0'..'9' -> c - '0'
                in 'a'..'f' -> c - 'a' + 10
                in 'A'..'F' -> c - 'A' + 10
                else -> -1
            }
            return if (d in 0 until radix) d else -1
        }
    }
}
