package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import dev.counterproof.app.data.source.local.entity.FamilyStatRow
import dev.counterproof.app.data.source.local.entity.SessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Upsert
    suspend fun upsert(entity: SessionEntity)

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun getById(id: String): SessionEntity?

    @Query("SELECT * FROM sessions WHERE id = :id")
    fun observeById(id: String): Flow<SessionEntity?>

    @Query(
        """
        UPDATE sessions SET endedAt = :endedAt, outcome = :outcome, score = :score, efficiency = :efficiency,
            ratingBefore = :ratingBefore, ratingAfter = :ratingAfter
        WHERE id = :id
        """,
    )
    suspend fun finish(
        id: String,
        endedAt: Long,
        outcome: String,
        score: Double?,
        efficiency: Int?,
        ratingBefore: Double?,
        ratingAfter: Double?,
    )

    /** Adds the given increments to the session's counters. */
    @Query(
        """
        UPDATE sessions SET probesTotal = probesTotal + :total, probesValid = probesValid + :valid,
            revealsUsed = revealsUsed + :reveals
        WHERE id = :id
        """,
    )
    suspend fun bumpCounts(id: String, total: Int, valid: Int, reveals: Int)

    @Query("SELECT * FROM sessions ORDER BY startedAt DESC, id LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE caseId = :caseId ORDER BY startedAt DESC, id")
    fun observeByCase(caseId: String): Flow<List<SessionEntity>>

    /** The Ledger's family grid: finished sessions of [actorId], grouped by the case's fault family. */
    @Query(
        """
        SELECT c.family AS family,
               COUNT(*) AS played,
               SUM(CASE WHEN s.outcome = 'WITNESS' THEN 1 ELSE 0 END) AS won,
               AVG(s.efficiency) AS meanEfficiency
        FROM sessions s JOIN cases c ON c.id = s.caseId
        WHERE s.actorId = :actorId AND s.endedAt IS NOT NULL
        GROUP BY c.family
        ORDER BY c.family
        """,
    )
    fun observeFamilyStats(actorId: String): Flow<List<FamilyStatRow>>
}
