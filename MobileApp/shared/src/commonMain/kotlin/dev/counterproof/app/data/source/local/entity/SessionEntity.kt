package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.FamilyStat
import dev.counterproof.app.domain.model.SessionOutcome

@Entity(tableName = "sessions", indices = [Index("caseId"), Index("actorId")])
data class SessionEntity(
    @PrimaryKey val id: String,
    val caseId: String,
    /** HUMAN, PROBER, AGENT */
    val actorKind: String,
    /** "me", "scatter", "adversary:<model>" */
    val actorId: String,
    val seed: Long,
    /** android, desktop-jvm */
    val platform: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    /** WITNESS, ABANDONED, BUDGET */
    val outcome: String? = null,
    val score: Double? = null,
    val probesTotal: Int = 0,
    val probesValid: Int = 0,
    val revealsUsed: Int = 0,
    val efficiency: Int? = null,
    val ratingBefore: Double? = null,
    val ratingAfter: Double? = null,
)

/** One row of `SessionDao.observeFamilyStats`. */
data class FamilyStatRow(
    val family: String,
    val played: Int,
    val won: Int,
    val meanEfficiency: Double?,
)

fun SessionEntity.toModel(): BenchSession = BenchSession(
    id = id,
    caseId = caseId,
    actorKind = Columns.enumOr(actorKind, ActorKind.HUMAN),
    actorId = actorId,
    seed = seed,
    platform = platform,
    startedAt = startedAt,
    endedAt = endedAt,
    outcome = Columns.enumOrNull<SessionOutcome>(outcome),
    score = score,
    probesTotal = probesTotal,
    probesValid = probesValid,
    revealsUsed = revealsUsed,
    efficiency = efficiency,
    ratingBefore = ratingBefore,
    ratingAfter = ratingAfter,
)

fun BenchSession.toEntity(): SessionEntity = SessionEntity(
    id = id,
    caseId = caseId,
    actorKind = actorKind.name,
    actorId = actorId,
    seed = seed,
    platform = platform,
    startedAt = startedAt,
    endedAt = endedAt,
    outcome = outcome?.name,
    score = score,
    probesTotal = probesTotal,
    probesValid = probesValid,
    revealsUsed = revealsUsed,
    efficiency = efficiency,
    ratingBefore = ratingBefore,
    ratingAfter = ratingAfter,
)

fun FamilyStatRow.toModel(): FamilyStat = FamilyStat(family = family, played = played, won = won, meanEfficiency = meanEfficiency)
