package dev.counterproof.app.engine.casefile

import kotlinx.serialization.Serializable

/** The four claim kinds (blueprint Section 1.1). Data on a case, not modes in the UI. */
@Serializable
enum class ClaimKind { REFUTE, ARBITRATE, STRESS, LINEAGE }

/** A lane's part in its case's claim. */
@Serializable
enum class LaneRole { SUSPECT, REFERENCE, VARIANT, REVISION }

/**
 * A case's claim with its lanes resolved to indices (built by [CaseCompiler] from the manifest). The run facade,
 * split detector and shrinker read this instead of re-deriving roles.
 */
sealed interface Claim {
    val kind: ClaimKind

    /** The lanes whose behaviour the claim is about. */
    val lanes: List<Int>

    /** "The suspect is correct": one Suspect, one (sealed) Reference. */
    data class Refute(val suspect: Int, val reference: Int) : Claim {
        override val kind get() = ClaimKind.REFUTE
        override val lanes get() = listOf(suspect, reference)
    }

    /** "These variants are equivalent": no reference; a split is any non-unanimous partition of the active lanes. */
    data class Arbitrate(val variants: List<Int>) : Claim {
        override val kind get() = ClaimKind.ARBITRATE
        override val lanes get() = variants
    }

    /** "This lane stays within c * g(n)": [sizeParam] is the schema index of the budget's size parameter. */
    data class Stress(val stressed: List<Int>, val budget: Budget, val sizeParam: Int) : Claim {
        override val kind get() = ClaimKind.STRESS
        override val lanes get() = stressed
    }

    /** "Each revision fixed what it claimed": revisions in order; each adjacent pair must be separated. */
    data class Lineage(val revisions: List<Int>) : Claim {
        override val kind get() = ClaimKind.LINEAGE
        override val lanes get() = revisions

        /** The adjacent pairs `(S_i, S_i+1)`, in order. */
        val pairs: List<Pair<Int, Int>> get() = revisions.zipWithNext()
    }
}
