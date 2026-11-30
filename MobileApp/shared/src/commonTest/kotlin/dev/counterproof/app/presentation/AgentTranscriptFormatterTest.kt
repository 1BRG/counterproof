package dev.counterproof.app.presentation

import dev.counterproof.app.presentation.components.agent.AgentErrorKind
import dev.counterproof.app.presentation.components.agent.AgentTranscriptFormatter
import dev.counterproof.app.presentation.components.agent.ToolCallTone
import dev.counterproof.app.presentation.components.capsule.ProofText
import dev.counterproof.app.presentation.screens.agentrun.AgentRunPreviewData
import dev.counterproof.app.presentation.screens.agentrun.AgentTranscriptItemUi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pure presentation formatting of agent transcripts: LaTeX-free prose, tool-call summaries, friendly errors. */
class AgentTranscriptFormatterTest {
    private val f = AgentTranscriptFormatter

    // region Prose

    @Test
    fun `inline and display math lose their delimiters and become unicode`() {
        assertEquals("so m = n − 1 holds", f.formatProse("so \$m = n - 1\$ holds"))
        assertEquals("a ≠ b and i ≤ j and k ≥ 0", f.formatProse("\$a \\neq b\$ and \$i \\le j\$ and \$k \\geq 0\$"))
        assertEquals("n × m · 2 → done", f.formatProse("\$\$n \\times m \\cdot 2 \\to\$\$ done"))
        assertEquals("x ≤ y", f.formatProse("\\(x \\leq y\\)"))
        assertEquals("count is n²", f.formatProse("count is \$n^2\$"))
        assertEquals("size of left", f.formatProse("size of \$\\text{left}\$"))
    }

    @Test
    fun `prose keeps money, hyphens and code alone and drops bold markers`() {
        assertEquals("costs \$5 and \$10 today", f.formatProse("costs \$5 and \$10 today"))
        assertEquals("a well-known off-by-one in a[i - 1]", f.formatProse("a well-known off-by-one in a[i - 1]"))
        assertEquals("Equal neighbours extend the run.", f.formatProse("**Equal neighbours** extend the run."))
        assertEquals("plain text", f.formatProse("  plain   text "))
    }

    /**
     * Guard for the real-Android crash: ART compiles `Regex` with ICU, which throws `PatternSyntaxException` on a bare
     * literal `}` (the JVM accepts it, so only a device caught it). Touching the formatter object initialises every
     * cached pattern; each input below then drives the brace-, bracket- and LaTeX-command patterns through a match.
     */
    @Test
    fun `latex commands and every formatter regex run without a pattern syntax error`() {
        assertEquals("size of left", f.formatProse("size of \$\\text{left}\$"))
        assertEquals("a ≤ b", f.formatProse("\$\\mathrm{a} \\leq \\mathbf{b}\$"))
        assertEquals("f(n) = n", f.formatProse("\\[\\operatorname{f}(n) = \\mathit{n}\\]"))
        assertEquals("set a, b", f.formatProse("set \$\\{a, b\\}\$"))
        assertEquals("x{y}", f.formatProse("x{y}"))
        assertEquals("No arguments", f.formatToolCall("mystery_tool", "{}", null).argsSummary)
        val fallback = f.formatToolCall("mystery_tool", """{"alpha":"{beta}","gamma":[1,2]}""", """{"ok":"[}"}""")
        assertFalse(fallback.argsSummary.contains('{') || fallback.argsSummary.contains('}'), fallback.argsSummary)
        assertTrue(f.formatError("""{"error":{"code":429,"details":[{"retryDelay":"7s"}]}}""").headline.isNotEmpty())
    }

    // endregion

    // region Tool calls

    @Test
    fun `every koog tool has a human title`() {
        val titles = mapOf(
            "apply_brush" to "Applied Preset", "run_probe" to "Ran Input", "read_case" to "Read Puzzle",
            "check_contract" to "Checked Rules", "reduce_witness" to "Shrank Input", "submit_witness" to "Submitted Counterexample",
            "seek_step" to "Inspected Step", "inspect_value" to "Inspected Value", "slice" to "Computed Root Cause",
            "first_divergence" to "Found First Mismatch", "fork" to "Tested What-If", "submit_report" to "Submitted Report",
            "compile_kite" to "Compiled Option", "submit_variant" to "Submitted Option",
        )
        for ((tool, title) in titles) assertEquals(title, f.toolTitle(tool), tool)
        assertEquals("My new tool", f.toolTitle("my_new_tool"))
    }

    @Test
    fun `a split run_probe reads as buggy versus expected with the mismatch`() {
        val call = f.formatToolCall(
            "run_probe",
            """{"probe":"{\"values\":[[4,4,4,1]]}"}""",
            "valid: yes lane 0 (Suspect): 3, steps 18, fuel 18 lane 1 (Reference): 1, steps 19, fuel 19 split: yes, lanes 0 vs 1 disagree proximity: 1.00",
        )
        assertEquals("Ran Input", call.title)
        assertEquals("[4, 4, 4, 1]", call.argsSummary)
        assertEquals("Buggy: 3 · Expected: 1 · Mismatch", call.resultSummary)
        assertEquals(ToolCallTone.Found, call.tone)
    }

