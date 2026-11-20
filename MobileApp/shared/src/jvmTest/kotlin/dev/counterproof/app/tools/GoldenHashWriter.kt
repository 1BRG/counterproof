package dev.counterproof.app.tools

import dev.counterproof.app.data.corpus.CapsuleIndex
import dev.counterproof.app.data.corpus.CorpusIndex
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.engine.capsule.CapsuleOrigin
import dev.counterproof.app.engine.capsule.LaneSeal
import dev.counterproof.app.engine.capsule.ProofCapsule
import dev.counterproof.app.engine.casefile.CaseJson
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.BenchEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File

/**
 * Refreshes the corpus's desktop golden hashes (blueprint Section 4.5, "Cross-device proof without a second device"):
 *
 * - `referenceSeals["desktop-jvm"]` of every bundled `case.json`: the lane seals of a [BenchEngine.seal] of the case's
 *   `referenceWitness` (Stress cases: its expanded `referenceRecipe`; Lineage cases: their first pair witness, see
 *   [sealedWitness]). Seals of other platforms (`"android"`, exported from a device) are kept as they are.
 * - The bundled capsules of [BUNDLED_CAPSULE_CASES]: `files/capsules/<case>.cproof` (a [CapsuleCodec] token sealed with
 *   the fixed [ORIGIN], so a refresh is byte-for-byte reproducible) and `files/capsules/index.json`.
 *
 * Run it after any change to Kite VM semantics or instruction costs (bump `Kite.VM_VERSION` first), or after editing a
 * case's sources or reference witness. From `MobileApp/`:
 *
 * ```
 * COUNTERPROOF_WRITE_GOLDENS=1 ./gradlew -q :shared:jvmTest --tests "dev.counterproof.app.tools.GoldenHashWriterTest"
 * ```
 *
 * Without the variable, `GoldenHashWriterTest` only checks that every stored seal and bundled capsule matches a fresh
 * seal made now. Paths are relative to the `shared` module (the test working directory).
 */
object GoldenHashWriter {
    const val PLATFORM = ProofCapsule.PLATFORM_DESKTOP
    const val WRITE_ENV = "COUNTERPROOF_WRITE_GOLDENS"

    /** Cases whose reference witness ships as a sealed capsule in the Ledger. */
    val BUNDLED_CAPSULE_CASES = listOf("longest-run", "midpoint-overflow")

    /** Fixed provenance of every bundled capsule: refreshing twice writes the same bytes. */
    val ORIGIN = CapsuleOrigin(platform = PLATFORM, appVersion = "bundled", sealedAtEpochMs = 1_795_046_400_000L) // 2026-11-19 UTC

    val RESOURCES = File("src/commonMain/composeResources")
    const val CORPUS_DIR = "files/corpus"
    const val CAPSULE_DIR = "files/capsules"

    private val engine = BenchEngine()
    private val lenient = Json { ignoreUnknownKeys = true }

    data class Report(val updatedCases: List<String>, val unchangedCases: List<String>, val capsules: List<String>)

    /**
     * Seals [spec]'s reference witness with [ORIGIN]; throws when the case does not compile or the witness does not
     * split. A Stress case seals its `referenceRecipe` (the capsule stores the recipe, not the expanded data).
     */
    fun seal(spec: CaseSpec): ProofCapsule {
        val case = when (val r = engine.compile(spec)) {
            is CompileOutcome.Success -> r.case
            is CompileOutcome.Failure -> error("${spec.id} does not compile: ${r.diagnostics.joinToString("; ")}")
        }
        if (spec.manifest.claim == ClaimKind.STRESS) {
            val recipe = spec.manifest.referenceRecipe ?: error("${spec.id} has no referenceRecipe")
            val probe = engine.expand(case, recipe) ?: error("${spec.id}: the referenceRecipe does not expand")
            return engine.seal(case, probe, ORIGIN, note = "The reference recipe of ${spec.manifest.title}, bundled with the corpus.", recipe = recipe)
        }
        val witness = sealedWitness(spec) ?: error("${spec.id} has no referenceWitness")
        return engine.seal(case, witness, ORIGIN, note = "The reference witness of ${spec.manifest.title}, bundled with the corpus.")
    }

