package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/** One Wind Tunnel sweep. Its domain model and mappers arrive with `TunnelRepository` (Epic 9). */
@Entity(tableName = "tunnel_runs", indices = [Index("caseId")])
data class TunnelRunEntity(
    @PrimaryKey val id: String,
    val caseId: String,
    val laneOrdinal: Int,
    val family: String,
    val seed: Long,
    val pointsJson: String,
    val fittedClass: String?,
    val runnerUpClass: String?,
    val confident: Boolean,
    val exponent: Double?,
    val r2: Double?,
    val overBudgetAtN: Int?,
    val createdAt: Long,
)
