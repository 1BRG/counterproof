package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import dev.counterproof.app.data.telemetry.ImportOriginCodec
import dev.counterproof.app.domain.model.TelemetryRecord
import dev.counterproof.app.domain.model.TelemetryTypeCount

/** One opt-in telemetry event (blueprint Section 5.4). Written only by `TelemetryLogger` and the desktop importer. */
@Entity(tableName = "telemetry_events", indices = [Index("exported"), Index("sessionId")])
data class TelemetryEventEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val type: String,
    val at: Long,
    val participant: String,
    val sessionId: String? = null,
    val caseId: String? = null,
    val payloadJson: String,
    val exported: Boolean = false,
    /** Source of rows brought in by the desktop importer: `ImportOriginCodec` (file name, source seq, platform). */
    val importedFrom: String? = null,
)

/** One row of `TelemetryEventDao.countByType`. */
data class TypeCountRow(val type: String, val count: Int)

fun TelemetryEventEntity.toModel(): TelemetryRecord {
    val origin = ImportOriginCodec.decode(importedFrom)
    return TelemetryRecord(
        seq = seq,
        type = type,
        at = at,
        participant = participant,
        sessionId = sessionId,
        caseId = caseId,
        payloadJson = payloadJson,
        exported = exported,
        importedFrom = origin?.fileName,
        originSeq = origin?.sourceSeq,
        originPlatform = origin?.platform,
    )
}

fun TypeCountRow.toModel(): TelemetryTypeCount = TelemetryTypeCount(type, count)
