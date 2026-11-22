package dev.counterproof.app.data.telemetry

import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.local.dao.TelemetryEventDao
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * One export: the suggested [fileName], the JSONL [text] (one [TelemetryEnvelope] per line, ordered by `seq`), the
 * largest exported [maxSeq] (0 when empty) and the number of lines [count].
 */
data class ExportBundle(val fileName: String, val text: String, val maxSeq: Long, val count: Int) {
    val isEmpty: Boolean get() = count == 0
}

/**
 * Builds JSONL exports of this device's own telemetry (blueprint Section 5.4). Rows brought in by the desktop importer
 * are never exported again. [platform] is `android` or `desktop-jvm` (the capsule platform names, so exports, capsules
 * and the thesis CSVs agree); [appVersion] is the app's version string.
 */
class TelemetryExporter(
    private val dao: TelemetryEventDao,
    private val settings: SettingsRepository,
    private val appVersion: String,
    private val platform: String,
    private val clock: () -> Long = ::nowEpochMillis,
) {
    /**
     * [onlyPending] exports the rows not exported yet; otherwise every own row. Nothing is marked: call [markExported]
     * with [ExportBundle.maxSeq] once the file was saved.
     */
    suspend fun build(onlyPending: Boolean): ExportBundle {
        val rows = if (onlyPending) dao.pending(Int.MAX_VALUE) else dao.allOrdered().filter { it.importedFrom == null }
        val ordered = rows.sortedBy { it.seq }
        val text = buildString {
            for (row in ordered) append(TelemetryJson.encode(envelopeOf(row))).append('\n')
        }
        val participant = settings.current().participantId.ifBlank { ordered.lastOrNull()?.participant.orEmpty() }
        return ExportBundle(fileName(participant, clock()), text, ordered.lastOrNull()?.seq ?: 0L, ordered.size)
    }

    /** Marks every own row up to [maxSeq] as exported. Call only after the file was written. */
    suspend fun markExported(maxSeq: Long) {
        if (maxSeq > 0) dao.markExported(maxSeq)
    }

    /** The envelope of one stored row; a payload that is not a JSON object exports as `{}`. */
    fun envelopeOf(row: TelemetryEventEntity): TelemetryEnvelope = TelemetryEnvelope(
        seq = row.seq,
        ts = TelemetryTime.isoUtc(row.at),
        participant = row.participant,
        platform = platform,
        app = appVersion,
        vm = Kite.VM_VERSION,
        session = row.sessionId,
        case = row.caseId,
        type = row.type,
        data = payloadOf(row.payloadJson),
    )

    companion object {
        const val EXTENSION = "jsonl"
        private const val FALLBACK_PARTICIPANT = "anonymous"

        /** `counterproof-<first 8 of participant>-<yyyyMMdd-HHmm>.jsonl` (UTC); `anonymous` without a participant. */
        fun fileName(participant: String, epochMillis: Long): String {
            val id = participant.filter { it.isLetterOrDigit() }.take(8).ifEmpty { FALLBACK_PARTICIPANT }
            return "counterproof-$id-${TelemetryTime.fileStamp(epochMillis)}.$EXTENSION"
        }

        fun payloadOf(json: String): JsonObject = try {
            Json.parseToJsonElement(json).jsonObject
        } catch (e: IllegalArgumentException) {
            JsonObject(emptyMap())
        }
    }
}
