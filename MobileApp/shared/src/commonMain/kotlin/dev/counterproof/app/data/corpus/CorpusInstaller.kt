package dev.counterproof.app.data.corpus

import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.domain.model.CaseSource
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
)

/**
 * Installs the bundled corpus (`files/corpus/`) into Room (blueprint Section 5.3). Every case is compiled with
 * [BenchEngine.compile] before it is written; a case that fails to read or compile is reported and skipped.
 *
 * [readBytes] loads a file by its path under `composeResources/`; it defaults to `Res.readBytes` and is injectable so
 * tests on every target can feed the same files.
 */
class CorpusInstaller(
    private val engine: BenchEngine,
    private val cases: CaseRepository,
    private val settings: SettingsRepository,
    private val readBytes: suspend (String) -> ByteArray = { Res.readBytes(it) },
    private val clock: () -> Long = ::nowEpochMillis,
) {
    private val mutex = Mutex()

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
            return@withLock CorpusInstallReport(version, upToDate = true)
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
        settings.update { it.copy(corpusVersion = version) }
        CorpusInstallReport(version, upToDate = false, installed = installed, skipped = skipped, removed = removed)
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

        /** Installed first: the case the very first launch opens, because it has the ghost replay. */
        const val FIRST_CASE_ID = "longest-run"

        private val json = Json { ignoreUnknownKeys = true }

        fun installOrder(ids: List<String>): List<String> = if (FIRST_CASE_ID in ids) listOf(FIRST_CASE_ID) + (ids - FIRST_CASE_ID) else ids
    }
}
