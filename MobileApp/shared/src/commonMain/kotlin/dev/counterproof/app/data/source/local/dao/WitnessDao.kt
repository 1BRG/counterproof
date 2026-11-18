package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import dev.counterproof.app.data.source.local.entity.WitnessEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WitnessDao {
    @Upsert
    suspend fun upsert(entity: WitnessEntity)

    @Query("SELECT * FROM witnesses WHERE id = :id")
    suspend fun getById(id: String): WitnessEntity?

    @Query("SELECT * FROM witnesses WHERE caseId = :caseId ORDER BY createdAt DESC, id")
    fun observeByCase(caseId: String): Flow<List<WitnessEntity>>

    @Query("SELECT * FROM witnesses WHERE sessionId = :sessionId ORDER BY createdAt DESC, id")
    suspend fun getBySession(sessionId: String): List<WitnessEntity>

    /** The most recent reduced (minimal) witness of a case, or null. */
    @Query("SELECT * FROM witnesses WHERE caseId = :caseId AND isMinimal = 1 ORDER BY createdAt DESC, id LIMIT 1")
    suspend fun minimalForCase(caseId: String): WitnessEntity?
}
