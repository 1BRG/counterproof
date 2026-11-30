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

    /** The marker the emitter writes before each clause ruled both acceptable. */
    const val OPEN_CLAUSE_MARKER = "// OPEN CLAUSE:"

    /**
     * What a suite with no tests and no checks means. Such a suite is not an export: its header would cite
     * "discriminating probes" over an empty class, so the preview explains the consensus instead.
     */
    sealed interface Consensus {
        /** A normal suite: at least one test or check. */
        data object None : Consensus

        /** No input told the options apart: 0 distinguishing tests were needed. */
        data object FullAgreement : Consensus

        /** The options differ only where both were ruled acceptable: [openClauses] `OPEN CLAUSE` notes, no assertion. */
        data class OpenClausesOnly(val openClauses: Int) : Consensus
    }

    /**
     * The [Consensus] of a suite with [testCount] tests and [obligationCount] checks whose emitted text is [source]. An
     * empty [source] (nothing distilled yet) is never a consensus.
     */
    fun consensusOf(testCount: Int, obligationCount: Int, source: String): Consensus {
        if (testCount != 0 || obligationCount != 0 || source.isBlank()) return Consensus.None
        val clauses = source.lineSequence().count { it.trimStart().startsWith(OPEN_CLAUSE_MARKER) }
        return if (clauses > 0) Consensus.OpenClausesOnly(clauses) else Consensus.FullAgreement
    }

    /**
     * The preview text for a suite: [format] of [source] for a normal suite; for a consensus, a commented explanation
     * (plus, for open clauses only, the clause notes themselves) in place of an empty test class.
     */
    fun display(testCount: Int, obligationCount: Int, source: String, maxLine: Int = MAX_LINE): String = when (val consensus = consensusOf(testCount, obligationCount, source)) {
        Consensus.None -> format(source, maxLine)

        Consensus.FullAgreement -> AGREEMENT.joinToString(NL)

        is Consensus.OpenClausesOnly -> buildList {
            addAll(OPEN_CLAUSES_ONLY)
            val lines = source.lines()
            lines.forEachIndexed { i, line ->
                if (line.trimStart().startsWith(OPEN_CLAUSE_MARKER)) {
                    add("")
                    add(line.trim())
                    lines.getOrNull(i + 1)?.trim()?.takeIf { it.startsWith("//") }?.let(::add)
                }
            }
        }.joinToString(NL)
    }

    private const val NL = "\n"

    private val AGREEMENT = listOf(
        "// Counterproof · Compare & Vote consensus",
        "//",
        "// All options agreed: 0 distinguishing tests were needed.",
        "// Every input the search generated produced the same",
        "// result in every implementation, so there is nothing",
        "// to assert. No kotlin.test suite was exported.",
    )

    private val OPEN_CLAUSES_ONLY = listOf(
        "// Counterproof · Compare & Vote consensus (open clauses)",
        "//",
        "// The options differ only on inputs you ruled both",
        "// acceptable, so no test can assert a single expected",
        "// result. No kotlin.test suite was exported; the open",
        "// clauses are kept below for reference.",
    )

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