    @Test
    fun `an agreeing run_probe and a state split at a line`() {
        val agree = f.formatToolCall("run_probe", """{"probe":"{\"values\":[[1,2,3]]}"}""", "valid: yes · lane 0 (Suspect): 3 · split: no, the lanes agree · proximity: 0.33")
        assertEquals("Buggy: 3 · No mismatch", agree.resultSummary)
        assertEquals(ToolCallTone.Neutral, agree.tone)

        val state = f.formatToolCall("run_probe", "{}", "valid: yes lane 0 (Suspect): true, steps 9 lane 1 (Reference): false, steps 9 split: yes, lanes 0 and 1 reach different states at line 12")
        assertEquals("Buggy: true · Expected: false · Mismatch at line 12", state.resultSummary)
    }

    /** A variant label with its own parentheses used to leave the outer `)` behind: `valid: yes Option A): 3, …`. */
    @Test
    fun `a lane label with nested parentheses leaves no stray closing parenthesis`() {
        val call = f.formatToolCall(
            "run_probe",
            "{}",
            "valid: yes\nlane 0 (Option A (two pointers)): 3, steps 18, fuel 18\nlane 1 (Reference, sealed): 1, steps 19, fuel 19",
        )
        assertEquals("Option A: 3 · Expected: 1", call.resultSummary)
        assertFalse(")" in assertNotNull(call.resultSummary), call.resultSummary)
        assertEquals("Option A returned 3", f.plainWords("lane 0 (Option A (two pointers)) returned 3"))
    }

    @Test
    fun `a truncated preview never breaks or dumps raw json`() {
        val call = f.formatToolCall(
            "run_probe",
            """{"probe":"{\"values\":[[7,3,3,9,4,4,8,1,6,2,2,5,9,1,0,4,4,3,8,8,1,2,3,…""",
            "valid: yes lane 0 (Suspect): 9, steps 120, fuel 120 lane 1 (Reference): 8, steps 118, fuel 118 split: yes, lanes 0 vs…",
        )
        assertTrue(call.argsSummary.endsWith("…"), call.argsSummary)
        assertFalse(call.argsSummary.contains("{"), call.argsSummary)
        assertEquals("Buggy: 9 · Expected: 8 · Mismatch", call.resultSummary)
        // The raw previews stay untouched for the Raw ▾ disclosure.
        assertTrue(call.rawArgs.startsWith("{\"probe\""))
    }

    @Test
    fun `brush, contract, reduction, case and submissions summarise cleanly`() {
        val brush = f.formatToolCall("apply_brush", """{"param":"p1","brush":"connected","size":4,"seed":42}""", """{"values":[[4,4,4,1]]}""")
        assertEquals("Connected · n = 4", brush.argsSummary)
        assertEquals("Input [4, 4, 4, 1]", brush.resultSummary)

        assertEquals("Valid input", f.formatToolCall("check_contract", "{}", "valid").resultSummary)
        assertEquals(
            "Invalid · contract line 3: hi must be at least lo",
            f.formatToolCall("check_contract", "{}", "invalid: contract line 3: hi must be at least lo").resultSummary,
        )
        assertEquals(
            "Shrank to [0, 0] · 2 → 2 elements · minimal",
            f.formatToolCall("reduce_witness", "{}", "reduced: {\"values\":[[0,0]]} · elements: 2 -> 2 · minimal: yes").resultSummary,
        )
        assertEquals("Puzzle: Merge intervals", f.formatToolCall("read_case", "{}", "case: Merge intervals (ARBITRATE) · signature: fun solve()").resultSummary)
        assertEquals("No arguments", f.formatToolCall("read_case", "{}", "x").argsSummary)

        val accepted = f.formatToolCall("submit_witness", """{"probe":"{\"values\":[[0,0]]}"}""", "ACCEPTED")
        assertEquals("Accepted", accepted.resultSummary)
        assertEquals(ToolCallTone.Found, accepted.tone)
        assertEquals("Accepted as Option A", f.formatToolCall("submit_variant", """{"label":"Sort + merge"}""", "ACCEPTED as lane 0").resultSummary)
        assertEquals("Sort + merge", f.formatToolCall("submit_variant", """{"label":"Sort + merge"}""", null).argsSummary)

        val rejected = f.formatToolCall("submit_witness", "{}", "REJECTED: the lanes agree on this probe (3)")
        assertEquals(ToolCallTone.Rejected, rejected.tone)
        assertEquals("Rejected · the versions agree on this input (3)", rejected.resultSummary)
        assertNull(f.formatToolCall("run_probe", "{}", null).resultSummary)
    }

