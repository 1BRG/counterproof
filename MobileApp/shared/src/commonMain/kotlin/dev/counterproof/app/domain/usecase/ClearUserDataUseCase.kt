package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.UserDataRepository
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.RatingSnapshot

/** What [ClearUserDataUseCase] removed. */
data class ClearedUserData(val userCasesRemoved: Int, val bundledCasesReset: Int)

/**
 * Settings' "Delete all data" (blueprint Section 7.1). Wipes everything the user made while keeping the bundled corpus
 * usable at once:
 *
 * 1. Room, in one transaction: sessions, probes, witnesses, rulings, rating history, suites, tunnel runs, telemetry,
 *    user capsules and agent runs, and user cases with their lanes go; bundled cases are reopened (not closed, no best
 *    efficiency) and every lane is active again. Bundled capsules and bundled agent runs stay.
 * 2. Each bundled case's Resilience returns to its manifest value with the bundled deviation, so ratings start fresh.
 * 3. Every preference returns to its default, API keys included, except the installed corpus version (the corpus is
 *    still installed, so it is not reinstalled on the next launch).
 * 4. The Bench is emptied: its open session no longer exists.
 */
class ClearUserDataUseCase(
    private val userData: UserDataRepository,
    private val cases: CaseRepository,
    private val settings: SettingsRepository,
    private val benchSession: BenchSessionHolder,
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) {
    suspend operator fun invoke(): Result<ClearedUserData> = runCatchingResult {
        val removed = userData.clearUserData().getOrThrow()
        val bundled = cases.getAll().getOrThrow().filter { it.source == CaseSource.BUNDLED }
        for (case in bundled) {
            val manifestRating = cases.loadSpec(case.id).getOrThrow()?.manifest?.resilience ?: RatingSnapshot.DEFAULT_RATING
            val fresh = RatingSnapshot(
                rating = manifestRating,
                deviation = CaseRepository.initialResilienceDeviation(CaseSource.BUNDLED),
                volatility = RatingSnapshot.DEFAULT_VOLATILITY,
            )
            cases.updateResilience(case.id, fresh).getOrThrow()
        }
        settings.update { current -> AppSettings.Default.copy(corpusVersion = current.corpusVersion) }
        // Recording is off now: drain the logger's queue and drop what it wrote after the wipe emptied the table (an
        // event logged while the wipe ran would otherwise survive with the old participant id).
        telemetry.purgeStored()
        benchSession.close()
        ClearedUserData(userCasesRemoved = removed, bundledCasesReset = bundled.size)
    }

    private inline fun <T> runCatchingResult(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
