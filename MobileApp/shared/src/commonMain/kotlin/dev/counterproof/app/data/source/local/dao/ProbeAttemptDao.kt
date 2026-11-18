package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import dev.counterproof.app.data.source.local.entity.ProbeAttemptEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProbeAttemptDao {
    @Upsert
    suspend fun upsert(entity: ProbeAttemptEntity)

    @Query("SELECT * FROM probe_attempts WHERE id = :id")
    suspend fun getById(id: String): ProbeAttemptEntity?

    @Query("SELECT * FROM probe_attempts WHERE sessionId = :sessionId ORDER BY ordinal")
    suspend fun getBySession(sessionId: String): List<ProbeAttemptEntity>

    @Query("SELECT * FROM probe_attempts WHERE sessionId = :sessionId ORDER BY ordinal")
    fun observeBySession(sessionId: String): Flow<List<ProbeAttemptEntity>>

    @Query("UPDATE probe_attempts SET grade = :grade WHERE id = :id")
    suspend fun setGrade(id: String, grade: String?)
}
