package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import dev.counterproof.app.data.source.local.entity.AgentRunEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentRunDao {
    @Upsert
    suspend fun upsert(entity: AgentRunEntity)

    @Query("SELECT * FROM agent_runs WHERE id = :id")
    suspend fun getById(id: String): AgentRunEntity?

    @Query("SELECT * FROM agent_runs ORDER BY startedAt DESC, id")
    fun observeAll(): Flow<List<AgentRunEntity>>

    @Query("SELECT * FROM agent_runs WHERE caseId = :caseId ORDER BY startedAt DESC, id")
    fun observeByCase(caseId: String): Flow<List<AgentRunEntity>>

    @Query("SELECT COUNT(*) FROM agent_runs WHERE bundled = 1")
    suspend fun countBundled(): Int
}
