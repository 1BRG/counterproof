package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import dev.counterproof.app.data.source.local.entity.CapsuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CapsuleDao {
    @Upsert
    suspend fun upsert(entity: CapsuleEntity)

    @Query("SELECT * FROM capsules WHERE id = :id")
    suspend fun getById(id: String): CapsuleEntity?

    /** Newest first. */
    @Query("SELECT * FROM capsules ORDER BY createdAt DESC, id")
    fun observeAll(): Flow<List<CapsuleEntity>>

    @Query("SELECT * FROM capsules WHERE token = :token LIMIT 1")
    suspend fun findByToken(token: String): CapsuleEntity?
}
