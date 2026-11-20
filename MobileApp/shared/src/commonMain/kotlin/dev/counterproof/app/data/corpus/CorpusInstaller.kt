package dev.counterproof.app.data.corpus

import dev.counterproof.app.data.repository.AgentRunRepository
import dev.counterproof.app.data.repository.CapsuleRepository
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.domain.model.AgentRun
import dev.counterproof.app.domain.model.Capsule
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.engine.capsule.CapsuleDecode
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.casefile.CaseJson
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlin.coroutines.cancellation.CancellationException

/** What one run of [CorpusInstaller.install] did. */
data class CorpusInstallReport(
    val corpusVersion: Int,
    /** True when the installed corpus was already current and nothing was written. */
    val upToDate: Boolean,
    /** Case ids written, in install order (`longest-run` first). */
    val installed: List<String> = emptyList(),
    /** Case ids that were not installed, with the reason (unreadable files or compile diagnostics). */
    val skipped: Map<String, String> = emptyMap(),
    /** Bundled cases of older corpus versions that were removed. */
    val removed: Int = 0,
    /** Bundled capsule files stored as new Ledger rows, in index order. */
    val capsulesInstalled: List<String> = emptyList(),
    /** Bundled capsule files not stored, with the reason (already present, unreadable, not a capsule). */
    val capsulesSkipped: Map<String, String> = emptyMap(),
    /** Bundled agent recordings stored as new runs, in index order. */
    val agentRunsInstalled: List<String> = emptyList(),
    /** Bundled agent recordings not stored, with the reason (already present, unreadable, not a recording). */
    val agentRunsSkipped: Map<String, String> = emptyMap(),
)

/**
 * Installs the bundled corpus (`files/corpus/`) into Room (blueprint Section 5.3). Every case is compiled with
 * [BenchEngine.compile] before it is written; a case that fails to read or compile is reported and skipped.
 *
 * [readBytes] loads a file by its path under `composeResources/`; it defaults to `Res.readBytes` and is injectable so
 * tests on every target can feed the same files.
 *
 * With [capsules], an install also stores the bundled proof capsules of `files/capsules/index.json` (Section 5.3 step
 * 5): each `.cproof` file is decoded with [CapsuleCodec] and re-run with [CapsuleVerifier] on this device, and stored as
 * [CapsuleOriginKind.BUNDLED] unless its token is already in the Ledger. A missing capsule index means none are bundled.
 *
 * With [agentRuns], the bundled agent recordings of `files/agent_runs/index.json` are stored the same way, as bundled
 * runs with id `bundled:<name>` (see [BundledAgentRuns]). They are also topped up when the corpus is already current
 * but fewer bundled runs are stored than the index lists, so recordings added later reach existing installs. A missing
 * or empty index means none are bundled.
 */
