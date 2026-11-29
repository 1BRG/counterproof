package dev.counterproof.app.engine.casefile

import dev.counterproof.app.engine.capsule.LaneSeal
import dev.counterproof.app.engine.probe.HashHint
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One lane of a case: its source file, display label, role, whether its source is hidden, and (Arbitrate) its truth. */
@Serializable
data class LaneManifest(
    val file: String,
    val label: String,
    val role: LaneRole,
    val sealed: Boolean = false,
    val truthCorrect: Boolean? = null,
)

/** A bundled or imported case's `case.json` (blueprint Section 5.3). */
@Serializable
data class CaseManifest(
    val id: String,
    val title: String,
    val claim: ClaimKind,
    val family: String,
    val tags: List<String> = emptyList(),
    val statement: String,
    val schema: InputSchema,
    val lanes: List<LaneManifest>,
    val guards: List<Guard> = emptyList(),
    val budget: Budget? = null,
    val sizeParam: String? = null,
    val sweepDefaults: Probe? = null,
    val sweepFamilies: List<String> = emptyList(),
    val featuredBrushes: List<String> = emptyList(),
    val hashHint: HashHint? = null,
    val parProbes: Int = 6,
    val resilience: Double = 1500.0,
    val rawWitness: Probe? = null,
    val referenceWitness: Probe? = null,
    val referenceRecipe: ProbeRecipe? = null,
    val pairWitnesses: List<Probe> = emptyList(),
    val referenceSeals: Map<String, List<LaneSeal>> = emptyMap(),
    /** The probe the Bench opens with (a clean, non-splitting setup); null = every parameter at its schema default. */
    val initialProbe: Probe? = null,
)

/** The JSON form of manifests: sealed types use a `"type"` discriminator, as in [dev.counterproof.app.engine.probe.ProbeJson]. */
object CaseJson {
    val json: Json = Json {
        classDiscriminator = "type"
        encodeDefaults = false
        explicitNulls = false
        prettyPrint = false
    }

    /** Parses a `case.json`; throws `SerializationException` / `IllegalArgumentException` on malformed input. */
    fun decodeManifest(text: String): CaseManifest = json.decodeFromString(CaseManifest.serializer(), text)

    fun encodeManifest(manifest: CaseManifest): String = json.encodeToString(CaseManifest.serializer(), manifest)
}
