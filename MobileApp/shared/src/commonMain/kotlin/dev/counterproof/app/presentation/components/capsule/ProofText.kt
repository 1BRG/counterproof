package dev.counterproof.app.presentation.components.capsule

/**
 * Presentation-only clean-up of the frozen engine sentences shown on a proof card (`CapsuleVerifier.describe`,
 * `CapsuleCodec.describe`, a proof's note): the engine's internal vocabulary is rewritten into the app's plain words
 * without touching `engine/`.
 *
 * `lane 1` → `version 2` (1-based), `lanes` → `code versions`, `lane` → `code version`, `Witness` → `Counterexample`,
 * `Suspect` → `Buggy`, `Reference` → `Expected`, `sealed` → `saved`, `seal` → `proof`, `capsule` → `proof card`.
 */
object ProofText {
    private val laneNumber = Regex("""\b[Ll]ane (\d+)""")
    private val replacements: List<Pair<Regex, String>> = listOf(
        Regex("""\bLanes\b""") to "Code versions",
        Regex("""\blanes\b""") to "code versions",
        Regex("""\bLane\b""") to "Code version",
        Regex("""\blane\b""") to "code version",
        Regex("""\bWitnesses\b""") to "Counterexamples",
        Regex("""\bwitnesses\b""") to "counterexamples",
        Regex("""\bWitness\b""") to "Counterexample",
        Regex("""\bwitness\b""") to "counterexample",
        Regex("""\bSuspect\b""") to "Buggy",
        Regex("""\bReference\b""") to "Expected",
        Regex("""\bUnsealed\b""") to "Shown",
        Regex("""\bunsealed\b""") to "shown",
        Regex("""\bSealed\b""") to "Saved",
        Regex("""\bsealed\b""") to "saved",
        Regex("""\bSeals\b""") to "Proofs",
        Regex("""\bseals\b""") to "proofs",
        Regex("""\bSeal\b""") to "Proof",
        Regex("""\bseal\b""") to "proof",
        Regex("""\bCapsules\b""") to "Proof cards",
        Regex("""\bcapsules\b""") to "proof cards",
        Regex("""\bCapsule\b""") to "Proof card",
        Regex("""\bcapsule\b""") to "proof card",
    )

    fun clean(raw: String): String {
        var text = laneNumber.replace(raw) { m ->
            val n = m.groupValues[1].toIntOrNull()
            val word = if (m.value.startsWith("L")) "Version" else "version"
            if (n == null) m.value else "$word ${n + 1}"
        }
        for ((regex, replacement) in replacements) text = regex.replace(text, replacement)
        return text
    }
}
