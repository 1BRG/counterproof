package dev.counterproof.app.data.telemetry

import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder

/**
 * One line of a telemetry export (blueprint Section 5.4). [ts] is ISO-8601 UTC (`2026-11-28T14:03:11Z`), [platform]
 * is `android` or `desktop-jvm` (the capsule platform names), [vm] is `Kite.VM_VERSION` and [data] the event's payload.
 */
@Serializable
data class TelemetryEnvelope(
    val v: Int = VERSION,
    val seq: Long,
    val ts: String,
    val participant: String,
    val platform: String,
    val app: String,
    val vm: Int,
    val session: String? = null,
    val case: String? = null,
    val type: String,
    val data: JsonObject,
) {
    companion object {
        const val VERSION = 1
    }
}

/** The twenty event types of blueprint Section 5.4 (`import.completed` is written by the desktop importer, Epic 12B). */
object TelemetryEvents {
    const val CONSENT_CHANGED = "consent.changed"
    const val CASE_OPENED = "case.opened"
    const val PROBE_COMMITTED = "probe.committed"
    const val REVEAL_USED = "reveal.used"
    const val WITNESS_FOUND = "witness.found"
    const val REDUCE_COMPLETED = "reduce.completed"
    const val SESSION_CONCLUDED = "session.concluded"
    const val FUZZ_FINISHED = "fuzz.finished"
    const val RULING_DECIDED = "ruling.decided"
    const val GUARD_VIOLATION = "guard.violation"
    const val SUITE_DISTILLED = "suite.distilled"
    const val TUNNEL_FIT = "tunnel.fit"
    const val PROBER_SESSION = "prober.session"
    const val BOUT_FINISHED = "bout.finished"
    const val AGENT_RUN = "agent.run"
    const val AGENT_TOOL = "agent.tool"
    const val REPLAY_VIEWED = "replay.viewed"
    const val CAPSULE_SEALED = "capsule.sealed"
    const val CAPSULE_VERIFIED = "capsule.verified"
    const val IMPORT_COMPLETED = "import.completed"

    /** Every type, in the order of the blueprint's table. */
    val ALL: List<String> = listOf(
        CONSENT_CHANGED, CASE_OPENED, PROBE_COMMITTED, REVEAL_USED, WITNESS_FOUND, REDUCE_COMPLETED, SESSION_CONCLUDED,
        FUZZ_FINISHED, RULING_DECIDED, GUARD_VIOLATION, SUITE_DISTILLED, TUNNEL_FIT, PROBER_SESSION, BOUT_FINISHED,
        AGENT_RUN, AGENT_TOOL, REPLAY_VIEWED, CAPSULE_SEALED, CAPSULE_VERIFIED, IMPORT_COMPLETED,
    )
}

/** The JSON of telemetry envelopes and payloads: defaults written (`"v":1`), null session and case left out. */
object TelemetryJson {
    val json: Json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = true
    }

    fun encode(envelope: TelemetryEnvelope): String = json.encodeToString(TelemetryEnvelope.serializer(), envelope)

    fun decode(line: String): TelemetryEnvelope = json.decodeFromString(TelemetryEnvelope.serializer(), line)
}

/** Puts [probe] under [key] as the probe JSON the capsules use (`{"values":[{"type":"ints","values":[3,9,9]}]}`). */
fun JsonObjectBuilder.putProbe(key: String, probe: Probe) {
    put(key, ProbeJson.json.encodeToJsonElement(Probe.serializer(), probe))
}

/** Puts [guard] under [key] as its manifest JSON (`{"type":"order-insensitive","param":"xs"}`). */
fun JsonObjectBuilder.putGuard(key: String, guard: Guard) {
    put(key, ProbeJson.json.encodeToJsonElement(Guard.serializer(), guard))
}

/** Puts [recipe] under [key] (family, size, seed and the defaults probe). */
fun JsonObjectBuilder.putRecipe(key: String, recipe: ProbeRecipe) {
    put(key, ProbeJson.json.encodeToJsonElement(ProbeRecipe.serializer(), recipe))
}

