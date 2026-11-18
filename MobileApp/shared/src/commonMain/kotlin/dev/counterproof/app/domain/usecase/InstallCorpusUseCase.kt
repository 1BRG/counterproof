package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.corpus.CorpusInstallReport
import dev.counterproof.app.data.corpus.CorpusInstaller
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import kotlin.coroutines.cancellation.CancellationException

/**
 * Startup corpus install, run once from `AppInitializer` on the default async dispatcher.
 *
 * Installs or upgrades the bundled corpus and makes sure the Bench has a case as early as possible: the case of
 * `KEY_LAST_CASE_ID` if it is stored, otherwise `longest-run`, which the very first launch always opens. A case that
 * is already in Room opens before the install starts; otherwise it opens the moment it is written (the installer
 * writes `longest-run` first). Nothing is opened when the Bench already has a case.
 */
class InstallCorpusUseCase(
    private val installer: CorpusInstaller,
    private val cases: CaseRepository,
    private val settings: SettingsRepository,
    private val benchSession: BenchSessionHolder,
) {
    suspend operator fun invoke(): Result<CorpusInstallReport> = try {
        val candidates = listOfNotNull(settings.current().lastCaseId, CorpusInstaller.FIRST_CASE_ID).distinct()
        candidates.firstOrNull { cases.getCase(it).getOrNull() != null }?.let(::openIfIdle)
        val report = installer.install { id -> if (id in candidates) openIfIdle(id) }
        Result.success(report)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun openIfIdle(caseId: String) {
        if (benchSession.openCaseId.value == null) benchSession.open(caseId)
    }
}
