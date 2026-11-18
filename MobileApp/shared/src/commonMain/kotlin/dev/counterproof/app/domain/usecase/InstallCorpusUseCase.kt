package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.corpus.CorpusIndex
import dev.counterproof.app.data.corpus.CorpusInstallReport
import dev.counterproof.app.data.corpus.CorpusInstaller
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.CaseSummary
import kotlin.coroutines.cancellation.CancellationException

/**
 * Startup corpus install, run once from `AppInitializer` on the default async dispatcher.
 *
 * Installs or upgrades the bundled corpus and makes sure the Bench has a case as early as possible: the case of
 * `KEY_LAST_CASE_ID` if it is stored, otherwise `longest-run`, which the very first launch always opens. Nothing is
 * opened when the Bench already has a case.
 *
 * A stored case opens before the install starts only when the install cannot rewrite it: it is not bundled, or its row
 * is already at the bundled corpus version. Otherwise (an upgrade) the Bench would compile the old sources while the
 * installer replaces them, so the case opens the moment its new version is written. Only the preferred candidate (the
 * first one stored or bundled) is opened that way, so an upgrade reopens the last case rather than whichever candidate
 * is current or written first (`longest-run`). If it is skipped, the first candidate in Room opens after the install.
 */
class InstallCorpusUseCase(
    private val installer: CorpusInstaller,
    private val cases: CaseRepository,
    private val settings: SettingsRepository,
    private val benchSession: BenchSessionHolder,
) {
    suspend operator fun invoke(): Result<CorpusInstallReport> = try {
        val candidates = listOfNotNull(settings.current().lastCaseId, CorpusInstaller.FIRST_CASE_ID).distinct()
        val index = indexOrNull()
        // The case to open: the first candidate that is stored or that the install will write.
        var stored: CaseSummary? = null
        val preferred = candidates.firstOrNull { id ->
            stored = cases.getCase(id).getOrNull()
            stored != null || (index != null && id in index.cases)
        }
        val now = stored
        if (preferred != null && now != null && stable(now, index)) openIfIdle(preferred)
        val report = installer.install { id -> if (id == preferred) openIfIdle(id) }
        if (benchSession.openCaseId.value == null) {
            candidates.firstOrNull { cases.getCase(it).getOrNull() != null }?.let(::openIfIdle)
        }
        Result.success(report)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** The bundled index, or null when it cannot be read (the install then fails, and stored cases open as they are). */
    private suspend fun indexOrNull(): CorpusIndex? = try {
        installer.readIndex()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Whether the install leaves [case] exactly as stored. */
    private fun stable(case: CaseSummary, index: CorpusIndex?): Boolean = index == null || case.source != CaseSource.BUNDLED || case.corpusVersion == index.corpusVersion

    private fun openIfIdle(caseId: String) {
        if (benchSession.openCaseId.value == null) benchSession.open(caseId)
    }
}
