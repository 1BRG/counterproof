package dev.counterproof.app.domain.model

/**
 * One stored telemetry event as the Telemetry screen shows it (blueprint Section 5.4). [payloadJson] is the event's
 * `data` object; [importedFrom] is the source file name of a row brought in by the desktop importer (Epic 12B).
 */
data class TelemetryRecord(
    val seq: Long,
    val type: String,
    val at: Long,
    val participant: String,
    val sessionId: String? = null,
    val caseId: String? = null,
    val payloadJson: String,
    val exported: Boolean = false,
    val importedFrom: String? = null,
)

/** How many stored events have [type]. */
data class TelemetryTypeCount(val type: String, val count: Int)
