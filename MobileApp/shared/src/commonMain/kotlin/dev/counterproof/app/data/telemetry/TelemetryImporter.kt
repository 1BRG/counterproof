package dev.counterproof.app.data.telemetry

import dev.counterproof.app.data.source.local.dao.TelemetryEventDao
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException

/** One picked JSONL file, read in memory: its display [fileName] and its whole [content]. */
data class ImportFileInput(val fileName: String, val content: String)

/**
 * What one file of a telemetry import did: [accepted] rows stored, [duplicates] already stored (or earlier in the same
 * import) on `(participant, seq)`, [rejected] lines that are not v1 envelopes. [firstReasons] holds up to
 * [TelemetryImporter.MAX_REASONS] rejection reasons (`line 3: not JSON`).
 */
data class TelemetryImportFileResult(
    val fileName: String,
    val accepted: Int,
    val duplicates: Int,
    val rejected: Int,
    val firstReasons: List<String> = emptyList(),
)

/** Every file of one telemetry import and the totals. */
data class TelemetryImportReport(
    val files: List<TelemetryImportFileResult>,
    val accepted: Int,
    val duplicates: Int,
    val rejected: Int,
)

/**
 * The desktop multi-device telemetry importer (blueprint Section 5.4, P1). Each non-blank line of each file must be a
 * [TelemetryEnvelope] with `v == 1`, a participant, a type, `seq > 0` and an ISO-8601 UTC `ts`; anything else is
 * rejected with a reason. Lines are deduplicated on `(participant, seq)` against every stored row (own rows by their
 * local `seq`, imported rows by their source `seq`) and against earlier lines of the same import; duplicates are counted
 * apart from rejections.
 *
 * Accepted rows are inserted in one batch with `exported = true` and `importedFrom` = [ImportOriginCodec] (file name,
 * source `seq`, source platform), so they are never exported again and never pending. The payload is stored exactly as
 * exported. Logs one `import.completed` (`kind = telemetry`, `accepted`, `rejected`, `duplicates`) per import. Parsing
 * runs on [dispatcher]; database failures propagate.
 */
class TelemetryImporter(
    private val dao: TelemetryEventDao,
    private val dispatcher: CoroutineDispatcher,
    private val telemetry: TelemetryLogger = TelemetryLogger.NoOp,
) {
    suspend fun import(files: List<ImportFileInput>): TelemetryImportReport {
        val stored = dao.allOrdered()
        val (report, rows) = withContext(dispatcher) { parse(files, stored) }
        if (rows.isNotEmpty()) dao.insertAll(rows)
        telemetry.log(TelemetryEvents.IMPORT_COMPLETED) {
            put("kind", KIND)
            put("accepted", report.accepted)
            put("rejected", report.rejected)
            put("duplicates", report.duplicates)
        }
        return report
    }

    private fun parse(files: List<ImportFileInput>, stored: List<TelemetryEventEntity>): Pair<TelemetryImportReport, List<TelemetryEventEntity>> {
        val seen = HashSet<Pair<String, Long>>(stored.size * 2)
        for (row in stored) {
            val origin = ImportOriginCodec.decode(row.importedFrom)
            when {
                origin == null -> seen += row.participant to row.seq
                origin.sourceSeq != null -> seen += row.participant to origin.sourceSeq
            }
        }
        val rows = ArrayList<TelemetryEventEntity>()
        val results = files.map { file ->
            val name = ImportOriginCodec.cleanFileName(file.fileName)
            var accepted = 0
            var duplicates = 0
            var rejected = 0
            val reasons = ArrayList<String>()
            for ((index, raw) in file.content.lineSequence().withIndex()) {
                val line = raw.trim().removePrefix(BOM)
                if (line.isEmpty()) continue
                when (val r = read(line)) {
                    is Line.Bad -> {
                        rejected++
                        if (reasons.size < MAX_REASONS) reasons += "line ${index + 1}: ${r.reason}"
                    }

                    is Line.Good -> {
                        val e = r.envelope
                        if (!seen.add(e.participant to e.seq)) {
                            duplicates++
                        } else {
                            accepted++
                            rows += TelemetryEventEntity(
                                type = e.type,
                                at = r.at,
                                participant = e.participant,
                                sessionId = e.session,
                                caseId = e.case,
                                payloadJson = e.data.toString(),
                                exported = true,
                                importedFrom = ImportOriginCodec.encode(ImportOrigin(name, e.seq, e.platform)),
                            )
                        }
                    }
                }
            }
            TelemetryImportFileResult(name, accepted, duplicates, rejected, reasons)
        }
        val report = TelemetryImportReport(results, results.sumOf { it.accepted }, results.sumOf { it.duplicates }, results.sumOf { it.rejected })
        return report to rows
    }

    private sealed interface Line {
        data class Good(val envelope: TelemetryEnvelope, val at: Long) : Line

        data class Bad(val reason: String) : Line
    }

    private fun read(line: String): Line {
        val e = try {
            TelemetryJson.decode(line)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SerializationException) {
            return Line.Bad(NOT_AN_ENVELOPE)
        } catch (e: IllegalArgumentException) {
            return Line.Bad(NOT_AN_ENVELOPE)
        }
        if (e.v != TelemetryEnvelope.VERSION) return Line.Bad("unsupported version ${e.v}")
        if (e.participant.isBlank()) return Line.Bad("no participant")
        if (e.type.isBlank()) return Line.Bad("no type")
        if (e.seq <= 0) return Line.Bad("seq must be positive")
        val at = TelemetryTime.parseIsoUtc(e.ts) ?: return Line.Bad("ts is not ISO-8601 UTC")
        return Line.Good(e, at)
    }

    companion object {
        const val KIND = "telemetry"
        const val MAX_REASONS = 5
        const val NOT_AN_ENVELOPE = "malformed JSON or not a telemetry envelope"
        private const val BOM = "\uFEFF"
    }
}
