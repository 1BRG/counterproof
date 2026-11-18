package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import dev.counterproof.app.data.source.local.entity.LaneEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LaneDao {
    @Upsert
    suspend fun upsert(entity: LaneEntity)

    @Upsert
    suspend fun upsertAll(entities: List<LaneEntity>)

    @Query("SELECT * FROM lanes WHERE id = :id")
    suspend fun getById(id: String): LaneEntity?

    @Query("SELECT * FROM lanes WHERE caseId = :caseId ORDER BY ordinal")
    suspend fun getByCase(caseId: String): List<LaneEntity>

    @Query("SELECT * FROM lanes WHERE caseId = :caseId ORDER BY ordinal")
    fun observeByCase(caseId: String): Flow<List<LaneEntity>>

    /** Sets a lane's status; [rulingId] names the ruling that struck it (null when restored or struck by a guard). */
    @Query("UPDATE lanes SET status = :status, struckByRulingId = :rulingId WHERE id = :id")
    suspend fun setStatus(id: String, status: String, rulingId: String?)

    /** Restores every lane of a case to ACTIVE, as when its rulings are cleared. */
    @Query("UPDATE lanes SET status = 'ACTIVE', struckByRulingId = NULL WHERE caseId = :caseId")
    suspend fun resetStatuses(caseId: String)
}
