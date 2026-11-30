package dev.counterproof.app.presentation.components.agent

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.presentation.theme.CounterproofFonts

/** `### Heading` / `## Heading` at a line start (up to three spaces of indent, as in CommonMark). */
private val headingPrefix = Regex("""^ {0,3}#{1,6}[ \t]+""")

private val strong = SpanStyle(fontWeight = FontWeight.SemiBold)

/** Inline `code` in a plain monospace face on a subtle translucent tint: the fallback when no theme font is at hand. */
val AgentProseCodeStyle: SpanStyle = SpanStyle(
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = CounterproofFonts.NO_LIGATURES,
    fontSize = 0.9.em,
    background = CounterproofColors.borderSubtle,
)

/**
 * Model prose as an [AnnotatedString] with a small, dependency-free subset of Markdown (no block parser): inline
 * `` `code` `` in [codeStyle], `**bold**` in [strongStyle], and `### ` / `## ` heading prefixes stripped with the whole
 * line in [headingStyle]. Plain runs between spans get [AgentTranscriptFormatter.cleanProseRun] (LaTeX to Unicode);
 * code is kept verbatim. Any delimiter without its partner on the same line stays literal text, so malformed model
 * output never loses characters.
 */
fun formatAgentProse(
    text: String,
    codeStyle: SpanStyle = AgentProseCodeStyle,
    strongStyle: SpanStyle = strong,
    headingStyle: SpanStyle = strong,
): AnnotatedString = buildAnnotatedString {
    val inline = InlineMarkdown(this, codeStyle, strongStyle)
    text.trim().lines().forEachIndexed { index, rawLine ->
        if (index > 0) append('\n')
        val line = rawLine.trimEnd()
        val heading = headingPrefix.find(line)
        if (heading != null) {
            withStyle(headingStyle) { inline.append(line.substring(heading.range.last + 1), allowStrong = true) }
        } else {
            inline.append(line, allowStrong = true)
        }
    }
}

/** [formatAgentProse] in the app's JetBrains Mono (ligatures off), remembered per [text]. */
@Composable
fun rememberAgentProse(text: String): AnnotatedString {
    val mono = CounterproofFonts.mono
    return remember(text, mono) { formatAgentProse(text, codeStyle = AgentProseCodeStyle.copy(fontFamily = mono)) }
}

private class InlineMarkdown(
    private val out: AnnotatedString.Builder,
    private val codeStyle: SpanStyle,
    private val strongStyle: SpanStyle,
) {
    private val plain = StringBuilder()

    /** Appends one line (never containing `\n`), styling paired spans; `**` is not nested inside `**`. */
    fun append(line: String, allowStrong: Boolean) {
        var i = 0
        while (i < line.length) {
            if (line[i] == '`') {
                val end = line.indexOf('`', i + 1)
                if (end > i + 1) {
                    flush()
                    out.withStyle(codeStyle) { append(line.substring(i + 1, end)) }
                    i = end + 1
                    continue
                }
            } else if (allowStrong && line.startsWith("**", i)) {
                val end = closingStrong(line, i + 2)
                if (end > i + 2) {
                    flush()
                    out.withStyle(strongStyle) { this@InlineMarkdown.append(line.substring(i + 2, end), allowStrong = false) }
                    i = end + 2
                    continue
                }
            }
            plain.append(line[i])
            i++
        }
        flush()
    }

    /** The index of the `**` closing a bold span opened before [from], skipping paired code spans; -1 when none. */
    private fun closingStrong(line: String, from: Int): Int {
        var i = from
        while (i < line.length) {
            when {
                line[i] == '`' -> {
                    val end = line.indexOf('`', i + 1)
                    i = if (end > i + 1) end + 1 else i + 1
                }

                line.startsWith("**", i) -> return i

                else -> i++
            }
        }
        return -1
    }

    private fun flush() {
        if (plain.isEmpty()) return
        out.append(AgentTranscriptFormatter.cleanProseRun(plain.toString()))
        plain.clear()
    }
}
