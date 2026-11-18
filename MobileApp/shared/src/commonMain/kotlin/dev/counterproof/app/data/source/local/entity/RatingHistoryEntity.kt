package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.RatingSnapshot

/** One point of an actor's rating history, appended by `RatingRepository` on every change (Epic 7). */
@Entity(tableName = "rating_history", indices = [Index("actorId")])
data class RatingHistoryEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val actorId: String,
    val rating: Double,
    val deviation: Double,
    val volatility: Double,
    val sessionId: String?,
    val at: Long,
)

fun RatingHistoryEntity.toSnapshot(): RatingSnapshot = RatingSnapshot(rating, deviation, volatility)