    @Test
    fun `every preview tool call formats without raw braces`() {
        for (state in listOf(AgentRunPreviewData.verifiedReplay, AgentRunPreviewData.detectiveReport, AgentRunPreviewData.foundryRun)) {
            for (item in state.transcript) {
                if (item !is AgentTranscriptItemUi.ToolCall) continue
                val call = f.formatToolCall(item.tool, item.argsPreview, item.resultPreview)
                assertFalse(call.argsSummary.contains("{") || call.argsSummary.contains("\""), "${item.tool}: ${call.argsSummary}")
                assertFalse(call.resultSummary.orEmpty().contains("{\""), "${item.tool}: ${call.resultSummary}")
                assertFalse(call.resultSummary.orEmpty().contains("lane"), "${item.tool}: ${call.resultSummary}")
            }
        }
    }

    // endregion

    // region Errors

    @Test
    fun `a google rpc 429 dump becomes a calm rate-limit notice`() {
        val error = f.formatError(AgentRunPreviewData.RATE_LIMIT_JSON)
        assertEquals(AgentErrorKind.RateLimit, error.kind)
        assertEquals("API rate limit reached", error.headline)
        assertEquals("Provider asked to wait 10s — tap Run Live to retry.", error.summary)
        assertEquals(AgentRunPreviewData.RATE_LIMIT_JSON, error.details)

        val retryIn = f.formatError("HTTP 429 Too Many Requests: Please retry in 9.2s.")
        assertEquals("Provider asked to wait 10s — tap Run Live to retry.", retryIn.summary)
        assertEquals("Provider asked to wait — tap Run Live to retry.", f.formatError("RESOURCE_EXHAUSTED: quota").summary)
    }

    @Test
    fun `the contest demo proxy's budget and rate limits point to bundled runs or an own key`() {
        // The exact bodies `contest-proxy/worker.js` returns, as Koog surfaces them after the status line.
        val budget = "Error from GoogleAI API: 402 Payment Required: " +
            """{"error":{"code":402,"message":"DEMO_BUDGET_EXHAUSTED: the shared contest demo is offline. Add your own Gemini key in Settings.",""" +
            """"status":"FAILED_PRECONDITION","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"DEMO_BUDGET_EXHAUSTED","domain":"counterproof.dev"}]}}"""
        val exhausted = f.formatError(budget)
        assertEquals(AgentErrorKind.DemoLimit, exhausted.kind)
        assertEquals("Counterproof Server is offline", exhausted.headline)
        assertTrue("Bundled Run" in exhausted.summary && "Settings" in exhausted.summary, exhausted.summary)
        assertEquals(budget, exhausted.details)
        // A bare 402 (no reason) still reads as the demo's budget.
        assertEquals(AgentErrorKind.DemoLimit, f.formatError("HTTP 402 Payment Required").kind)

        val busy = "Error from GoogleAI API: 429 Too Many Requests: " +
            """{"error":{"code":429,"message":"DEMO_RATE_LIMITED: the shared contest demo is busy. Retry in 30s.","status":"RESOURCE_EXHAUSTED",""" +
            """"details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"DEMO_RATE_LIMITED","domain":"counterproof.dev"},""" +
            """{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"30s"}]}}"""
        val limited = f.formatError(busy)
        assertEquals(AgentErrorKind.DemoLimit, limited.kind)
        assertEquals("Counterproof Server is busy", limited.headline)
        assertEquals("It is at its shared limit — retry in 30s, replay a Bundled Run offline, or add your own key in Settings.", limited.summary)

        // A provider's own 429 is still a plain rate limit, and a number that merely contains 402 is not a demo limit.
        assertEquals(AgentErrorKind.RateLimit, f.formatError("""{"error":{"code":429,"status":"RESOURCE_EXHAUSTED"}}""").kind)
        assertEquals(AgentErrorKind.Generic, f.formatError("Lane 14020 failed").kind)
    }

    @Test
    fun `auth, network and unknown failures read as plain advice`() {
        assertEquals(AgentErrorKind.Auth, f.formatError("""{"error":{"code":401,"status":"UNAUTHENTICATED"}}""").kind)
        val network = f.formatError("java.net.UnknownHostException: Unable to resolve host")
        assertEquals(AgentErrorKind.Network, network.kind)
        assertEquals("AI request failed", network.headline)
        val generic = f.formatError("Something odd happened")
        assertEquals(AgentErrorKind.Generic, generic.kind)
        assertEquals("Check your provider key or network connection", generic.summary)
    }

    // endregion

    // region ProofText

    @Test
    fun `engine wording on proof cards is rewritten in presentation`() {
        assertEquals("Mismatch: version 2 steps expected 19, got 21", ProofText.clean("Mismatch: lane 1 steps expected 19, got 21"))
        assertEquals("Counterexample [0, 0]: Buggy 2 · Expected 1", ProofText.clean("Witness [0, 0]: Suspect 2 · Reference 1"))
        assertEquals("The proof card is damaged (checksum mismatch).", ProofText.clean("The capsule is damaged (checksum mismatch)."))
        assertEquals("8 code versions; at most 7", ProofText.clean("8 lanes; at most 7"))
        assertEquals("Saved on Android", ProofText.clean("Sealed on Android"))
    }

    // endregion
}
