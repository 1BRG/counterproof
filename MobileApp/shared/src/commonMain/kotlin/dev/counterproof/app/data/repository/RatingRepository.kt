package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.RatingHistoryDao
import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.RatingHistoryEntry
import dev.counterproof.app.domain.model.RatingSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Ratings live in two places on purpose (blueprint Section 5.2): the player's current Rigor triple and its last rated
 * epoch day are in DataStore (through [SettingsRepository]) so the Bench shows them at once, and every change is also
 * appended to `rating_history` for the Ledger's chart. Cases keep their current Resilience in `cases`; their history
 * rows use the actor id [caseActorId].
 */
class RatingRepository(
    private val settings: SettingsRepository,
    private val ratingHistoryDao: RatingHistoryDao,
    private val executor: BackgroundExecutor,
) {
    /** The player's current Rigor; emits once the preferences have loaded, then on every change. */
    val rigor: Flow<RatingSnapshot> = settings.rigor

    /** The player's current Rigor (loads the preferences first if needed). */
    suspend fun currentRigor(): RatingSnapshot = settings.current().rigor

    /** The epoch day of the player's last rated session; 0 when never rated. */
    suspend fun rigorLastDay(): Long = settings.current().rigorLastDay

    /** [actorId]'s history, oldest first. */
    fun observeHistory(actorId: String = BenchSession.ACTOR_ME): Flow<List<RatingHistoryEntry>> = ratingHistoryDao.observe(actorId).map { rows -> rows.map { it.toModel() } }

    /** [actorId]'s most recent history row, or null. */
    suspend fun latest(actorId: String = BenchSession.ACTOR_ME): Result<RatingHistoryEntry?> = executor.execute {
        Result.success(ratingHistoryDao.latest(actorId)?.toModel())
    }

    /**
     * Records [actorId]'s new rating after [sessionId] at [at]: for [BenchSession.ACTOR_ME] the DataStore Rigor triple
     * and [lastPlayedDay] are written first, then a history row is appended. Returns the new row's `seq`.
     */
    suspend fun recordRating(actorId: String, snapshot: RatingSnapshot, sessionId: String?, at: Long, lastPlayedDay: Long): Result<Long> = executor.execute {
        if (actorId == BenchSession.ACTOR_ME) {
            settings.update { it.copy(rigor = snapshot, rigorLastDay = lastPlayedDay) }
        }
        val seq = ratingHistoryDao.insert(RatingHistoryEntry(actorId = actorId, rating = snapshot, sessionId = sessionId, at = at).toEntity())
        Result.success(seq)
    }

    companion object {
        /** The history actor id of a case's Resilience. */
        fun caseActorId(caseId: String): String = "case:$caseId"
    }
}
