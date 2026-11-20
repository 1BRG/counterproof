package dev.counterproof.app.ai.workspace

/**
 * One Kite source exactly as an agent sees it (blueprint Section 6.2): [text] with every `//@target` directive removed
 * and, when a [Deidentifier] is active, reprinted with renamed identifiers. [displayLine] turns an engine line number
 * (always the original numbering) into the 1-based line of [text], so every line a tool reports matches what
 * `read_case` showed.
 *
 * A line with no display line of its own (a removed directive, or a line the de-identified reprint does not start a
 * statement on) maps to the nearest following mapped line (the statement a directive guards), else the nearest
 * preceding one; the same rule the Bench's visible source uses.
 */
class AgentSource private constructor(
    val text: String,
    private val originalLineCount: Int,
    private val direct: (Int) -> Int?,
) {
    /** The lines of [text]. */
    val lines: List<String> = if (text.isEmpty()) emptyList() else text.trimEnd('\n').lines()

    /** The display line (1-based) of original line [originalLine], or null when it is outside the source. */
    fun displayLine(originalLine: Int): Int? {
        if (originalLine < 1 || originalLine > originalLineCount) return null
        direct(originalLine)?.let { return it }
        for (line in originalLine + 1..originalLineCount) direct(line)?.let { return it }
        for (line in originalLine - 1 downTo 1) direct(line)?.let { return it }
        return null
    }

    /** [text] with each line prefixed by its 1-based number (`3| code`). */
    fun numbered(): String = lines.withIndex().joinToString("\n") { (i, line) -> "${i + 1}| $line" }

    companion object {
        /** [source] as an agent sees it, de-identified through [deidentifier] when it is non-null. */
        fun of(source: String, deidentifier: Deidentifier?): AgentSource = if (deidentifier == null) plain(source) else deidentified(source, deidentifier)

        /** Directives stripped (the [Deidentifier.stripTargetDirectives] rule), identifiers unchanged. */
        fun plain(source: String): AgentSource {
            val raw = source.trimEnd().lines()
            val displayOf = IntArray(raw.size)
            val visible = ArrayList<String>(raw.size)
            for ((i, line) in raw.withIndex()) {
                val at = line.indexOf(Deidentifier.TARGET_DIRECTIVE)
                val kept = if (at < 0) line else line.substring(0, at).trimEnd()
                if (at >= 0 && kept.isBlank()) continue
                visible += kept
                displayOf[i] = visible.size
            }
            return AgentSource(visible.joinToString("\n"), raw.size) { line -> displayOf[line - 1].takeIf { it > 0 } }
        }

        private fun deidentified(source: String, deidentifier: Deidentifier): AgentSource {
            val printed = deidentifier.deidentifyWithLines(source)
            return AgentSource(printed.text.trimEnd(), source.trimEnd().lines().size) { printed.displayLine(it) }
        }
    }
}
