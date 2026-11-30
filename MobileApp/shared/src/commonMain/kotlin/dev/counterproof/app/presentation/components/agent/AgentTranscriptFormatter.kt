package dev.counterproof.app.presentation.components.agent

/** How a formatted tool call reads at a glance: a plain step, one that found the bug or was accepted, or a refusal. */
enum class ToolCallTone { Neutral, Found, Rejected }

/**
 * A tool call as the Clean Agent Run shows it: a human [title] (`Ran Input`), a compact [argsSummary]
 * (`Graph(n = 4, 3 edges)`), a one-line [resultSummary] (`Buggy: true · Expected: false · Mismatch at line 12`) and
 * the untouched [rawArgs] / [rawResult] kept for the opt-in `Raw ▾` disclosure.
 */
data class FormattedToolCallUi(
    val title: String,
    val argsSummary: String,
    val resultSummary: String?,
    val tone: ToolCallTone,
    val rawArgs: String,
    val rawResult: String?,
)

/**
 * The kind of failure [AgentTranscriptFormatter.formatError] recognised. [DemoLimit] is the shared contest demo server
 * out of budget or rate-limited (`DEMO_BUDGET_EXHAUSTED`, `DEMO_RATE_LIMITED`).
 */
enum class AgentErrorKind { DemoLimit, RateLimit, Auth, Network, Generic }

/** A calm error notice: [headline] (`API rate limit reached`), one-line [summary], and the raw text behind `Details ▾`. */
data class FormattedErrorUi(
    val kind: AgentErrorKind,
    val headline: String,
    val summary: String,
    val details: String,
)

/**
 * Pure presentation formatting of an agent transcript (no `ai/` changes): editorial prose without LaTeX, structured
 * tool-call summaries in the app's vocabulary, and friendly error notices. Every input may be a pre-truncated preview
 * (120 characters ending in `…`), so nothing here assumes complete JSON: values are pulled out with tolerant scans and
 * anything unrecognised falls back to a cleaned, shortened line, never a raw `{...` dump.
 */
object AgentTranscriptFormatter {
    private const val ELLIPSIS = "…"
    private const val SUMMARY_MAX = 96

    // region Prose

    private val displayMath = Regex("""\$\$(.+?)\$\$""", RegexOption.DOT_MATCHES_ALL)
    private val inlineMath = Regex("""\$(?!\s)([^$\n]+?)(?<!\s)\$""")
    private val parenMath = Regex("""\\\((.+?)\\\)""", RegexOption.DOT_MATCHES_ALL)

    // Every literal `{`, `}`, `[` and `]` is escaped: Android's ICU regex engine rejects a bare `}` (PatternSyntaxException)
    // where the JVM's java.util.regex quietly treats it as a literal.
    private val bracketMath = Regex("""\\\[(.+?)\\\]""", RegexOption.DOT_MATCHES_ALL)
    private val textCommand = Regex("""\\(?:text|mathrm|mathit|mathbf|operatorname)\{([^\{\}]*)\}""")
    private val spacedMinus = Regex("""(?<=\s)-(?=\s)""")
    private val tokens: List<Pair<Regex, String>> = listOf(
        "neq" to "≠", "ne" to "≠", "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥", "times" to "×", "cdot" to "·",
        "rightarrow" to "→", "to" to "→", "leftarrow" to "←", "Rightarrow" to "⇒", "implies" to "⇒", "infty" to "∞",
        "in" to "∈", "notin" to "∉", "ldots" to "…", "dots" to "…", "cdots" to "…", "approx" to "≈", "pm" to "±",
        "land" to "∧", "lor" to "∨", "neg" to "¬", "lt" to "<", "gt" to ">", "quad" to " ", "qquad" to " ",
    ).map { (name, symbol) -> Regex("""\\$name(?![A-Za-z])""") to symbol }
    private val bold = Regex("""\*\*(.+?)\*\*""")
    private val squeeze = Regex("""[ \t]{2,}""")

    /**
     * Model prose as crisp editorial text: `$...$`, `$$...$$`, `\(...\)` and `\[...\]` delimiters dropped, common LaTeX
     * tokens turned into Unicode (`\neq` → `≠`, `\le` → `≤`, `\ge` → `≥`, `\times` → `×`, `\cdot` → `·`, `\to` → `→`),
     * a spaced `-` inside math into `−`, `\text{…}` unwrapped and `**bold**` markers removed.
     */
    fun formatProse(raw: String): String = squeeze.replace(bold.replace(cleanMath(raw)) { it.groupValues[1] }, " ").trim()

