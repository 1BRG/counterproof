package dev.counterproof.app.fixtures

import dev.counterproof.app.data.corpus.PortableCase
import dev.counterproof.app.data.telemetry.TelemetryEnvelope
import dev.counterproof.app.data.telemetry.TelemetryJson
import dev.counterproof.app.domain.model.TelemetryRecord
import dev.counterproof.app.engine.casefile.CaseJson
import dev.counterproof.app.engine.casefile.CaseManifest
import dev.counterproof.app.engine.casefile.CaseSpec
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject

/** JSONL lines for the desktop importers and stored rows for the thesis summary (Epic 12B tests). */
object ImportFixtures {
    /** One dataset line: [spec] as a [PortableCase], its manifest changed by [edit] and its lane sources by [sources]. */
    fun portableLine(
        spec: CaseSpec,
        sources: (List<String>) -> List<String> = { it },
        contract: String = spec.contractSource,
        edit: (CaseManifest) -> CaseManifest = { it },
    ): String = CaseJson.json.encodeToString(PortableCase.serializer(), PortableCase(edit(spec.manifest), contract, sources(spec.laneSources)))

    /** One telemetry export line. */
    fun envelopeLine(
        seq: Long,
        participant: String,
        type: String,
        platform: String = "android",
        ts: String = "2026-11-28T14:03:11Z",
        session: String? = null,
        case: String? = null,
        data: JsonObjectBuilder.() -> Unit = {},
    ): String = TelemetryJson.encode(
        TelemetryEnvelope(seq = seq, ts = ts, participant = participant, platform = platform, app = "1.0.0", vm = 1, session = session, case = case, type = type, data = buildJsonObject(data)),
    )

    /**
     * A stored row as the repository returns it: own when [file] is null, else imported from [file] with source [seq]
     * and [platform].
     */
    fun record(
        seq: Long,
        participant: String,
        type: String,
        case: String? = null,
        session: String? = null,
        file: String? = null,
        platform: String? = null,
        data: JsonObjectBuilder.() -> Unit = {},
    ): TelemetryRecord = TelemetryRecord(
        seq = seq,
        type = type,
        at = 1_795_874_591_000L + seq,
        participant = participant,
        sessionId = session,
        caseId = case,
        payloadJson = buildJsonObject(data).toString(),
        exported = file != null,
        importedFrom = file,
        originSeq = if (file != null) seq else null,
        originPlatform = if (file != null) platform else null,
    )
}
