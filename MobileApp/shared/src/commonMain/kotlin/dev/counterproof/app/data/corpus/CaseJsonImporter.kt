package dev.counterproof.app.data.corpus

import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.telemetry.TelemetryEvents
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.LaneInfo
import dev.counterproof.app.engine.casefile.CaseCompiler
import dev.counterproof.app.engine.casefile.CaseJson
import dev.counterproof.app.engine.casefile.CaseManifest
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.run.RunOutcome
import dev.counterproof.app.engine.run.Split
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException

/**
 * One line of a case dataset (blueprint Section 5.3): a [CaseManifest] with the contract and every lane's source inline,
 * in manifest lane order. The manifest's `lanes[].file` names are kept but never read.
 */
@Serializable
data class PortableCase(val manifest: CaseManifest, val contractSource: String, val laneSources: List<String>)

/**
 * What happened to one non-blank line ([lineNumber] is 1-based in the file): accepted as [caseId] (always `imp-...`)
 * with its [title], or rejected with a [reason] ([caseId] is the normalised id when the line got that far).
 */
data class CaseImportLine(
    val lineNumber: Int,
    val accepted: Boolean,
    val caseId: String? = null,
    val title: String? = null,
    val reason: String? = null,
)

/** Every non-blank line of one dataset, in file order, and the counts. */
data class CaseImportReport(val accepted: Int, val rejected: Int, val lines: List<CaseImportLine>) {
    val isEmpty: Boolean get() = lines.isEmpty()
}

/**
 * The desktop dataset importer (blueprint Section 5.3, P1). Reads JSONL already in memory, one [PortableCase] per line
 * (blank lines skipped). A line is accepted when:
 *
 * 1. it parses (unknown keys ignored);
 * 2. it has one source per manifest lane and at most [CaseCompiler.MAX_LANES] lanes;
 * 3. its id is a usable id (`[A-Za-z0-9._-]`, at most [MAX_ID_LENGTH]); it is stored as `imp-<id>` (an id that already
 *    starts with `imp-` is kept), it does not repeat an earlier line, and it never replaces a case of another source
 *    (bundled, Foundry, forged);
 * 4. it compiles with [BenchEngine.compile] (diagnostics give the reason);
 * 5. every stated witness passes the contract and splits: `referenceWitness` and `rawWitness` under Standard fuel, the
 *    Stress `referenceRecipe` once expanded, and each Lineage `pairWitnesses[i]` separates revisions `(i, i + 1)`
 *    (exactly one per adjacent pair when any are given; pair witnesses on another claim are rejected).
 *
 * Accepted cases are installed with [CaseSource.IMPORTED], `corpusVersion` 0, lanes of origin [LaneInfo.ORIGIN_IMPORTED]
 * and a sort order after every stored case (a re-imported `imp-` case keeps its place and its progress). Nothing is
 * written to disk besides Room. Logs one `import.completed` (`kind = cases`, `accepted`, `rejected`) per dataset; never
 * any source. Engine work runs on [engineDispatcher]; database failures propagate.
 */
