package dev.counterproof.app.data.corpus

import dev.counterproof.app.engine.probe.Probe
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A scripted solve for the ghost replay (blueprint Section 5.3, feature F16). The steps only say *what the hand does*
 * (set a probe, drag one element, commit, reduce, show a banner); the Bench's real engine computes every Gauge reading,
 * split and reduction frame, so a ghost can never show a result the code would not produce.
 *
 * Steps run in [GhostStep.atMs] order; a step whose time has already passed (a reduction ran long) runs at once.
 */
@Serializable
data class GhostScript(val caseId: String, val steps: List<GhostStep>) {
    /** The scripted length in milliseconds: the last step's start, plus its duration for a drag. Reduction time is extra. */
    val durationMs: Int
        get() = steps.maxOfOrNull { step -> step.atMs + ((step as? GhostStep.Drag)?.durationMs ?: 0) } ?: 0

    /** The first probe the script sets: where the Bench returns when the ghost is skipped. */
    val openingProbe: Probe?
        get() = steps.firstNotNullOfOrNull { (it as? GhostStep.SetProbe)?.probe }

    companion object {
        const val GHOST_DIR = "files/ghosts"

        /** The case whose ghost plays on first launch (Section 1.2, "The judge's first 15 seconds"). */
        const val INTRO_CASE_ID = "longest-run"

        /** The longest a script may run (Section 5.3: "A script lasts at most 12 seconds"). */
        const val MAX_DURATION_MS = 12_000

        /** The bundled script of [caseId] under `composeResources/`. */
        fun pathFor(caseId: String): String = "$GHOST_DIR/$caseId.json"
    }
}

@Serializable
sealed interface GhostStep {
    /** When the step starts, in milliseconds from the start of the replay. */
    val atMs: Int

    /** Puts [probe] on the builder (the Gauge reads it). */
    @Serializable
    @SerialName("set")
    data class SetProbe(override val atMs: Int, val probe: Probe) : GhostStep

    /** Moves element [index] of array parameter [param] from [from] to [to] over [durationMs], one value at a time. */
    @Serializable
    @SerialName("drag")
    data class Drag(override val atMs: Int, val durationMs: Int, val param: Int, val index: Int, val from: Int, val to: Int) : GhostStep

    /** Runs every lane on the probe on the builder, as a release would (nothing is stored). */
    @Serializable
    @SerialName("commit")
    data class Commit(override val atMs: Int) : GhostStep

    /** Reduces the last committed split on screen (nothing is stored). */
    @Serializable
    @SerialName("reduce")
    data class Reduce(override val atMs: Int) : GhostStep

    /** Replaces the ghost banner's text. */
    @Serializable
    @SerialName("banner")
    data class Banner(override val atMs: Int, val text: String) : GhostStep
}

/** JSON of ghost scripts: the `"type"` discriminator of [ProbeJson][dev.counterproof.app.engine.probe.ProbeJson], so embedded probes read the same. */
object GhostJson {
    val json: Json = Json {
        classDiscriminator = "type"
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun decode(text: String): GhostScript = json.decodeFromString(GhostScript.serializer(), text)

    fun encode(script: GhostScript): String = json.encodeToString(GhostScript.serializer(), script)
}
