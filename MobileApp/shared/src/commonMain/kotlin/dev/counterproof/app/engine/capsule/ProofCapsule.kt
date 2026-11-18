package dev.counterproof.app.engine.capsule

import dev.counterproof.app.engine.casefile.Budget
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.probe.HashHint
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import kotlinx.serialization.Serializable

/**
 * A self-contained, re-runnable proof that lanes of code disagree (blueprint Section 4.5): the claim, the schema, the
 * contract and every lane's source, the probe (or a Stress [recipe] that expands to it), and what each lane must
 * reproduce. Anyone with the same Kite VM version can re-run it and compare.
 *
 * Exactly one of [probe] and [recipe] is set; [CapsuleCodec] and [CapsuleVerifier] reject anything else.
 *
 * Beyond the blueprint's fields, [budget], [sizeParam], [guards] and [hashHint] carry what the verifier needs to
 * recompile a Stress or guarded case and to expand a recipe exactly as the sealing device did. They are empty for a
 * plain Refute capsule.
 */
@Serializable
data class ProofCapsule(
    val format: Int = FORMAT,
    val vmVersion: Int,
    val caseId: String?,
    val title: String,
    val claim: ClaimKind,
    val schema: InputSchema,
    val contractSource: String,
    val lanes: List<CapsuleLane>,
    val probe: Probe? = null,
    val recipe: ProbeRecipe? = null,
    val expected: List<LaneSeal>,
    val split: SplitSummary,
    val origin: CapsuleOrigin,
    val note: String? = null,
    val budget: Budget? = null,
    val sizeParam: String? = null,
    val guards: List<Guard> = emptyList(),
    val hashHint: HashHint? = null,
) {
    /** True when exactly one of [probe] and [recipe] is set. */
    val hasSingleInput: Boolean get() = (probe == null) != (recipe == null)

    /** Lane 0's trace hash words, for the seal glyph. */
    val primarySeal: LaneSeal? get() = expected.minByOrNull { it.lane }

    companion object {
        /** The only capsule format this build reads and writes. */
        const val FORMAT: Int = 1

        const val PLATFORM_ANDROID: String = "android"
        const val PLATFORM_DESKTOP: String = "desktop-jvm"
    }
}

/** One lane as sealed: its label and role, whether its source is hidden in the viewer, and the source itself. */
@Serializable
data class CapsuleLane(
    val label: String,
    val role: LaneRole,
    val sealed: Boolean = false,
    val source: String,
)

/** What kind of disagreement a capsule proves. */
@Serializable
enum class CapsuleSplitKind { OUTPUT, STATE, COST, GUARD }

/**
 * How the lanes part ways: the split [kind], the [lanes] involved, and for an aligned pair the forensic first
 * divergence ([step] of the first lane, source [line] and [text], such as `return = 2 vs 1`). For an output split
 * without an aligned pair, [text] lists each lane's output; for a cost split, the fuel spent against the budget.
 */
@Serializable
data class SplitSummary(
    val kind: CapsuleSplitKind,
    val lanes: List<Int>,
    val step: Long? = null,
    val line: Int? = null,
    val text: String? = null,
)

/** Where and when a capsule was sealed: [platform] is [ProofCapsule.PLATFORM_ANDROID] or [ProofCapsule.PLATFORM_DESKTOP]. */
@Serializable
data class CapsuleOrigin(
    val platform: String,
    val appVersion: String,
    val sealedAtEpochMs: Long,
)