class CorpusInstaller(
    private val engine: BenchEngine,
    private val cases: CaseRepository,
    private val settings: SettingsRepository,
    private val readBytes: suspend (String) -> ByteArray = { Res.readBytes(it) },
    private val clock: () -> Long = ::nowEpochMillis,
    private val capsules: CapsuleRepository? = null,
    private val agentRuns: AgentRunRepository? = null,
) {
    private val mutex = Mutex()
    private val verifier by lazy { CapsuleVerifier(engine) }

    suspend fun readIndex(): CorpusIndex = json.decodeFromString(CorpusIndex.serializer(), readText(INDEX_FILE))

    /** Reads `case.json`, `contract.kite` and each `lane_<n>.kite` of [caseId]. */
    suspend fun readSpec(caseId: String): CaseSpec {
        val dir = "$CORPUS_DIR/$caseId"
        val manifest = CaseJson.decodeManifest(readText("$dir/$MANIFEST_FILE"))
        return CaseSpec(
            manifest = manifest,
            contractSource = readText("$dir/${CaseSpec.CONTRACT_FILE}"),
            laneSources = manifest.lanes.map { readText("$dir/${it.file}") },
        )
    }

    /**
     * Installs the corpus unless the installed one is already current, i.e. `KEY_CORPUS_VERSION` equals the index's
     * version and every case of that version is in Room.
     *
     * Order: [FIRST_CASE_ID] first so the Bench can open it at once, then the rest in index order; [onCaseInstalled]
     * runs after each case is written. Afterwards bundled cases of older versions are removed and
     * `KEY_CORPUS_VERSION` is written. Rows that already exist keep their progress (see [CaseRepository.install]).
     * Throws when the index itself cannot be read or the database fails.
     */
    suspend fun install(onCaseInstalled: suspend (String) -> Unit = {}): CorpusInstallReport = mutex.withLock {
        val index = readIndex()
        val version = index.corpusVersion
        val ids = index.cases.distinct()
        if (settings.current().corpusVersion == version && cases.countBundled(version).getOrThrow() == ids.size) {
            val runReport = agentRuns?.let { topUpAgentRuns(it, clock()) }
            return@withLock CorpusInstallReport(
                version,
                upToDate = true,
                agentRunsInstalled = runReport?.first.orEmpty(),
                agentRunsSkipped = runReport?.second.orEmpty(),
            )
        }

        val installed = mutableListOf<String>()
        val skipped = linkedMapOf<String, String>()
        val now = clock()
        for (id in installOrder(ids)) {
            val reason = installOne(id, version, sortOrder = ids.indexOf(id), now)
            if (reason == null) {
                installed += id
                onCaseInstalled(id)
            } else {
                skipped[id] = reason
            }
        }
        val removed = cases.deleteOldBundled(version).getOrThrow()
        val capsuleReport = capsules?.let { installCapsules(it, now) }
        val runReport = agentRuns?.let { installAgentRuns(it, now) }
        settings.update { it.copy(corpusVersion = version) }
        CorpusInstallReport(
            corpusVersion = version,
            upToDate = false,
            installed = installed,
            skipped = skipped,
            removed = removed,
            capsulesInstalled = capsuleReport?.first.orEmpty(),
            capsulesSkipped = capsuleReport?.second.orEmpty(),
            agentRunsInstalled = runReport?.first.orEmpty(),
            agentRunsSkipped = runReport?.second.orEmpty(),
        )
    }

    /** The bundled agent-run index; null when none is bundled (or it cannot be read). */
    suspend fun readAgentRunIndex(): AgentRunIndex? = try {
        json.decodeFromString(AgentRunIndex.serializer(), readText(AGENT_RUN_INDEX_FILE))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** [installAgentRuns] only when fewer bundled runs are stored than the index lists. */
    private suspend fun topUpAgentRuns(repository: AgentRunRepository, now: Long): Pair<List<String>, Map<String, String>> {
        val index = readAgentRunIndex() ?: return emptyList<String>() to emptyMap()
        val listed = index.runs.distinct().size
        if (listed == 0 || repository.countBundled().getOrThrow() >= listed) return emptyList<String>() to emptyMap()
        return installAgentRuns(repository, now, index)
    }

    /** Stores each bundled recording not yet stored. Returns (installed, skipped with reasons). Database failures propagate. */
    private suspend fun installAgentRuns(
        repository: AgentRunRepository,
        now: Long,
        index: AgentRunIndex? = null,
    ): Pair<List<String>, Map<String, String>> {
        val runs = (index ?: readAgentRunIndex())?.runs?.distinct().orEmpty()
        val installed = mutableListOf<String>()
        val skipped = linkedMapOf<String, String>()
        for (file in runs) {
            if (repository.get(AgentRun.bundledId(file)).getOrThrow() != null) {
                skipped[file] = "already installed"
                continue
            }
            val text = try {
                readText("$AGENT_RUN_DIR/$file")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                skipped[file] = "unreadable: ${e.message}"
                continue
            }
            val run = try {
                BundledAgentRuns.decode(file, text, installedAt = now)
            } catch (e: IllegalArgumentException) {
                skipped[file] = e.message ?: "not an agent recording"
                continue
            }
            repository.save(run).getOrThrow()
            installed += file
        }
        return installed to skipped
    }

    /** The bundled capsule index; null when none is bundled (or it cannot be read). */
    suspend fun readCapsuleIndex(): CapsuleIndex? = try {
        json.decodeFromString(CapsuleIndex.serializer(), readText(CAPSULE_INDEX_FILE))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Stores each bundled capsule not yet in the Ledger. Returns (installed, skipped with reasons). Database failures propagate. */
    private suspend fun installCapsules(repository: CapsuleRepository, now: Long): Pair<List<String>, Map<String, String>> {
        val index = readCapsuleIndex() ?: return emptyList<String>() to emptyMap()
        val installed = mutableListOf<String>()
        val skipped = linkedMapOf<String, String>()
        for (file in index.capsules.distinct()) {
            val text = try {
                readText("$CAPSULE_DIR/$file")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                skipped[file] = "unreadable: ${e.message}"
                continue
            }
            val decoded = when (val d = CapsuleCodec.decode(text)) {
                is CapsuleDecode.Failed -> {
                    skipped[file] = CapsuleCodec.describe(d.error)
                    continue
                }

                is CapsuleDecode.Decoded -> d
            }
            if (repository.findByToken(decoded.token).getOrThrow() != null) {
                skipped[file] = "already installed"
                continue
            }
            val proof = decoded.capsule
            val outcome = verifier.verify(proof)
            val seal = proof.primarySeal
            repository.save(
                Capsule(
                    id = bundledCapsuleId(file),
                    caseId = proof.caseId,
                    witnessId = null,
                    title = proof.title,
                    token = decoded.token,
                    origin = CapsuleOriginKind.BUNDLED,
                    originPlatform = proof.origin.platform,
                    hashHi = seal?.hashHi ?: 0L,
                    hashLo = seal?.hashLo ?: 0L,
                    verifiedHere = outcome.isVerified,
                    verifyDetail = CapsuleVerifier.describe(outcome),
                    createdAt = now,
                ),
            ).getOrThrow()
            installed += file
        }
        return installed to skipped
    }

    /** Null on success, else why the case was skipped. Database failures propagate. */
    private suspend fun installOne(id: String, version: Int, sortOrder: Int, now: Long): String? {
        val spec = try {
            readSpec(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return "unreadable: ${e.message}"
        }
        if (spec.id != id) return "case.json declares id '${spec.id}'"
        return when (val outcome = engine.compile(spec)) {
            is CompileOutcome.Failure -> "does not compile: " + outcome.diagnostics.joinToString("; ")

            is CompileOutcome.Success -> {
                cases.install(spec, CaseSource.BUNDLED, version, sortOrder, createdAt = now).getOrThrow()
                null
            }
        }
    }

    private suspend fun readText(path: String): String = readBytes(path).decodeToString()

    companion object {
        const val CORPUS_DIR = "files/corpus"
        const val INDEX_FILE = "$CORPUS_DIR/index.json"
        const val MANIFEST_FILE = "case.json"
        const val CAPSULE_DIR = "files/capsules"
        const val CAPSULE_INDEX_FILE = "$CAPSULE_DIR/index.json"
        const val AGENT_RUN_DIR = "files/agent_runs"
        const val AGENT_RUN_INDEX_FILE = "$AGENT_RUN_DIR/index.json"

        /** The Ledger row id of bundled capsule [file]: `bundled:<name without extension>`. */
        fun bundledCapsuleId(file: String): String = "bundled:" + file.substringBeforeLast('.')

        /** Installed first: the case the very first launch opens, because it has the ghost replay. */
        const val FIRST_CASE_ID = "longest-run"

        private val json = Json { ignoreUnknownKeys = true }

        fun installOrder(ids: List<String>): List<String> = if (FIRST_CASE_ID in ids) listOf(FIRST_CASE_ID) + (ids - FIRST_CASE_ID) else ids
    }
}
