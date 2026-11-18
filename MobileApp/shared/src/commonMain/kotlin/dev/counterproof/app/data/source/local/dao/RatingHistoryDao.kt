package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import dev.counterproof.app.data.source.local.entity.RatingHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RatingHistoryDao {
    /** Appends a row and returns its `seq`. */
    @Insert
    suspend fun insert(row: RatingHistoryEntity): Long

    @Query("SELECT * FROM rating_history WHERE actorId = :actorId ORDER BY seq")
    fun observe(actorId: String): Flow<List<RatingHistoryEntity>>

    @Query("SELECT * FROM rating_history WHERE actorId = :actorId ORDER BY seq DESC LIMIT 1")
    suspend fun latest(actorId: String): RatingHistoryEntity?
}
