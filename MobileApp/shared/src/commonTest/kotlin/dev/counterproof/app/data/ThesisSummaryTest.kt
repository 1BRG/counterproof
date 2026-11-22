package dev.counterproof.app.data

import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.ThesisCaseFacts
import dev.counterproof.app.data.telemetry.ThesisSummary
import dev.counterproof.app.data.telemetry.putProbe
import dev.counterproof.app.domain.model.TelemetryRecord
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.fixtures.ImportFixtures.record
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The six thesis CSVs (blueprint Section 5.4) from own and imported rows of three participants on Android and desktop:
 * Bench sessions, probers, live and replayed agents, Arbitrate rulings (with a wrong majority) and reductions.
 */
class ThesisSummaryTest {
    private fun ints(vararg v: Int) = Probe(listOf(ProbeValue.IntArrV(v.toList())))

    private val alice = "alice" // imported from an Android export
    private val bob = "bob" // this desktop's own rows
    private val carol = "carol" // imported from another desktop

    private val records: List<TelemetryRecord> = listOf(
        // alice, Android: a Refute session found and reduced, then two Arbitrate rulings and a guard strike.
        record(1, alice, TelemetryEvents.CASE_OPENED, case = "longest-run", file = "alice.jsonl", platform = "android") {
            put("claim", "REFUTE")
            put("family", "duplicates")
        },
        record(2, alice, TelemetryEvents.PROBE_COMMITTED, case = "longest-run", session = "s1", file = "alice.jsonl", platform = "android") { put("valid", true) },
        record(3, alice, TelemetryEvents.PROBE_COMMITTED, case = "longest-run", session = "s1", file = "alice.jsonl", platform = "android") { put("valid", false) },
        record(4, alice, TelemetryEvents.PROBE_COMMITTED, case = "longest-run", session = "s1", file = "alice.jsonl", platform = "android") { put("valid", true) },
        record(5, alice, TelemetryEvents.WITNESS_FOUND, case = "longest-run", session = "s1", file = "alice.jsonl", platform = "android") {
            putProbe("probe", ints(0, 0, 1))
            put("splitKind", "OUTPUT")
            put("probesTotal", 3)
            put("probesValid", 2)
            put("elapsedMs", 4120)
        },
        record(6, alice, TelemetryEvents.REDUCE_COMPLETED, case = "longest-run", session = "s1", file = "alice.jsonl", platform = "android") {
            put("fromElements", 3)
            put("toElements", 2)
            put("evaluations", 14)
            put("minimal", true)
        },
        record(7, alice, TelemetryEvents.SESSION_CONCLUDED, case = "longest-run", session = "s1", file = "alice.jsonl", platform = "android") {
            put("outcome", "WITNESS")
            put("efficiency", 80)
        },
        record(8, alice, TelemetryEvents.RULING_DECIDED, case = "merge-intervals", session = "r1", file = "alice.jsonl", platform = "android") {
            ruling(1, "touching, \"end\"", "0,1,2|3", "BLOCK", chosen = 0, majority = 0, matched = true, thinkMs = 3100)
        },
        record(9, alice, TelemetryEvents.RULING_DECIDED, case = "merge-intervals", session = "r1", file = "alice.jsonl", platform = "android") {
            ruling(2, "nested", "0,1|4,5,6", "BLOCK", chosen = 0, majority = 1, matched = true, thinkMs = 2500)
        },
        record(10, alice, TelemetryEvents.GUARD_VIOLATION, case = "merge-intervals", session = "r1", file = "alice.jsonl", platform = "android") { put("lane", 2) },

        // bob, this desktop: an abandoned session, two probers, a live and a replayed Adversary, a Detective, and rulings
        // on a case that is not installed here (no local truth).
        record(1, bob, TelemetryEvents.CASE_OPENED, case = "coins-greedy") {
            put("claim", "REFUTE")
            put("family", "greedy")
        },
        record(2, bob, TelemetryEvents.PROBE_COMMITTED, case = "coins-greedy", session = "s2") { put("valid", true) },
        record(3, bob, TelemetryEvents.PROBE_COMMITTED, case = "coins-greedy", session = "s2") { put("valid", false) },
        record(4, bob, TelemetryEvents.SESSION_CONCLUDED, case = "coins-greedy", session = "s2") {
            put("outcome", "ABANDONED")
            put("efficiency", JsonNull)
        },
        record(5, bob, TelemetryEvents.PROBER_SESSION, case = "longest-run") {
            put("prober", "gradient")
            put("probes", 7)
            put("found", true)
        },
        record(6, bob, TelemetryEvents.PROBER_SESSION, case = "longest-run") {
            put("prober", "scatter")
            put("probes", 40)
            put("found", false)
        },
        record(7, bob, TelemetryEvents.AGENT_TOOL, case = "longest-run") { put("tool", "run_probe") },
        record(8, bob, TelemetryEvents.AGENT_TOOL, case = "longest-run") { put("tool", "run_probe") },
        record(9, bob, TelemetryEvents.AGENT_TOOL, case = "longest-run") { put("tool", "submit_witness") },
        record(10, bob, TelemetryEvents.AGENT_RUN, case = "longest-run") { agentRun("adversary", "anthropic", "claude-sonnet-5-5", replay = false, "WITNESS") },
        record(11, bob, TelemetryEvents.AGENT_RUN, case = "longest-run") { agentRun("adversary", "anthropic", "claude-sonnet-5-5", replay = true, "WITNESS") },
        record(12, bob, TelemetryEvents.AGENT_RUN, case = "longest-run") { agentRun("detective", "openai", "gpt-x, mini", replay = false, "REPORT") },
        record(13, bob, TelemetryEvents.RULING_DECIDED, case = "imp-remote", session = "r2") { ruling(1, "k1", "0,2|1", "BLOCK", chosen = 0, majority = 0, matched = true, thinkMs = 900) },
        record(14, bob, TelemetryEvents.RULING_DECIDED, case = "imp-remote", session = "r2") { ruling(2, "k2", "0|2,3", "BLOCK", chosen = 0, majority = 1, matched = true, thinkMs = 1200) },
        record(15, bob, TelemetryEvents.RULING_DECIDED, case = "imp-remote", session = "r2") { ruling(3, "k3", "0|3", "BOTH", chosen = null, majority = 0, matched = null, thinkMs = 700) },

        // carol, another desktop: no case.opened (family from alice's, then from the local case).
        record(1, carol, TelemetryEvents.WITNESS_FOUND, case = "longest-run", session = "s3", file = "carol.jsonl", platform = "desktop-jvm") {
            putProbe("probe", ints(5, 5))
            put("probesTotal", 6)
            put("probesValid", 6)
            put("elapsedMs", 15000)
        },
        record(2, carol, TelemetryEvents.SESSION_CONCLUDED, case = "longest-run", session = "s3", file = "carol.jsonl", platform = "desktop-jvm") {
            put("outcome", "WITNESS")
            put("efficiency", 55)
        },
        record(3, carol, TelemetryEvents.SESSION_CONCLUDED, case = "knapsack-density", session = "s4", file = "carol.jsonl", platform = "desktop-jvm") { put("outcome", "BUDGET") },
    )

