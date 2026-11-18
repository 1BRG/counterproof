package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import dev.counterproof.app.data.source.local.entity.DistilledSuiteEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DistilledSuiteDao {
    @Upsert
    suspend fun upsert(entity: DistilledSuiteEntity)

    @Query("SELECT * FROM distilled_suites WHERE id = :id")
    suspend fun getById(id: String): DistilledSuiteEntity?

    @Query("SELECT * FROM distilled_suites WHERE caseId = :caseId ORDER BY createdAt DESC, id LIMIT 1")
    suspend fun latestForCase(caseId: String): DistilledSuiteEntity?

    @Query("SELECT * FROM distilled_suites ORDER BY createdAt DESC, id")
    fun observeAll(): Flow<List<DistilledSuiteEntity>>
}
