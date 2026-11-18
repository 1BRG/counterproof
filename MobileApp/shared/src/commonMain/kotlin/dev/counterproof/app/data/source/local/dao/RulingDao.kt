package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import dev.counterproof.app.data.source.local.entity.RulingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RulingDao {
    @Upsert
    suspend fun upsert(entity: RulingEntity)

    @Query("SELECT * FROM rulings WHERE id = :id")
    suspend fun getById(id: String): RulingEntity?

    @Query("SELECT * FROM rulings WHERE caseId = :caseId ORDER BY decidedAt, id")
    suspend fun getByCase(caseId: String): List<RulingEntity>

    @Query("SELECT * FROM rulings WHERE caseId = :caseId ORDER BY decidedAt, id")
    fun observeByCase(caseId: String): Flow<List<RulingEntity>>

    @Query("DELETE FROM rulings WHERE caseId = :caseId")
    suspend fun deleteByCase(caseId: String)
}