class CaseJsonImporter(
    private val engine: BenchEngine,
    private val cases: CaseRepository,
    private val engineDispatcher: CoroutineDispatcher,
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
    private val clock: () -> Long = ::nowEpochMillis,
) {
    suspend fun import(content: String): CaseImportReport {
        val stored = cases.getAll().getOrThrow()
        val storedById = stored.associateBy { it.id }
        val storedSources = storedById.mapValues { it.value.source }
        var nextSortOrder = (stored.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val firstLineOf = HashMap<String, Int>()
        val lines = ArrayList<CaseImportLine>()
        for ((index, raw) in content.lineSequence().withIndex()) {
            val text = raw.trim().removePrefix(BOM)
            if (text.isEmpty()) continue
            val number = index + 1
            val checked = check(text, firstLineOf, storedSources)
            if (checked is Checked.Rejected) {
                lines += CaseImportLine(number, accepted = false, caseId = checked.caseId, title = checked.title, reason = checked.reason)
                continue
            }
            val spec = (checked as Checked.Ok).spec
            val existing = storedById[spec.id]
            val sortOrder = existing?.sortOrder ?: nextSortOrder++
            cases.install(
                spec,
                source = CaseSource.IMPORTED,
                corpusVersion = IMPORTED_CORPUS_VERSION,
                sortOrder = sortOrder,
                createdAt = clock(),
                laneOrigin = LaneInfo.ORIGIN_IMPORTED,
            ).getOrThrow()
            firstLineOf[spec.id] = number
            lines += CaseImportLine(number, accepted = true, caseId = spec.id, title = spec.manifest.title)
        }
        val accepted = lines.count { it.accepted }
        val report = CaseImportReport(accepted, lines.size - accepted, lines)
        telemetry.log(TelemetryEvents.IMPORT_COMPLETED) {
            put("kind", KIND)
            put("accepted", report.accepted)
            put("rejected", report.rejected)
        }
        return report
    }

    private sealed interface Checked {
        data class Ok(val spec: CaseSpec) : Checked

        data class Rejected(val reason: String, val caseId: String? = null, val title: String? = null) : Checked
    }

    private suspend fun check(text: String, firstLineOf: Map<String, Int>, storedSources: Map<String, CaseSource>): Checked {
        val portable = try {
            json.decodeFromString(PortableCase.serializer(), text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SerializationException) {
            return Checked.Rejected("not a portable case: ${firstLine(e.message)}")
        } catch (e: IllegalArgumentException) {
            return Checked.Rejected("not a portable case: ${firstLine(e.message)}")
        }
        val m = portable.manifest
        val title = m.title
        if (m.lanes.size > CaseCompiler.MAX_LANES) return Checked.Rejected("${m.lanes.size} lanes; at most ${CaseCompiler.MAX_LANES}", title = title)
        if (portable.laneSources.size != m.lanes.size) {
            return Checked.Rejected("${portable.laneSources.size} lane sources for ${m.lanes.size} manifest lanes", title = title)
        }
        val id = normalizedId(m.id) ?: return Checked.Rejected("invalid case id '${m.id.trim().take(MAX_ID_LENGTH)}'", title = title)
        firstLineOf[id]?.let { return Checked.Rejected("duplicate case id $id (line $it)", id, title) }
        storedSources[id]?.let { source ->
            if (source != CaseSource.IMPORTED) return Checked.Rejected("$id is a ${source.name.lowercase()} case and is never replaced", id, title)
        }
        val spec = CaseSpec(m.copy(id = id), portable.contractSource, portable.laneSources)
        val problem = withContext(engineDispatcher) {
            when (val outcome = engine.compile(spec)) {
                is CompileOutcome.Failure -> "does not compile: " + outcome.diagnostics.take(MAX_DIAGNOSTICS).joinToString("; ") +
                    if (outcome.diagnostics.size > MAX_DIAGNOSTICS) " (+${outcome.diagnostics.size - MAX_DIAGNOSTICS} more)" else ""

                is CompileOutcome.Success -> witnessProblem(outcome.case, spec.manifest)
            }
        }
        return if (problem == null) Checked.Ok(spec) else Checked.Rejected(problem, id, title)
    }

    /** Null when every witness the manifest states passes the contract and splits; else the first failure. */
    private fun witnessProblem(case: CompiledCase, m: CaseManifest): String? {
        m.referenceWitness?.let { probe -> splitProblem("referenceWitness", engine.run(case, probe))?.let { return it } }
        m.rawWitness?.let { probe -> splitProblem("rawWitness", engine.run(case, probe))?.let { return it } }
        m.referenceRecipe?.let { recipe ->
            val probe = engine.expand(case, recipe) ?: return "referenceRecipe does not expand (family ${recipe.family}, size ${recipe.size})"
            splitProblem("referenceRecipe", engine.run(case, probe))?.let { return it }
        }
        if (m.pairWitnesses.isNotEmpty()) {
            val claim = case.claim as? Claim.Lineage ?: return "pairWitnesses are for Lineage cases only"
            val pairs = claim.pairs
            if (m.pairWitnesses.size != pairs.size) return "${m.pairWitnesses.size} pairWitnesses for ${pairs.size} adjacent revision pairs"
            for ((i, witness) in m.pairWitnesses.withIndex()) {
                pairProblem(case, i, pairs[i], witness)?.let { return it }
            }
        }
        return null
    }

    private fun pairProblem(case: CompiledCase, i: Int, pair: Pair<Int, Int>, witness: Probe): String? {
        val session = engine.session(case).also { it.lineagePair = i }
        val outcome = engine.run(case, witness, session = session)
        val label = "pairWitnesses[$i]"
        contractProblem(label, outcome)?.let { return it }
        val split = outcome.split as? Split.Output
        return if (split != null && split.partition.lanes.toSet() == setOf(pair.first, pair.second)) {
            null
        } else {
            "$label does not separate revisions ${pair.first + 1} and ${pair.second + 1}"
        }
    }

    private fun splitProblem(label: String, outcome: RunOutcome): String? {
        contractProblem(label, outcome)?.let { return it }
        return if (outcome.split == null) "$label does not split the lanes" else null
    }

    private fun contractProblem(label: String, outcome: RunOutcome): String? = when (val c = outcome.contract) {
        is ContractResult.Ok -> null
        is ContractResult.Violation -> "$label is out of contract: ${firstLine(c.message)}"
    }

    companion object {
        const val KIND = "cases"
        const val ID_PREFIX = "imp-"
        const val MAX_ID_LENGTH = 64
        const val IMPORTED_CORPUS_VERSION = 0
        private const val MAX_DIAGNOSTICS = 3
        private const val MAX_REASON = 200
        private const val BOM = "\uFEFF"
        private val ID_PATTERN = Regex("[A-Za-z0-9._-]+")

        private val json: Json = Json(from = CaseJson.json) { ignoreUnknownKeys = true }

        /** `imp-<id>` (no double prefix), or null for a blank, too long or otherwise unusable id. */
        fun normalizedId(raw: String): String? {
            val id = raw.trim()
            val bare = id.removePrefix(ID_PREFIX)
            if (bare.isEmpty() || !ID_PATTERN.matches(bare)) return null
            val full = ID_PREFIX + bare
            return full.takeIf { it.length <= MAX_ID_LENGTH }
        }

        private fun firstLine(message: String?): String = message.orEmpty().lineSequence().firstOrNull().orEmpty().take(MAX_REASON).ifEmpty { "unknown error" }
    }
}