/**
 * Pure-Kotlin UTC formatting for telemetry (no `java.*`, no time-zone database): ISO-8601 timestamps and the export
 * file stamp. Uses the proleptic Gregorian calendar (Howard Hinnant's `civil_from_days`).
 */
object TelemetryTime {
    private const val MILLIS_PER_SECOND = 1_000L
    private const val SECONDS_PER_DAY = 86_400L

    /** `2026-11-28T14:03:11Z` (whole seconds, UTC). */
    fun isoUtc(epochMillis: Long): String {
        val (date, seconds) = split(epochMillis)
        val (y, m, d) = date
        return "${pad(y, 4)}-${pad(m, 2)}-${pad(d, 2)}T${pad(seconds / 3600, 2)}:${pad(seconds / 60 % 60, 2)}:${pad(seconds % 60, 2)}Z"
    }

    /** `20261128-1403` (UTC), the time part of an export file name. */
    fun fileStamp(epochMillis: Long): String {
        val (date, seconds) = split(epochMillis)
        val (y, m, d) = date
        return "${pad(y, 4)}${pad(m, 2)}${pad(d, 2)}-${pad(seconds / 3600, 2)}${pad(seconds / 60 % 60, 2)}"
    }

    /**
     * Parses an ISO-8601 UTC timestamp back to epoch millis: `2026-11-28T14:03:11Z`, with optional fractional seconds
     * (`.5`, `.123`, extra digits truncated) and `Z`, `+00:00` or `-00:00` as the zone. Null for anything else
     * (other offsets, out-of-range fields, a missing zone).
     */
    fun parseIsoUtc(text: String): Long? {
        val match = ISO_UTC.matchEntire(text.trim()) ?: return null
        val g = match.groupValues
        val year = g[1].toLong()
        val month = g[2].toLong()
        val day = g[3].toLong()
        val hour = g[4].toLong()
        val minute = g[5].toLong()
        val second = g[6].toLong()
        if (month !in 1..12 || day < 1 || day > daysInMonth(year, month) || hour > 23 || minute > 59 || second > 59) return null
        val millis = g[7].take(3).padEnd(3, '0').ifEmpty { "000" }.toLong()
        val days = daysFromCivil(year, month, day)
        return ((days * SECONDS_PER_DAY + hour * 3600 + minute * 60 + second) * MILLIS_PER_SECOND) + millis
    }

    private val ISO_UTC = Regex("""(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.(\d{1,9}))?(?:Z|[+-]00:?00)""")

    private fun isLeap(year: Long): Boolean = (year % 4 == 0L && year % 100 != 0L) || year % 400 == 0L

    private fun daysInMonth(year: Long, month: Long): Long = when (month) {
        2L -> if (isLeap(year)) 29 else 28
        4L, 6L, 9L, 11L -> 30
        else -> 31
    }

    /** Days since 1970-01-01 of a proleptic Gregorian date (Howard Hinnant's `days_from_civil`). */
    internal fun daysFromCivil(year: Long, month: Long, day: Long): Long {
        val y = if (month <= 2) year - 1 else year
        val era = y.floorDiv(400)
        val yoe = y - era * 400
        val mp = if (month > 2) month - 3 else month + 9
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    /** The civil date of [epochMillis] and the seconds into that UTC day. */
    private fun split(epochMillis: Long): Pair<Triple<Long, Long, Long>, Long> {
        val totalSeconds = epochMillis.floorDiv(MILLIS_PER_SECOND)
        val days = totalSeconds.floorDiv(SECONDS_PER_DAY)
        val secondsOfDay = totalSeconds - days * SECONDS_PER_DAY
        return civilFromDays(days) to secondsOfDay
    }

    /** Year, month (1..12) and day (1..31) of [days] since 1970-01-01. */
    internal fun civilFromDays(days: Long): Triple<Long, Long, Long> {
        val z = days + 719_468
        val era = z.floorDiv(146_097)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        return Triple(y, m, d)
    }

    private fun pad(value: Long, width: Int): String = value.toString().padStart(width, '0')
}
