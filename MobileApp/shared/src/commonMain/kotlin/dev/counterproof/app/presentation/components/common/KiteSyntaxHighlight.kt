package dev.counterproof.app.presentation.components.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import dev.counterproof.app.presentation.theme.BenchTokens

/**
 * A presentation-only syntax colourer for one line of Kite (a Kotlin subset): keywords, built-in types, integer and
 * string literals, and `//` comments (`DESIGN.md`, Code). It never changes the text, only adds spans, so line widths,
 * tap offsets and test lookups are those of the plain line.
 *
 * It is a single left-to-right scan with no regex and no allocation beyond the builder, so it is cheap enough to run
 * once per line inside a `remember`.
 */
object KiteSyntaxHighlight {
    val KEYWORDS: Set<String> = setOf(
        "fun", "val", "var", "if", "else", "for", "in", "while", "do", "return", "when", "until", "downTo", "step",
        "true", "false", "null", "is", "as", "break", "continue", "require", "check", "error", "contract",
    )

    val TYPES: Set<String> = setOf(
        "Int", "Long", "Boolean", "Char", "String", "Unit", "IntArray", "LongArray", "BooleanArray", "CharArray",
        "Array", "List", "MutableList", "Map", "MutableMap", "Set", "MutableSet", "Pair",
    )

    /** [line] with keyword, type, literal and comment spans; [base] colours everything else. */
    fun highlight(line: String, base: Color = BenchTokens.SyntaxDefault): AnnotatedString = buildAnnotatedString {
        append(line)
        addStyle(SpanStyle(color = base), 0, line.length)
        var i = 0
        val n = line.length
        while (i < n) {
            val c = line[i]
            when {
                c == '/' && i + 1 < n && line[i + 1] == '/' -> {
                    addStyle(SpanStyle(color = BenchTokens.SyntaxComment), i, n)
                    i = n
                }

                c == '"' || c == '\'' -> {
                    var j = i + 1
                    while (j < n && line[j] != c) j += if (line[j] == '\\') 2 else 1
                    val end = (j + 1).coerceAtMost(n)
                    addStyle(SpanStyle(color = BenchTokens.SyntaxLiteral), i, end)
                    i = end
                }

                c.isDigit() && (i == 0 || !isWordChar(line[i - 1])) -> {
                    var j = i + 1
                    while (j < n && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                    addStyle(SpanStyle(color = BenchTokens.SyntaxLiteral), i, j)
                    i = j
                }

                c.isLetter() || c == '_' -> {
                    var j = i + 1
                    while (j < n && isWordChar(line[j])) j++
                    val word = line.substring(i, j)
                    val color = when (word) {
                        in KEYWORDS -> BenchTokens.SyntaxKeyword
                        in TYPES -> BenchTokens.SyntaxType
                        else -> null
                    }
                    if (color != null) addStyle(SpanStyle(color = color), i, j)
                    i = j
                }

                else -> i++
            }
        }
    }

    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'
}
