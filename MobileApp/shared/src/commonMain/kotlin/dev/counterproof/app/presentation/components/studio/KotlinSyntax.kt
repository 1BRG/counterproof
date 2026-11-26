package dev.counterproof.app.presentation.components.studio

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import dev.counterproof.app.designsystem.theme.CounterproofColors

/** The eight syntax classes of the North Star Kotlin palette. */
enum class SyntaxKind { Keyword, Function, Type, Number, String, Operator, Ident, Comment }

/** One coloured run of a line: `[start, end)` in the source string. */
data class SyntaxToken(val kind: SyntaxKind, val start: Int, val end: Int)

/**
 * A presentation-only, single-line Kotlin (and Kite) highlighter. It is deliberately lexical: keywords, literals and
 * comments by shape; an identifier followed by `(` is a function, a capitalised one is a type. Whitespace is left
 * unstyled. Pure and allocation-light; callers `remember` the result per line.
 */
object KotlinSyntax {
    private val keywords: Set<String> = setOf(
        "fun", "val", "var", "if", "else", "for", "in", "while", "do", "return", "when", "is", "as", "break",
        "continue", "class", "object", "interface", "true", "false", "null", "this", "super", "until", "downTo",
        "step", "typealias", "package", "import", "private", "public", "internal", "override", "data", "enum",
        "sealed", "open", "abstract", "const", "lateinit", "by", "companion", "init", "throw", "try", "catch",
        "finally", "contract",
    )
    private const val OPERATOR_CHARS = "+-*/%=<>!&|^~?:.,;()[]{}@"

    fun tokenize(line: String): List<SyntaxToken> {
        val out = ArrayList<SyntaxToken>()
        var i = 0
        val n = line.length
        while (i < n) {
            val c = line[i]
            when {
                c.isWhitespace() -> i++

                c == '/' && i + 1 < n && line[i + 1] == '/' -> {
                    out += SyntaxToken(SyntaxKind.Comment, i, n)
                    i = n
                }

                c == '/' && i + 1 < n && line[i + 1] == '*' -> {
                    val close = line.indexOf("*/", i + 2)
                    val end = if (close < 0) n else close + 2
                    out += SyntaxToken(SyntaxKind.Comment, i, end)
                    i = end
                }

                c == '"' || c == '\'' -> {
                    var j = i + 1
                    while (j < n && line[j] != c) j += if (line[j] == '\\' && j + 1 < n) 2 else 1
                    val end = minOf(n, j + 1)
                    out += SyntaxToken(SyntaxKind.String, i, end)
                    i = end
                }

                c.isDigit() -> {
                    var j = i + 1
                    while (j < n && (line[j].isLetterOrDigit() || line[j] == '_' || (line[j] == '.' && j + 1 < n && line[j + 1].isDigit()))) j++
                    out += SyntaxToken(SyntaxKind.Number, i, j)
                    i = j
                }

                c.isLetter() || c == '_' -> {
                    var j = i + 1
                    while (j < n && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                    val word = line.substring(i, j)
                    var k = j
                    while (k < n && line[k] == ' ') k++
                    val kind = when {
                        word in keywords -> SyntaxKind.Keyword
                        k < n && line[k] == '(' -> SyntaxKind.Function
                        word[0].isUpperCase() -> SyntaxKind.Type
                        else -> SyntaxKind.Ident
                    }
                    out += SyntaxToken(kind, i, j)
                    i = j
                }

                c in OPERATOR_CHARS -> {
                    var j = i + 1
                    while (j < n && line[j] in OPERATOR_CHARS && line[j] !in "()[]{},;") j++
                    out += SyntaxToken(SyntaxKind.Operator, i, j)
                    i = j
                }

                else -> {
                    out += SyntaxToken(SyntaxKind.Ident, i, i + 1)
                    i++
                }
            }
        }
        return out
    }

    fun colorOf(kind: SyntaxKind): Color = when (kind) {
        SyntaxKind.Keyword -> CounterproofColors.syntaxKeyword
        SyntaxKind.Function -> CounterproofColors.syntaxFunction
        SyntaxKind.Type -> CounterproofColors.syntaxType
        SyntaxKind.Number -> CounterproofColors.syntaxNumber
        SyntaxKind.String -> CounterproofColors.syntaxString
        SyntaxKind.Operator -> CounterproofColors.syntaxOperator
        SyntaxKind.Ident -> CounterproofColors.syntaxIdent
        SyntaxKind.Comment -> CounterproofColors.syntaxComment
    }

    fun highlight(line: String): AnnotatedString = buildAnnotatedString {
        append(line)
        for (token in tokenize(line)) {
            addStyle(SpanStyle(color = colorOf(token.kind)), token.start, token.end)
        }
    }
}