    /**
     * The probe a non-Stress case's desktop seals are made from: its `referenceWitness`, or for a Lineage case without
     * one, its first pair witness (the split of `(S1, S2)`, which `SplitDetector` picks first when no pair is chosen).
     */
    fun sealedWitness(spec: CaseSpec): Probe? = spec.manifest.referenceWitness ?: if (spec.manifest.claim == ClaimKind.LINEAGE) spec.manifest.pairWitnesses.firstOrNull() else null

    /** The desktop seals of [spec] computed now. */
    fun freshSeals(spec: CaseSpec): List<LaneSeal> = seal(spec).expected

    /** The `.cproof` token of [spec]'s bundled capsule, computed now. */
    fun capsuleToken(spec: CaseSpec): String = CapsuleCodec.encode(seal(spec))

    /**
     * [caseJson] with `referenceSeals[platform]` replaced by [seals] and every other platform kept. `referenceSeals` is
     * written as the manifest's last key; the rest of the text is left exactly as authored.
     */
    fun withSeals(caseJson: String, platform: String, seals: List<LaneSeal>): String {
        val keys = lenient.parseToJsonElement(caseJson).jsonObject.keys.toList()
        require("referenceSeals" !in keys || keys.last() == "referenceSeals") { "referenceSeals must be the last key of case.json" }
        val all = CaseJson.decodeManifest(caseJson).referenceSeals.toMutableMap()
        all[platform] = seals.sortedBy { it.lane }
        val body = stripSeals(caseJson)
        return body + ",\n  \"referenceSeals\": " + render(all) + "\n}\n"
    }

    /** The text without its trailing `referenceSeals` entry and without the closing brace. */
    private fun stripSeals(caseJson: String): String {
        val text = caseJson.trimEnd()
        require(text.endsWith("}")) { "case.json must end with '}'" }
        val key = text.indexOf("\n  \"referenceSeals\"")
        val cut = if (key >= 0) text.lastIndexOf(',', key) else text.lastIndex
        return text.substring(0, cut).trimEnd()
    }

    private fun render(seals: Map<String, List<LaneSeal>>): String = seals.entries.sortedBy { it.key }.joinToString(",\n", "{\n", "\n  }") { (platform, list) ->
        "    \"$platform\": [\n" + list.joinToString(",\n") { "      " + CaseJson.json.encodeToString(LaneSeal.serializer(), it) } + "\n    ]"
    }

    /** Rewrites the desktop seals of every case in the corpus index and the bundled capsules under [root]. */
    fun write(root: File = RESOURCES): Report {
        val corpus = File(root, CORPUS_DIR)
        val index = lenient.decodeFromString(CorpusIndex.serializer(), File(corpus, "index.json").readText())
        val updated = mutableListOf<String>()
        val unchanged = mutableListOf<String>()
        for (id in index.cases) {
            val file = File(corpus, "$id/case.json")
            val text = file.readText()
            val spec = readSpec(corpus, id)
            val next = withSeals(text, PLATFORM, freshSeals(spec))
            if (next == text) {
                unchanged += id
            } else {
                file.writeText(next)
                updated += id
            }
        }
        val capsuleDir = File(root, CAPSULE_DIR).apply { mkdirs() }
        val files = BUNDLED_CAPSULE_CASES.map { id ->
            val name = "$id.${CapsuleCodec.FILE_EXTENSION}"
            File(capsuleDir, name).writeText(capsuleToken(readSpec(corpus, id)) + "\n")
            name
        }
        val capsuleIndex = Json { prettyPrint = true }.encodeToString(CapsuleIndex.serializer(), CapsuleIndex(files))
        File(capsuleDir, "index.json").writeText(capsuleIndex + "\n")
        return Report(updated, unchanged, files)
    }

    /** Reads a case from the source tree (the corpus being rewritten, not the packaged copy). */
    fun readSpec(corpus: File, id: String): CaseSpec {
        val dir = File(corpus, id)
        return CaseSpec.fromFiles(File(dir, "case.json").readText()) { File(dir, it).readText() }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val report = write(args.firstOrNull()?.let(::File) ?: RESOURCES)
        println("GoldenHashWriter: updated ${report.updatedCases}, unchanged ${report.unchangedCases.size}, capsules ${report.capsules}")
    }
}
