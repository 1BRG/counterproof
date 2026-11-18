package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.ProbeAttempt
import dev.counterproof.app.engine.probe.ProbeJson

@Entity(tableName = "probe_attempts", indices = [Index("sessionId")])
data class ProbeAttemptEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val ordinal: Int,
    /** The probe as written by `ProbeJson`. */
    val probeJson: String,
    val valid: Boolean,
    val split: Boolean,
    val proximity: Float,
    val gateIndex: Int,
    val gateCount: Int,
    val pathSignature: Long,
    val elements: Int,
    /** Filled by `ConcludeSessionUseCase`. */
    val grade: String? = null,
    val viaBrush: String? = null,
    val thinkMillis: Long,
    val createdAt: Long,
)

fun ProbeAttemptEntity.toModel(): ProbeAttempt = ProbeAttempt(
    id = id,
    sessionId = sessionId,
    ordinal = ordinal,
    probe = ProbeJson.decode(probeJson),
    valid = valid,
    split = split,
    proximity = proximity,
    gateIndex = gateIndex,
    gateCount = gateCount,
    pathSignature = pathSignature,
    elements = elements,
    grade = grade,
    viaBrush = viaBrush,
    thinkMillis = thinkMillis,
    createdAt = createdAt,
)

fun ProbeAttempt.toEntity(): ProbeAttemptEntity = ProbeAttemptEntity(
    id = id,
    sessionId = sessionId,
    ordinal = ordinal,
    probeJson = ProbeJson.encode(probe),
    valid = valid,
    split = split,
    proximity = proximity,
    gateIndex = gateIndex,
    gateCount = gateCount,
    pathSignature = pathSignature,
    elements = elements,
    grade = grade,
    viaBrush = viaBrush,
    thinkMillis = thinkMillis,
    createdAt = createdAt,
)