    /**
     * [formatProse] without the `**bold**` stripping or the trim: math delimiters dropped, LaTeX tokens turned into
     * Unicode and runs of spaces squeezed. [formatAgentProse] applies it to each plain run between Markdown spans.
     */
    fun cleanProseRun(raw: String): String = squeeze.replace(cleanMath(raw), " ")

    private fun cleanMath(raw: String): String {
        var text = raw
        text = displayMath.replace(text) { math(it.groupValues[1]) }
        text = bracketMath.replace(text) { math(it.groupValues[1]) }
        text = parenMath.replace(text) { math(it.groupValues[1]) }
        text = inlineMath.replace(text) { math(it.groupValues[1]) }
        return symbols(text)
    }

    private fun math(body: String): String {
        var m = textCommand.replace(body) { it.groupValues[1] }
        m = symbols(m)
        m = spacedMinus.replace(m, "−")
        m = m.replace("\\{", "{").replace("\\}", "}").replace("{", "").replace("}", "")
        m = m.replace("^2", "²").replace("^3", "³")
        return m.trim()
    }

    private fun symbols(text: String): String {
        var t = textCommand.replace(text) { it.groupValues[1] }
        for ((regex, symbol) in tokens) t = regex.replace(t, symbol)
        return t
    }

    // endregion

    // region Tool calls

    /** `apply_brush` → `Applied Preset` …; unknown tools are humanised (`my_tool` → `My tool`). */
    fun toolTitle(tool: String): String = when (tool) {
        "apply_brush" -> "Applied Preset"
        "run_probe" -> "Ran Input"
        "read_case" -> "Read Puzzle"
        "check_contract" -> "Checked Rules"
        "reduce_witness" -> "Shrank Input"
        "submit_witness" -> "Submitted Counterexample"
        "seek_step" -> "Inspected Step"
        "inspect_value" -> "Inspected Value"
        "slice" -> "Computed Root Cause"
        "first_divergence" -> "Found First Mismatch"
        "fork" -> "Tested What-If"
        "submit_report" -> "Submitted Report"
        "compile_kite" -> "Compiled Option"
        "submit_variant" -> "Submitted Option"
        else -> tool.split('_', '-', ' ').filter { it.isNotEmpty() }.joinToString(" ").replaceFirstChar { it.uppercase() }.ifEmpty { "Tool call" }
    }

    /**
     * A tool call as a title, an argument summary and a result summary. [argsPreview] and [resultPreview] are the
     * recorded previews (possibly truncated); they are kept verbatim as [FormattedToolCallUi.rawArgs] /
     * [FormattedToolCallUi.rawResult].
     */
    fun formatToolCall(tool: String, argsPreview: String, resultPreview: String?): FormattedToolCallUi {
        val result = resultPreview?.trim()
        val args = argsSummary(tool, argsPreview)
        val (summary, tone) = resultSummary(tool, result)
        return FormattedToolCallUi(
            title = toolTitle(tool),
            argsSummary = args,
            resultSummary = summary,
            tone = tone,
            rawArgs = argsPreview,
            rawResult = resultPreview,
        )
    }

    private fun argsSummary(tool: String, raw: String): String {
        val text = unescape(raw)
        return when (tool) {
            "apply_brush" -> {
                val brush = stringField(text, "brush")?.let(::humanize)
                val size = numberField(text, "size")
                val param = stringField(text, "param")
                listOfNotNull(brush, size?.let { "n = $it" }).joinToString(" · ").ifEmpty { param ?: fallback(text) }
            }

            "run_probe", "check_contract", "reduce_witness", "submit_witness" ->
                probeValues(text)?.let { valuesText(it) } ?: fallback(text)

            "compile_kite", "submit_variant" ->
                stringField(text, "label") ?: stringField(text, "source")?.let { shorten(it.lineSequence().first()) } ?: fallback(text)

            "submit_report" -> {
                val line = numberField(text, "rootCauseLine")
                if (line != null) "Root cause at line $line" else fallback(text)
            }

            "seek_step" -> numberField(text, "step")?.let { "Step $it" } ?: fallback(text)

            "inspect_value" -> listOfNotNull(stringField(text, "name"), numberField(text, "step")?.let { "at step $it" }).joinToString(" ").ifEmpty { fallback(text) }

            "fork" -> listOfNotNull(stringField(text, "name"), stringField(text, "value")?.let { "= $it" } ?: numberField(text, "value")?.let { "= $it" })
                .joinToString(" ").ifEmpty { fallback(text) }

            else -> fallback(text)
        }
    }

