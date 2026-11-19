package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.domain.model.TunnelRun
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.engine.tunnel.SweepPoint
import kotlinx.serialization.builtins.ListSerializer

/** One Wind Tunnel sweep; `pointsJson` is the [SweepPoint] list as JSON, classes are stored by name. */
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

private val sweepPoints = ListSerializer(SweepPoint.serializer())

/** The sweep points of a `pointsJson` column; a malformed column decodes to no points. */
internal fun decodeSweepPoints(text: String): List<SweepPoint> = runCatching { ProbeJson.json.decodeFromString(sweepPoints, text) }.getOrDefault(emptyList())

internal fun encodeSweepPoints(points: List<SweepPoint>): String = ProbeJson.json.encodeToString(sweepPoints, points)

fun TunnelRunEntity.toModel(): TunnelRun = TunnelRun(
    id = id,
    caseId = caseId,
    laneOrdinal = laneOrdinal,
    family = family,
    seed = seed,
    points = decodeSweepPoints(pointsJson),
    fittedClass = Columns.enumOrNull<ComplexityClass>(fittedClass),
    runnerUpClass = Columns.enumOrNull<ComplexityClass>(runnerUpClass),
    confident = confident,
    exponent = exponent,
    r2 = r2,
    overBudgetAtN = overBudgetAtN,
    createdAt = createdAt,
)

fun TunnelRun.toEntity(): TunnelRunEntity = TunnelRunEntity(
    id = id,
    caseId = caseId,
    laneOrdinal = laneOrdinal,
    family = family,
    seed = seed,
    pointsJson = encodeSweepPoints(points),
    fittedClass = fittedClass?.name,
    runnerUpClass = runnerUpClass?.name,
    confident = confident,
    exponent = exponent,
    r2 = r2,
    overBudgetAtN = overBudgetAtN,
    createdAt = createdAt,
)
