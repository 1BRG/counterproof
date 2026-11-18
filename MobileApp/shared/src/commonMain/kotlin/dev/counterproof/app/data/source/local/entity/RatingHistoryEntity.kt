package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.RatingHistoryEntry
import dev.counterproof.app.domain.model.RatingSnapshot

/** One point of an actor's rating history, appended by `RatingRepository` on every change. */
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

fun RatingHistoryEntity.toModel(): RatingHistoryEntry = RatingHistoryEntry(seq, actorId, toSnapshot(), sessionId, at)

/** A new row ([RatingHistoryEntry.seq] 0 lets Room assign the next one). */
fun RatingHistoryEntry.toEntity(): RatingHistoryEntity = RatingHistoryEntity(
    seq = seq,
    actorId = actorId,
    rating = rating.rating,
    deviation = rating.deviation,
    volatility = rating.volatility,
    sessionId = sessionId,
    at = at,
)