    private fun resultSummary(tool: String, raw: String?): Pair<String?, ToolCallTone> {
        if (raw == null) return null to ToolCallTone.Neutral
        if (raw.isEmpty()) return "No result" to ToolCallTone.Neutral
        val text = unescape(raw)
        val upper = text.uppercase()
        if (upper.startsWith("REJECTED")) {
            val reason = text.substringAfter(':', "").trim()
            return (if (reason.isEmpty()) "Rejected" else "Rejected · " + shorten(plainWords(reason))) to ToolCallTone.Rejected
        }
        if (upper.startsWith("ACCEPTED")) {
            val lane = Regex("""as lane (\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            return (if (lane != null) "Accepted as Option ${letter(lane)}" else "Accepted") to ToolCallTone.Found
        }
        return when (tool) {
            "run_probe" -> probeResult(text)
            "check_contract" -> contractResult(text) to ToolCallTone.Neutral
            "apply_brush" -> (probeValues(text)?.let { "Input " + valuesText(it) } ?: fallback(text)) to ToolCallTone.Neutral
            "reduce_witness" -> reduceResult(text) to ToolCallTone.Neutral
            "read_case" -> readCaseResult(text) to ToolCallTone.Neutral
            "compile_kite" -> (if (upper.startsWith("OK")) "Compiled" else shorten(plainWords(text))) to ToolCallTone.Neutral
            "first_divergence" -> shorten(plainWords(text.removePrefix("first divergence of ").replaceFirstChar { it.uppercase() })) to ToolCallTone.Found
            else -> shorten(plainWords(text)) to ToolCallTone.Neutral
        }
    }

    /** `valid: yes lane 0 (Suspect): 3, steps … split: yes, … proximity: 1.00` → `Buggy: 3 · Expected: 2 · Mismatch`. */
    private fun probeResult(text: String): Pair<String, ToolCallTone> {
        val parts = mutableListOf<String>()
        val invalid = Regex("""valid:\s*no,?\s*([^·\n]*)""").find(text)
        if (invalid != null) {
            parts += "Invalid input"
            invalid.groupValues[1].trim().takeIf { it.isNotEmpty() }?.let { parts += shorten(plainWords(it), 60) }
            return parts.joinToString(" · ") to ToolCallTone.Neutral
        }
        for (m in laneOutput.findAll(text)) {
            val index = m.groupValues[1].toIntOrNull() ?: continue
            parts += "${versionName(index, m.groupValues[2].removeSuffix(", sealed"))}: ${m.groupValues[3].trim()}"
        }
        val split = Regex("""split:\s*(yes|no)([^·\n]*)""").find(text)
        var tone = ToolCallTone.Neutral
        if (split != null) {
            if (split.groupValues[1] == "yes") {
                tone = ToolCallTone.Found
                val line = Regex("""at line (\d+)""").find(split.groupValues[2])?.groupValues?.get(1)
                parts += if (line != null) "Mismatch at line $line" else "Mismatch"
            } else {
                parts += "No mismatch"
            }
        } else {
            Regex("""proximity:\s*([0-9.]+)""").find(text)?.groupValues?.get(1)?.toFloatOrNull()?.let {
                parts += "${(it * 100).toInt()}% close"
            }
        }
        if (parts.isEmpty()) return shorten(plainWords(text)) to tone
        return parts.joinToString(" · ") to tone
    }

    private fun contractResult(text: String): String = when {
        text.startsWith("valid") -> "Valid input"
        text.startsWith("invalid") -> "Invalid · " + shorten(plainWords(text.substringAfter(':').trim()), 72)
        else -> shorten(plainWords(text))
    }

    private fun reduceResult(text: String): String {
        val values = probeValues(text)?.let { valuesText(it) }
        val sizes = Regex("""elements:\s*(\d+)\s*->\s*(\d+)""").find(text)
        val minimal = Regex("""minimal:\s*(yes|no)""").find(text)?.groupValues?.get(1) == "yes"
        val parts = buildList {
            values?.let { add("Shrank to $it") }
            sizes?.let { add("${it.groupValues[1]} → ${it.groupValues[2]} elements") }
            if (minimal) add("minimal")
        }
        return parts.joinToString(" · ").ifEmpty { shorten(plainWords(text)) }
    }

    private fun readCaseResult(text: String): String {
        val match = Regex("""case:?\s+([^·(\n]+)""").find(text)
        val title = match?.groupValues?.get(1)?.trim()
        return if (title.isNullOrEmpty()) shorten(plainWords(text)) else "Puzzle: " + shorten(title, 60)
    }

    /** Escaped JSON inside JSON (`{"probe":"{\"values\":[…]}"}`) read as plain JSON. */
    private fun unescape(text: String): String = text.replace("\\\"", "\"").replace("\\n", " ").trim()

    private fun stringField(text: String, name: String): String? = Regex(""""$name"\s*:\s*"((?:[^"\\]|\\.)*)("|$)""").find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

    private fun numberField(text: String, name: String): String? = Regex(""""$name"\s*:\s*(-?\d+)""").find(text)?.groupValues?.get(1)

    /**
     * The `values` array of a ProbeJson (one entry per parameter), as written: `[[1,1]]` → `[1,1]`. A truncated array
     * keeps what it has and ends in `…`.
     */
    private fun probeValues(text: String): String? {
        val at = Regex(""""values"\s*:\s*\[""").find(text) ?: return null
        val start = at.range.last + 1
        var depth = 1
        var i = start
        while (i < text.length && depth > 0) {
            when (text[i]) {
                '[', '{' -> depth++
                ']', '}' -> depth--
            }
            i++
        }
        return if (depth == 0) text.substring(start, i - 1) else text.substring(start).removeSuffix(ELLIPSIS) + ELLIPSIS
    }

    /** `[1,1]` → `[1, 1]`; several parameters stay comma-separated. */
    private fun valuesText(values: String): String {
        val spaced = values.replace(Regex(""",(?=\S)"""), ", ").replace(Regex("""\s*:\s*"""), ": ").replace("\"", "")
        return shorten(spaced.ifEmpty { "[]" }, 60)
    }

    private fun versionName(index: Int, label: String): String = when (label.trim()) {
        "Suspect" -> "Buggy"
        "Reference" -> "Expected"
        else -> "Option ${letter(index)}"
    }

    private fun letter(index: Int): String = if (index in 0..25) ('A' + index).toString() else (index + 1).toString()

    /**
     * A lane's label inside `lane N (…)`: one level of nested parentheses belongs to the label, so a variant named
     * `Option A (two pointers)` never leaves its outer `)` behind as a stray `Option A):`.
     */
    private const val LANE_LABEL = """(?:[^()]|\([^()]*\))+"""

    private val laneLabel = Regex("""\blane (\d+) \(($LANE_LABEL)\)""")

    /** `lane 0 (Suspect, sealed): 3, steps 18` → the lane, its label (with any `, sealed`) and its output. */
    private val laneOutput = Regex("""lane (\d+) \(($LANE_LABEL)\):\s*([^,·\n]+?)(?=,\s*steps|\s+lane \d|\s+split:|\s*·|\s*$)""")
    private val laneBare = Regex("""\blanes? (\d+)(?: (?:and|vs) (\d+))?""")

    /** The engine's vocabulary in plain words: lanes → Buggy / Expected / Option X, split → mismatch, witness → counterexample. */
    internal fun plainWords(text: String): String {
        var t = laneLabel.replace(text) { versionName(it.groupValues[1].toInt(), it.groupValues[2].substringBefore(',')) }
        t = laneBare.replace(t) { m ->
            val a = m.groupValues[1].toIntOrNull()?.let { "Option ${letter(it)}" }.orEmpty()
            val b = m.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull()?.let { " and Option ${letter(it)}" }.orEmpty()
            a + b
        }
        t = t.replace(Regex("""\blanes\b"""), "versions").replace(Regex("""\blane\b"""), "version")
        t = t.replace(Regex("""\bsplits?\b"""), "mismatch").replace(Regex("""\bwitness(es)?\b"""), "counterexample")
            .replace(Regex("""\bWitness\b"""), "Counterexample").replace(Regex("""\bprobes?\b"""), "input")
            .replace(Regex("""\bsealed\b"""), "hidden")
        return t
    }

    /** A JSON-ish preview with its braces, quotes and keys stripped down to readable `key value` words. */
    private fun fallback(text: String): String {
        if (text.isBlank() || text == "{}") return "No arguments"
        val stripped = text.trim()
            .replace(Regex("""[\{\}"]"""), "")
            .replace(Regex("""\s*:\s*"""), ": ")
            .replace(Regex(""",\s*"""), " · ")
            .trim()
        return shorten(plainWords(stripped)).ifEmpty { "No arguments" }
    }

    private fun shorten(text: String, max: Int = SUMMARY_MAX): String {
        val t = text.trim()
        return if (t.length <= max) t else t.take(max - 1).trimEnd() + ELLIPSIS
    }

    private fun humanize(id: String): String = id.split('_', '-').filter { it.isNotEmpty() }.joinToString(" ").replaceFirstChar { it.uppercase() }

    // endregion

    // region Errors

    private val retryDelay = Regex("""retry(?:Delay|[ _-]?after)?["']?\s*[:=]?\s*["']?(\d+(?:\.\d+)?)\s*s""", RegexOption.IGNORE_CASE)
    private val retryIn = Regex("""retry in (\d+(?:\.\d+)?)\s*s""", RegexOption.IGNORE_CASE)
    private val paymentRequired = Regex("""\b402\b""")

    /** Where the agents can still be seen working when the Counterproof Server cannot answer. */
    private const val DEMO_FALLBACK = "replay a Bundled Run offline, or add your own key in Settings."

    /**
     * A raw failure (Google RPC JSON, `RetryInfo` / `retryDelay`, HTTP 429, auth or network errors) as a calm headline
     * and one-line summary; the raw text stays in [FormattedErrorUi.details] for an optional `Details ▾`.
     */
    fun formatError(raw: String): FormattedErrorUi {
        val text = raw.trim()
        val lower = text.lowercase()
        // The contest demo proxy's own reasons come first: its 429 is a shared limit, not the user's provider quota.
        if ("demo_budget_exhausted" in lower || paymentRequired.containsMatchIn(text)) {
            return FormattedErrorUi(AgentErrorKind.DemoLimit, "Counterproof Server is offline", "Its shared budget is spent — $DEMO_FALLBACK", text)
        }
        if ("demo_rate_limited" in lower) {
            val seconds = retrySeconds(text)
            val wait = if (seconds != null) "retry in ${seconds}s, " else "retry shortly, "
            return FormattedErrorUi(AgentErrorKind.DemoLimit, "Counterproof Server is busy", "It is at its shared limit — $wait$DEMO_FALLBACK", text)
        }
        val rateLimited = "429" in text || "resource_exhausted" in lower || "retryinfo" in lower || "retrydelay" in lower ||
            "rate limit" in lower || "rate-limit" in lower || "quota" in lower || "too many requests" in lower
        if (rateLimited) {
            val seconds = retrySeconds(text)
            // The run halts on a 429 (AgentRunner does not retry): say so, and how to try again.
            val summary = if (seconds != null) {
                "Provider asked to wait ${seconds}s — tap Run Live to retry."
            } else {
                "Provider asked to wait — tap Run Live to retry."
            }
            return FormattedErrorUi(AgentErrorKind.RateLimit, "API rate limit reached", summary, text)
        }
        val auth = "401" in text || "403" in text || "unauthenticated" in lower || "permission_denied" in lower ||
            "api key" in lower || "api_key" in lower || "invalid key" in lower || "unauthorized" in lower
        if (auth) return FormattedErrorUi(AgentErrorKind.Auth, "Provider key rejected", "Check the API key for this provider in Settings", text)
        val network = "timeout" in lower || "timed out" in lower || "unresolved" in lower || "connect" in lower ||
            "unreachable" in lower || "network" in lower || "socket" in lower || "host" in lower
        if (network) return FormattedErrorUi(AgentErrorKind.Network, "AI request failed", "Check your network connection and try again", text)
        return FormattedErrorUi(AgentErrorKind.Generic, "AI request failed", "Check your provider key or network connection", text)
    }

    /** The wait a `RetryInfo` / `retryDelay` / `retry in Ns` asks for, rounded up to whole seconds; null when none. */
    private fun retrySeconds(text: String): Int? = (retryDelay.find(text) ?: retryIn.find(text))?.groupValues?.get(1)?.toDoubleOrNull()?.let { kotlin.math.ceil(it).toInt() }

    // endregion
}
