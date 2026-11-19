package dev.counterproof.app.presentation.components.common

/**
 * A lane's source as a person sees it (blueprint Section 6.2): every `//@target` directive is stripped, because it
 * spells out the bug. A line that holds only a directive disappears; code followed by an inline directive keeps the
 * code. The visible [lines] are numbered `1..lines.size` with no gaps.
 *
 * Everything the engine reports by source line (gate lines, playheads, splits, the Slice, line heat and counts) uses
 * the original numbering, so it goes through [displayLine] and the `remap` helpers before it reaches the screen. The raw
 * text is never changed anywhere else: compilation, capsule hashes and verification keep the original source.
 */
class VisibleSource private constructor(
    /** The lines shown, directives removed. */
    val lines: List<String>,
    /** 1-based display line of each original line (index `original - 1`); 0 when it has no display line. Null: identity. */
    private val displayOf: IntArray?,
    /** Whether original line `i + 1` was kept (false for a removed directive line). */
    private val kept: BooleanArray?,
) {
    /**
     * The display line of [originalLine] (1-based), or null when it is outside the source. A removed directive line
     * maps to the nearest following visible non-blank line (the statement it guards), else to the nearest preceding one.
     */
    fun displayLine(originalLine: Int): Int? {
        val map = displayOf ?: return originalLine.takeIf { it > 0 }
        if (originalLine < 1 || originalLine > map.size) return null
        return map[originalLine - 1].takeIf { it > 0 }
    }

    /** [heat] indexed by original line (`heat[line - 1]`) re-indexed by display line; removed lines are dropped. */
    fun remapHeat(heat: List<Float>): List<Float> {
        val map = displayOf ?: return heat
        val out = FloatArray(lines.size)
        for (i in heat.indices) {
            if (i >= map.size || kept?.get(i) != true) continue
            val d = map[i]
            if (d in 1..out.size) out[d - 1] = maxOf(out[d - 1], heat[i])
        }
        return out.asList()
    }

    /** [counts] keyed by original line re-keyed by display line; removed lines are dropped. */
    fun remapCounts(counts: Map<Int, Int>): Map<Int, Int> {
        if (displayOf == null) return counts
        val out = LinkedHashMap<Int, Int>()
        for ((line, count) in counts) {
            val d = keptDisplayLine(line) ?: continue
            out[d] = (out[d] ?: 0) + count
        }
        return out
    }

    /** [original] line numbers as display line numbers; removed lines are dropped. */
    fun remapLines(original: Set<Int>): Set<Int> {
        if (displayOf == null) return original
        return original.mapNotNullTo(LinkedHashSet()) { keptDisplayLine(it) }
    }

    private fun keptDisplayLine(originalLine: Int): Int? {
        val k = kept ?: return displayLine(originalLine)
        if (originalLine < 1 || originalLine > k.size || !k[originalLine - 1]) return null
        return displayLine(originalLine)
    }

    companion object {
        const val TARGET_DIRECTIVE: String = "//@target"

        /** No source known: line numbers pass through unchanged and nothing is shown. */
        val Identity: VisibleSource = VisibleSource(emptyList(), null, null)

        /** [source] (trailing whitespace trimmed, like every source pane) with its directives stripped. */
        fun of(source: String): VisibleSource {
            val raw = source.trimEnd().lines()
            val visible = ArrayList<String>(raw.size)
            val displayOf = IntArray(raw.size)
            val kept = BooleanArray(raw.size)
            for ((i, line) in raw.withIndex()) {
                val at = line.indexOf(TARGET_DIRECTIVE)
                val text = if (at < 0) line else line.substring(0, at).trimEnd()
                if (at >= 0 && text.isBlank()) continue
                visible += text
                kept[i] = true
                displayOf[i] = visible.size
            }
            // A removed directive points at the statement it guards: the next visible non-blank line, else the previous.
            for (i in raw.indices) {
                if (kept[i]) continue
                displayOf[i] = nearest(raw, kept, displayOf, i, step = 1) ?: nearest(raw, kept, displayOf, i, step = -1) ?: 0
            }
            return VisibleSource(visible, displayOf, kept)
        }

        /** The visible lines of [source]: [of]`(source).lines`. */
        fun linesOf(source: String): List<String> = of(source).lines

        private fun nearest(raw: List<String>, kept: BooleanArray, displayOf: IntArray, from: Int, step: Int): Int? {
            var j = from + step
            while (j in raw.indices) {
                if (kept[j] && raw[j].isNotBlank()) return displayOf[j]
                j += step
            }
            return null
        }
    }
}
