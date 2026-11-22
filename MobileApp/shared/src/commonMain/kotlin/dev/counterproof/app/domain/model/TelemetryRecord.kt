package dev.counterproof.app.domain.model

/**
 * One stored telemetry event as the Telemetry screen shows it (blueprint Section 5.4). [payloadJson] is the event's
 * `data` object; [importedFrom] is the source file name of a row brought in by the desktop importer (Epic 12B), with
 * its `seq` on the source device ([originSeq]) and that device's platform ([originPlatform]) when known.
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
    val originSeq: Long? = null,
    val originPlatform: String? = null,
) {
    val isImported: Boolean get() = importedFrom != null
}

/** How many stored events have [type]. */
data class TelemetryTypeCount(val type: String, val count: Int)
