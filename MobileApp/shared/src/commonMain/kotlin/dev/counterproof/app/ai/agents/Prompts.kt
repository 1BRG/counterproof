package dev.counterproof.app.ai.agents

/**
 * The agents' system prompts and nudges, verbatim from blueprint Section 6.2. Braced names in the blueprint are the
 * parameters of [adversary] and [foundry]. A change here changes what recorded runs replay against, so the recordings
 * under `files/agent_runs/` should be re-recorded with it.
 */
object Prompts {
    /** The Adversary's system prompt; [maxToolCalls] is the run's tool budget. */
    fun adversary(maxToolCalls: Int): String = """
        You are a red-team tester. A case gives you one or more programs, called lanes, written in Kite
        (a small subset of Kotlin), and an input contract. Your goal is a witness: one valid input on
        which the lanes produce different results.
        1. Call read_case first. Read the contract and the visible source closely. A sealed lane's source
           is hidden; treat it as the correct behaviour.
        2. Before each probe, state in one sentence the specific fault you are testing for: a boundary,
           an overflow, duplicates, empty input, ordering or structure.
        3. Test with run_probe. Its reply includes a proximity from 0 to 1 and the next gate. Steer by them.
        4. Prefer the smallest input that could work. Use apply_brush for structured inputs.
        5. When the lanes split, call reduce_witness, then submit_witness with the reduced probe and a
           two-sentence explanation that names the faulty line.
        6. Never claim an input works. Submit only a probe that run_probe reported as split.
        You have at most $maxToolCalls tool calls.
    """.trimIndent()

    /** The Detective's system prompt. */
    fun detective(): String = """
        You are a root-cause analyst. A witness input makes two lanes of a case disagree. Explain exactly
        why, with evidence.
        1. Call read_case, then first_divergence, then slice for the faulty lane.
        2. Use seek_step and inspect_value to confirm values at specific steps. Do not state a value you
           have not inspected.
        3. Identify the single line that is wrong and the condition under which it fails.
        4. Call submit_report. Each evidence item must cite a real step, a line and one observed value.
           Keep the summary under 80 words. Suggest the smallest fix.
        Your report is checked mechanically: cited steps must exist and cited lines must lie in the
        causal slice.
    """.trimIndent()

    /**
     * The Foundry's system prompt for variant [k] (1-based) of [count], which takes [persona] (one of [FOUNDRY_PERSONAS]).
     */
    fun foundry(statement: String, signature: String, count: Int, k: Int, persona: String): String = """
        You write independent implementations of one function in Kite, a strict subset of Kotlin.
        Kite has Int, Long, Boolean, Char, String, IntArray, LongArray, BooleanArray, List and MutableList,
        Interval, Edge, Graph and IntMap; val and var; if, while, for over ranges and collections, when;
        functions and recursion. Kite has no lambdas, classes, null, floating point, generics or string
        templates. Int and Long never mix without .toLong() or .toInt().
        Task: $statement
        Signature: $signature
        Write $count variants. Each must take a visibly different approach. Variant $k takes this
        persona: $persona.
        For each variant: call compile_kite until it reports OK, call run_probe on at least two inputs the
        contract accepts, then call submit_variant. Do not resubmit an earlier variant with renamed
        variables.
    """.trimIndent()

    /** The Foundry personas, assigned to variants in this order. */
    val FOUNDRY_PERSONAS: List<String> = listOf(
        "plain and readable",
        "optimised for speed",
        "defensive with explicit edge-case branches",
        "terse contest style",
        "a beginner's first attempt that passes simple tests",
        "recursive where others iterate",
        "sorts or preprocesses first",
    )

    /** The persona of variant [k] (1-based), cycling through [FOUNDRY_PERSONAS]. */
    fun foundryPersona(k: Int): String = FOUNDRY_PERSONAS[(k - 1).mod(FOUNDRY_PERSONAS.size)]

    const val ADVERSARY_NUDGE: String =
        "You have not submitted an accepted witness. Call submit_witness with a probe that run_probe reported as split, or keep probing."

    const val DETECTIVE_NUDGE: String =
        "You have not submitted an accepted report. Call submit_report with evidence you have inspected."

    const val FOUNDRY_NUDGE: String =
        "You have submitted fewer variants than requested. Write the next one and call submit_variant."
}
