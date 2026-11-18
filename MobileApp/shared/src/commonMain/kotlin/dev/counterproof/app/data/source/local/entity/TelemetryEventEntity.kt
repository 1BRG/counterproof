package dev.counterproof.app.data.source.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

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
    /** Source file name for rows brought in by the desktop importer. */
    val importedFrom: String? = null,
)

/** One row of `TelemetryEventDao.countByType`. */
data class TypeCountRow(val type: String, val count: Int)
