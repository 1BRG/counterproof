package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import dev.counterproof.app.data.source.local.entity.TunnelRunEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TunnelRunDao {
    @Upsert
    suspend fun upsert(entity: TunnelRunEntity)

    @Query("SELECT * FROM tunnel_runs WHERE id = :id")
    suspend fun getById(id: String): TunnelRunEntity?

    @Query("SELECT * FROM tunnel_runs WHERE caseId = :caseId ORDER BY createdAt DESC, id")
    fun observeByCase(caseId: String): Flow<List<TunnelRunEntity>>
}
