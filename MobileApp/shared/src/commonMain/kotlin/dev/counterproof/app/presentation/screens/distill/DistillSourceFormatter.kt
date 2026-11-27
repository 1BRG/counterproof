package dev.counterproof.app.presentation.screens.distill

/**
 * Display-only formatting of a distilled `kotlin.test` suite for the Export Tests code preview. The saved and copied
 * `.kt` stays exactly as the emitter wrote it; only the preview breaks a long single-line
 * `assertEquals(expected, solve(...))` (or `assertContentEquals`) across indented lines, idiomatic-Kotlin style:
 *
 * ```
 * assertEquals(
 *     listOf(Interval(0, 1), Interval(2, 3)),
 *     solve(listOf(Interval(2, 3), Interval(0, 1))),
 * )
 * ```
 *
 * so screenshots never slice a line mid-token. The preview keeps its horizontal scroll as the safety net for
 * whatever still runs long.
 */
object DistillSourceFormatter {
    /** Lines at or under this many characters (indent included) are shown as emitted. */
    const val MAX_LINE = 64

    private const val INDENT = "    "
    private val ASSERTIONS = listOf("assertEquals(", "assertContentEquals(")

    /** [source] with every over-long two-argument assertion line wrapped; every other line untouched. */
    fun format(source: String, maxLine: Int = MAX_LINE): String = source.lines().joinToString("\n") { line -> wrap(line, maxLine) ?: line }

    /** The wrapped lines for one assertion line, or null when it fits or is not a plain two-argument assertion. */
    private fun wrap(line: String, maxLine: Int): String? {
        if (line.length <= maxLine) return null
        val indent = line.takeWhile { it == ' ' || it == '\t' }
        val body = line.substring(indent.length).trimEnd()
        val head = ASSERTIONS.firstOrNull { body.startsWith(it) } ?: return null
        if (!body.endsWith(")")) return null
        val inner = body.substring(head.length, body.length - 1)
        // The call's own closing parenthesis must be the last character: the argument list has to balance on its own.
        val args = splitTopLevel(inner) ?: return null
        if (args.size != 2 || args.any { it.isBlank() }) return null
        val argIndent = indent + INDENT
        return buildString {
            append(indent).append(head).append('\n')
            args.forEach { append(argIndent).append(it.trim()).append(",\n") }
            append(indent).append(')')
        }
    }

    /** [text] split at its depth-0 commas, ignoring commas inside brackets and string/char literals; null if unbalanced. */
    private fun splitTopLevel(text: String): List<String>? {
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        var quote: Char? = null
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quote != null) {
                if (c == '\\') {
                    i++
                } else if (c == quote) {
                    quote = null
                }
            } else {
                when (c) {
                    '"', '\'' -> quote = c

                    '(', '[', '{' -> depth++

                    ')', ']', '}' -> if (--depth < 0) return null

                    ',' -> if (depth == 0) {
                        parts += text.substring(start, i)
                        start = i + 1
                    }
                }
            }
            i++
        }
        if (depth != 0 || quote != null) return null
        parts += text.substring(start)
        return parts
    }
}