    private fun kotlinx.serialization.json.JsonObjectBuilder.ruling(index: Int, classKey: String, partition: String, decision: String, chosen: Int?, majority: Int, matched: Boolean?, thinkMs: Long) {
        put("questionIndex", index)
        put("classKey", classKey)
        put("partition", partition)
        put("decision", decision)
        put("chosenBlock", chosen)
        put("majorityBlock", majority)
        put("agreedWithMajority", decision == "BLOCK" && chosen == majority)
        put("matchedTruth", matched)
        put("thinkMs", thinkMs)
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.agentRun(agent: String, provider: String, model: String, replay: Boolean, outcome: String) {
        put("agent", agent)
        put("provider", provider)
        put("model", model)
        put("replay", replay)
        put("llmCalls", if (agent == "adversary") 4 else 2)
        put("toolCalls", if (agent == "adversary") 3 else 5)
        put("inputTokens", 1200)
        put("outputTokens", 300)
        put("outcome", outcome)
        put("durationMs", 9000)
    }

    /** merge-intervals is installed here with its truth (lanes 0 and 1 correct); imp-remote is not. */
    private val facts = mapOf(
        "merge-intervals" to ThesisCaseFacts("ARBITRATE", "spec-ambiguity", (0..6).associateWith { it <= 1 }),
        "knapsack-density" to ThesisCaseFacts("REFUTE", "greedy"),
        "longest-run" to ThesisCaseFacts("REFUTE", "duplicates"),
    )

    // Shuffled: the summary orders rows itself.
    private val bundle = ThesisSummary.summarize(records.reversed(), facts, localPlatform = "desktop-jvm")

    @Test
    fun `sessions carry each participant's platform and the session's witness, counts and reduction`() {
        assertEquals(
            """
            participant,platform,case,claim,family,outcome,probesTotal,probesValid,elapsedMs,efficiency,witnessElements,minimalElements
            alice,android,longest-run,REFUTE,duplicates,WITNESS,3,2,4120,80,3,2
            bob,desktop-jvm,coins-greedy,REFUTE,greedy,ABANDONED,2,1,,,,
            carol,desktop-jvm,longest-run,REFUTE,duplicates,WITNESS,6,6,15000,55,2,
            carol,desktop-jvm,knapsack-density,REFUTE,greedy,BUDGET,0,0,,,,

            """.trimIndent(),
            bundle.files.getValue(ThesisSummary.SESSIONS),
        )
    }

    @Test
    fun `falsification by family sets humans, probers and live agents side by side`() {
        assertEquals(
            """
            family,actor,attempts,found,successRate,medianProbes
            duplicates,human,2,2,1,4.5
            duplicates,gradient,1,1,1,7
            duplicates,scatter,1,0,0,
            duplicates,adversary:claude-sonnet-5-5,1,1,1,2
            greedy,human,2,0,0,

            """.trimIndent(),
            bundle.files.getValue(ThesisSummary.FALSIFICATION),
            "the replayed Adversary run is not an attempt; its probes are the run_probe calls, not toolCalls",
        )
    }

    @Test
    fun `rulings are escaped per RFC 4180`() {
        assertEquals(
            listOf(
                "participant,case,questionIndex,classKey,decision,agreedWithMajority,matchedTruth,thinkMs",
                "alice,merge-intervals,1,\"touching, \"\"end\"\"\",BLOCK,true,true,3100",
                "alice,merge-intervals,2,nested,BLOCK,false,true,2500",
                "bob,imp-remote,1,k1,BLOCK,true,true,900",
                "bob,imp-remote,2,k2,BLOCK,false,true,1200",
                "bob,imp-remote,3,k3,BOTH,false,,700",
            ).joinToString("\n", postfix = "\n"),
            bundle.files.getValue(ThesisSummary.RULINGS),
        )
    }

    @Test
    fun `consensus quality compares the majority with the human, with and without local truth`() {
        // merge-intervals (local truth: lanes 0, 1): ruling 1's majority {0,1,2} holds both correct lanes (right); ruling
        // 2's majority {4,5,6} holds none (wrong). Struck wrong lanes: 3, then 4, 5, 6, plus the guard's lane 2 = 5.
        // imp-remote (no truth here): ruling 1 agreed and matched (majority right), ruling 2 matched against the majority
        // (majority wrong), BOTH is unknown. Struck by matching rulings: {1} and {2, 3} = 3.
        assertEquals(
            """
            case,questionsAsked,majorityCorrectRate,humanCorrectRate,lanesStruckCorrectly
            imp-remote,3,0.5,1,3
            merge-intervals,2,0.5,1,5

            """.trimIndent(),
            bundle.files.getValue(ThesisSummary.CONSENSUS),
        )
    }

    @Test
    fun `agents and reductions list every run and every reduction`() {
        assertEquals(
            """
            agent,provider,model,case,replay,outcome,llmCalls,toolCalls,inputTokens,outputTokens,durationMs
            adversary,anthropic,claude-sonnet-5-5,longest-run,false,WITNESS,4,3,1200,300,9000
            adversary,anthropic,claude-sonnet-5-5,longest-run,true,WITNESS,4,3,1200,300,9000
            detective,openai,"gpt-x, mini",longest-run,false,REPORT,2,5,1200,300,9000

            """.trimIndent(),
            bundle.files.getValue(ThesisSummary.AGENTS),
        )
        assertEquals(
            """
            case,fromElements,toElements,evaluations,minimal
            longest-run,3,2,14,true

            """.trimIndent(),
            bundle.files.getValue(ThesisSummary.REDUCTION),
        )
    }

    @Test
    fun `the bundle lists six files in order with row counts and own versus imported events`() {
        assertEquals(ThesisSummary.FILES, bundle.files.keys.toList())
        assertEquals(listOf(4, 5, 5, 2, 3, 1), ThesisSummary.FILES.map { bundle.rowCounts.getValue(it) })
        assertEquals(15, bundle.ownEvents)
        assertEquals(13, bundle.importedEvents)
        for (text in bundle.files.values) {
            assertFalse(text.contains('\r'), "LF line endings")
            assertFalse(text.contains("NaN") || text.contains("Infinity"))
            assertTrue(text.endsWith("\n"))
        }
    }

    @Test
    fun `an empty database writes headers only`() {
        val empty = ThesisSummary.summarize(emptyList(), emptyMap(), "desktop-jvm")
        for (name in ThesisSummary.FILES) {
            assertEquals(ThesisSummary.HEADERS.getValue(name).joinToString(",") + "\n", empty.files.getValue(name))
            assertEquals(0, empty.rowCounts.getValue(name))
        }
        assertEquals(0, empty.ownEvents + empty.importedEvents)
    }

    @Test
    fun `numbers and fields are formatted deterministically`() {
        assertEquals("0.6667", ThesisSummary.rate(2, 3))
        assertEquals("", ThesisSummary.rate(0, 0))
        assertEquals("1", ThesisSummary.formatDecimal(1.0))
        assertEquals("0", ThesisSummary.formatDecimal(0.0))
        assertEquals("-0.25", ThesisSummary.formatDecimal(-0.25))
        assertEquals("", ThesisSummary.formatDecimal(Double.NaN))
        assertEquals("", ThesisSummary.formatDecimal(Double.POSITIVE_INFINITY))
        assertEquals("3", ThesisSummary.median(listOf(5, 1, 3)))
        assertEquals("2.5", ThesisSummary.median(listOf(4, 1, 3, 2)))
        assertEquals("", ThesisSummary.median(emptyList()))
        assertEquals("\"a\nb\"", ThesisSummary.csvField("a\nb"))
        assertEquals("\"a\rb\"", ThesisSummary.csvField("a\rb"))
        assertEquals("plain", ThesisSummary.csvField("plain"))
        assertEquals(listOf(listOf(0, 1), listOf(2)), ThesisSummary.parsePartition("0,1|2"))
        assertEquals(emptyList(), ThesisSummary.parsePartition("0,x|2"))
    }

    // ── Audit of Epic 12 ──────────────────────────────────────────────────────

    /**
     * Audit of Epic 12: an agent run that was cancelled (or failed before any turn was stored) logs its `agent.tool`
     * calls but no `agent.run`. Before the fix those calls were counted as the next live Adversary run's probes.
     */
    @Test
    fun `a run's probes are its own tool calls, never those of a cancelled run before it`() {
        val rows = listOf(
            record(1, "dan", TelemetryEvents.CASE_OPENED, case = "longest-run") {
                put("claim", "REFUTE")
                put("family", "duplicates")
            },
            record(2, "dan", TelemetryEvents.AGENT_TOOL, case = "longest-run", session = "run-a") { put("tool", "run_probe") },
            record(3, "dan", TelemetryEvents.AGENT_TOOL, case = "longest-run", session = "run-a") { put("tool", "run_probe") },
            record(4, "dan", TelemetryEvents.AGENT_TOOL, case = "longest-run", session = "run-a") { put("tool", "run_probe") },
            record(5, "dan", TelemetryEvents.AGENT_TOOL, case = "longest-run", session = "run-b") { put("tool", "run_probe") },
            record(6, "dan", TelemetryEvents.AGENT_TOOL, case = "longest-run", session = "run-b") { put("tool", "submit_witness") },
            record(7, "dan", TelemetryEvents.AGENT_RUN, case = "longest-run", session = "run-b") { agentRun("adversary", "anthropic", "m", replay = false, "WITNESS") },
        )
        assertEquals(
            "family,actor,attempts,found,successRate,medianProbes\nduplicates,adversary:m,1,1,1,1\n",
            ThesisSummary.summarize(rows, emptyMap(), "desktop-jvm").files.getValue(ThesisSummary.FALSIFICATION),
        )
    }

    /**
     * Audit of Epic 12: a NEITHER ruling with an expected output strikes only the blocks whose output differs from it.
     * Before `ruling.decided` carried `struckLanes`, the summary counted the whole class as struck. Rows exported before
     * the field existed keep the old reading.
     */
    @Test
    fun `lanes struck correctly count only the lanes a ruling struck`() {
        fun neither(seq: Long, case: String, partition: String, struck: List<Int>?) = record(seq, "erin", TelemetryEvents.RULING_DECIDED, case = case, session = "r$seq") {
            ruling(1, "k", partition, "NEITHER", chosen = null, majority = 1, matched = true, thinkMs = 100)
            if (struck != null) put("struckLanes", kotlinx.serialization.json.JsonArray(struck.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }
        val rows = listOf(
            // No local truth: lanes struck by a ruling that matched the truth count; the expected output kept lanes 1, 2.
            neither(1, "imp-x", "0|1,2", struck = listOf(0)),
            // An older export without struckLanes: NEITHER still reads as the whole class.
            neither(2, "legacy", "0|1", struck = null),
            // Local truth: lane 2 is wrong but the expected output kept it, so only lane 0 was struck correctly.
            neither(3, "local", "0|1,2", struck = listOf(0)),
        )
        val facts = mapOf("local" to ThesisCaseFacts("ARBITRATE", "spec-ambiguity", mapOf(0 to false, 1 to true, 2 to false)))
        assertEquals(
            """
            case,questionsAsked,majorityCorrectRate,humanCorrectRate,lanesStruckCorrectly
            imp-x,1,,1,1
            legacy,1,,1,2
            local,1,1,1,1

            """.trimIndent(),
            ThesisSummary.summarize(rows, facts, "desktop-jvm").files.getValue(ThesisSummary.CONSENSUS),
        )
    }

    /**
     * Audit of Epic 12: a completed arbitration now logs `session.concluded`, so it is a row of `sessions.csv`; it rules
     * rather than falsifies, so it is never a human attempt in `falsification_by_family.csv`.
     */
    @Test
    fun `an arbitration session is a session but not a falsification attempt`() {
        val rows = listOf(
            record(1, "fay", TelemetryEvents.RULING_DECIDED, case = "merge-intervals", session = "a1") {
                ruling(1, "k", "0,1,2|3", "BLOCK", chosen = 0, majority = 0, matched = true, thinkMs = 100)
            },
            record(2, "fay", TelemetryEvents.SESSION_CONCLUDED, case = "merge-intervals", session = "a1") { put("outcome", "WITNESS") },
            // Another participant's arbitration of a case nobody opened on the Bench and with no ruling logged (all
            // lanes struck by a guard): its claim comes from the local case.
            record(1, "gus", TelemetryEvents.SESSION_CONCLUDED, case = "merge-intervals", session = "a2") { put("outcome", "WITNESS") },
        )
        val out = ThesisSummary.summarize(rows, facts, "desktop-jvm")
        assertEquals(2, out.rowCounts.getValue(ThesisSummary.SESSIONS))
        assertTrue(out.files.getValue(ThesisSummary.SESSIONS).contains("fay,desktop-jvm,merge-intervals,ARBITRATE,spec-ambiguity,WITNESS,0,0,,,,\n"))
        assertEquals(0, out.rowCounts.getValue(ThesisSummary.FALSIFICATION), out.files.getValue(ThesisSummary.FALSIFICATION))
    }
}
