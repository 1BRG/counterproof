package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import dev.counterproof.app.data.source.local.entity.CaseEntity
import dev.counterproof.app.data.source.local.entity.LaneEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CaseDao {
    @Upsert
    suspend fun upsert(entity: CaseEntity)

    @Query("SELECT * FROM cases WHERE id = :id")
    suspend fun getById(id: String): CaseEntity?

    @Query("SELECT * FROM cases WHERE id = :id")
    fun observeById(id: String): Flow<CaseEntity?>

    @Query("SELECT * FROM cases ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<CaseEntity>>

    @Query("SELECT * FROM cases ORDER BY sortOrder, id")
    suspend fun getAll(): List<CaseEntity>

    @Query("SELECT * FROM cases WHERE claimKind = :kind ORDER BY sortOrder, id")
    fun observeByKind(kind: String): Flow<List<CaseEntity>>

    @Query("UPDATE cases SET resilience = :rating, resilienceDeviation = :deviation, resilienceVolatility = :volatility WHERE id = :id")
    suspend fun updateResilience(id: String, rating: Double, deviation: Double, volatility: Double)

    /**
     * Marks the case closed. The first close time is kept, and `bestEfficiency` only ever grows; a null [efficiency]
     * leaves it unchanged.
     */
    @Query(
        """
        UPDATE cases SET
            closedAt = COALESCE(closedAt, :at),
            bestEfficiency = CASE
                WHEN :efficiency IS NULL THEN bestEfficiency
                WHEN bestEfficiency IS NULL OR bestEfficiency < :efficiency THEN :efficiency
                ELSE bestEfficiency
            END
        WHERE id = :id
        """,
    )
    suspend fun markClosed(id: String, at: Long, efficiency: Int?)

    @Query("SELECT COUNT(*) FROM cases WHERE source = 'BUNDLED' AND corpusVersion = :version")
    suspend fun countBundled(version: Int): Int

    /** Removes bundled cases (and their lanes) left behind by an older corpus. Returns the number of cases removed. */
    @Transaction
    suspend fun deleteOldBundled(version: Int): Int {
        deleteLanesOfOldBundled(version)
        return deleteOldBundledCases(version)
    }

    @Query("DELETE FROM lanes WHERE caseId IN (SELECT id FROM cases WHERE source = 'BUNDLED' AND corpusVersion < :version)")
    suspend fun deleteLanesOfOldBundled(version: Int)

    @Query("DELETE FROM cases WHERE source = 'BUNDLED' AND corpusVersion < :version")
    suspend fun deleteOldBundledCases(version: Int): Int

    /**
     * Writes a case and replaces its lanes in one transaction. When the case already exists, its progress survives:
     * `createdAt`, `closedAt`, `bestEfficiency` and the Resilience triple are kept from the stored row.
     */
    @Transaction
    suspend fun installCase(case: CaseEntity, lanes: List<LaneEntity>) {
        val existing = getById(case.id)
        val merged = if (existing == null) {
            case
        } else {
            case.copy(
                createdAt = existing.createdAt,
                closedAt = existing.closedAt,
                bestEfficiency = existing.bestEfficiency,
                resilience = existing.resilience,
                resilienceDeviation = existing.resilienceDeviation,
                resilienceVolatility = existing.resilienceVolatility,
            )
        }
        upsert(merged)
        deleteLanesOf(case.id)
        upsertLanes(lanes)
    }

    @Query("DELETE FROM lanes WHERE caseId = :caseId")
    suspend fun deleteLanesOf(caseId: String)

    @Upsert
    suspend fun upsertLanes(lanes: List<LaneEntity>)

    @Query("DELETE FROM cases WHERE id = :id")
    suspend fun deleteById(id: String)
}
