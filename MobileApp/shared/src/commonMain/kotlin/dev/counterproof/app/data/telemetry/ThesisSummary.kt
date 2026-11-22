package dev.counterproof.app.data.telemetry

import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.TelemetryRepository
import dev.counterproof.app.domain.model.TelemetryRecord
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeJson
import dev.counterproof.app.engine.probe.ProbeSize
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToLong

/**
 * The six thesis CSVs: [files] maps each name of [ThesisSummary.FILES] (in that order) to its text, [rowCounts] the data
 * rows of each (header excluded); [ownEvents] and [importedEvents] are the stored rows it was built from.
 */
data class ThesisSummaryBundle(
    val files: Map<String, String>,
    val rowCounts: Map<String, Int>,
    val ownEvents: Int,
    val importedEvents: Int,
)

/**
 * What the summary may need about a case that telemetry does not carry: its [claim] and [family] (when no `case.opened`
 * names them) and the stored Arbitrate truth of its lanes ([laneTruth], ordinal to `truthCorrect`).
 */
data class ThesisCaseFacts(val claim: String, val family: String, val laneTruth: Map<Int, Boolean> = emptyMap())

/**
 * Builds the six thesis CSVs of blueprint Section 5.4 from every stored telemetry row, own and imported (desktop, P1).
 * Pure and deterministic: [summarize] takes the rows and the case facts and returns the text, so it is tested without
 * a disk. CSVs are RFC 4180 (fields with `,` `"` CR or LF quoted, quotes doubled), LF line endings, a header line even
 * when empty, never `NaN` or `Infinity`. Rows follow (participant, source `seq`) unless a file says otherwise.
 *
 * Each row's participant is the envelope's; its platform is the source platform of an imported row, else
 * [localPlatform]; its `seq` is the source `seq` of an imported row, else the local one.
 *
 * - `sessions.csv`: one row per `session.concluded` (Bench, Tunnel, Bout and Arbitrate sessions). `claim` and `family` come from
 *   the participant's `case.opened` of that case, else anyone's, else the local case; `probesTotal`, `probesValid`,
 *   `elapsedMs` and `witnessElements` from the session's first `witness.found` (counts fall back to its
 *   `probe.committed` rows); `minimalElements` is the `toElements` of its last `reduce.completed`.
 * - `falsification_by_family.csv`: attempts per `(family, actor)`. Humans (`human`) are the `session.concluded` rows
 *   (found = outcome `WITNESS`, probes = `probesTotal`) except arbitrations (claim `ARBITRATE`, or a session with a
 *   `ruling.decided`): a ruling is not a falsification attempt, and consensus_quality measures it. Probers (their id)
 *   are the `prober.session` rows; agents (`adversary:<model>`) the **live** Adversary `agent.run` rows only
 *   (`replay = false`; a replay re-runs a recording and would count the same attempt twice), found = outcome
 *   `WITNESS`, probes = the `run_probe` `agent.tool` calls of that execution (same participant and `session` tag),
 *   else `toolCalls`. Rows exported before the tag existed fall back to the untagged `run_probe` calls of the
 *   participant on that case since its previous untagged `agent.run`. `successRate` = found / attempts;
 *   `medianProbes` is the median probes of the attempts that found a witness (midpoint average for an even count,
 *   empty when none did). Family `unknown` when no source names it. Ordered by family, then human, probers, agents,
 *   then actor.
 * - `rulings.csv`: one row per `ruling.decided`.
 * - `consensus_quality.csv`: per case with a ruling or a guard strike, ordered by case. `humanCorrectRate` is the share
 *   of judged rulings (`matchedTruth` set) that matched the truth. `majorityCorrectRate` is the share of rulings whose
 *   majority's correctness is known that had a correct majority: with the local lane truth, the majority block is
 *   correct when it holds every correct lane of the class (no correct lane in the class: never); without it, a BLOCK
 *   ruling that agreed with the majority has the majority's correctness (`matchedTruth`), and a correct BLOCK ruling
 *   against the majority proves the majority wrong; anything else is unknown. `lanesStruckCorrectly` sums over
 *   participants the distinct wrong lanes they struck: a ruling's `struckLanes`; for rows exported before that field,
 *   a BLOCK ruling strikes the class lanes outside the chosen block, NEITHER the whole class, BOTH none. A
 *   `guard.violation` strikes its `lane` (a lane struck twice counts once); with the
 *   local truth a lane counts when `truthCorrect == false`, without it every lane struck by a ruling that matched the
 *   truth counts (guard strikes need the truth).
 * - `agents.csv`: one row per `agent.run` (every agent, live and replay).
 * - `reduction.csv`: one row per `reduce.completed`.
 */
class ThesisSummary(
    private val telemetry: TelemetryRepository,
    private val cases: CaseRepository,
    private val localPlatform: String,
    private val dispatcher: CoroutineDispatcher,
) {
    suspend fun build(): ThesisSummaryBundle {
        val records = telemetry.allOrdered().getOrThrow()
        val facts = caseFacts(records)
        return withContext(dispatcher) { summarize(records, facts, localPlatform) }
    }

    private suspend fun caseFacts(records: List<TelemetryRecord>): Map<String, ThesisCaseFacts> {
        val arbitrated = records.filter { it.type == TelemetryEvents.RULING_DECIDED || it.type == TelemetryEvents.GUARD_VIOLATION }.mapNotNullTo(HashSet()) { it.caseId }
        return cases.getAll().getOrThrow().associate { case ->
            val truth = if (case.id in arbitrated) {
                cases.getLanes(case.id).getOrThrow().mapNotNull { lane -> lane.truthCorrect?.let { lane.ordinal to it } }.toMap()
            } else {
                emptyMap()
            }
            case.id to ThesisCaseFacts(case.claim.name, case.family, truth)
        }
    }

    companion object {
        const val SESSIONS = "sessions.csv"
        const val FALSIFICATION = "falsification_by_family.csv"
        const val RULINGS = "rulings.csv"
        const val CONSENSUS = "consensus_quality.csv"
        const val AGENTS = "agents.csv"
        const val REDUCTION = "reduction.csv"

        /** The six files, in write order. */
        val FILES: List<String> = listOf(SESSIONS, FALSIFICATION, RULINGS, CONSENSUS, AGENTS, REDUCTION)

        val HEADERS: Map<String, List<String>> = mapOf(
            SESSIONS to listOf("participant", "platform", "case", "claim", "family", "outcome", "probesTotal", "probesValid", "elapsedMs", "efficiency", "witnessElements", "minimalElements"),
            FALSIFICATION to listOf("family", "actor", "attempts", "found", "successRate", "medianProbes"),
            RULINGS to listOf("participant", "case", "questionIndex", "classKey", "decision", "agreedWithMajority", "matchedTruth", "thinkMs"),
            CONSENSUS to listOf("case", "questionsAsked", "majorityCorrectRate", "humanCorrectRate", "lanesStruckCorrectly"),
            AGENTS to listOf("agent", "provider", "model", "case", "replay", "outcome", "llmCalls", "toolCalls", "inputTokens", "outputTokens", "durationMs"),
            REDUCTION to listOf("case", "fromElements", "toElements", "evaluations", "minimal"),
        )

        const val HUMAN = "human"
        const val UNKNOWN_FAMILY = "unknown"
        private const val ADVERSARY = "adversary"
        private const val RUN_PROBE = "run_probe"
        private const val WITNESS = "WITNESS"
        private const val RATE_SCALE = 10_000L

        /** Builds every CSV from [records] (any order), the local [facts] by case id and this device's [localPlatform]. */
        fun summarize(records: List<TelemetryRecord>, facts: Map<String, ThesisCaseFacts>, localPlatform: String): ThesisSummaryBundle {
            val events = records.map { Event(it, localPlatform) }
                .sortedWith(compareBy<Event> { it.participant }.thenBy { it.sourceSeq }.thenBy { it.record.seq })
            val ctx = Context(events, facts)
            val rows = linkedMapOf(
                SESSIONS to ctx.sessions().map { it.cells },
                FALSIFICATION to ctx.falsification(),
                RULINGS to ctx.rulings(),
                CONSENSUS to ctx.consensus(),
                AGENTS to ctx.agents(),
                REDUCTION to ctx.reductions(),
            )
            val files = LinkedHashMap<String, String>()
            val counts = LinkedHashMap<String, Int>()
            for (name in FILES) {
                val body = rows.getValue(name)
                files[name] = csv(HEADERS.getValue(name), body)
                counts[name] = body.size
            }
            val imported = records.count { it.isImported }
            return ThesisSummaryBundle(files, counts, ownEvents = records.size - imported, importedEvents = imported)
        }

        /** One RFC 4180 field: quoted when it holds `,` `"` CR or LF, inner quotes doubled. */
        fun csvField(text: String): String = if (text.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + text.replace("\"", "\"\"") + "\""
        } else {
            text
        }

        /** A whole CSV: [header] then [rows], each line ended by LF. */
        fun csv(header: List<String>, rows: List<List<String>>): String = buildString {
            append(header.joinToString(",") { csvField(it) }).append('\n')
            for (row in rows) append(row.joinToString(",") { csvField(it) }).append('\n')
        }

        /** [value] with at most four decimals and no trailing zeros (`0.6667`, `0.5`, `1`); empty when not finite. */
        fun formatDecimal(value: Double): String {
            if (value.isNaN() || value.isInfinite()) return ""
            val scaled = (value * RATE_SCALE).roundToLong()
            val negative = scaled < 0
            val abs = if (negative) -scaled else scaled
            val whole = abs / RATE_SCALE
            val fraction = (abs % RATE_SCALE).toString().padStart(4, '0').trimEnd('0')
            val sign = if (negative && (whole != 0L || fraction.isNotEmpty())) "-" else ""
            return if (fraction.isEmpty()) "$sign$whole" else "$sign$whole.$fraction"
        }

        /** `found / attempts` (empty when there are no attempts). */
        fun rate(hits: Int, total: Int): String = if (total == 0) "" else formatDecimal(hits.toDouble() / total)

        /** The median of [values]: the middle one, or the mean of the two middle ones; empty for none. */
        fun median(values: List<Int>): String {
            if (values.isEmpty()) return ""
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid].toString() else formatDecimal((sorted[mid - 1].toLong() + sorted[mid].toLong()) / 2.0)
        }

        /** The blocks of a partition signature (`0,1|2|3,4`); empty when malformed. */
        fun parsePartition(signature: String?): List<List<Int>> {
            if (signature.isNullOrBlank()) return emptyList()
            val blocks = signature.split('|').map { block -> block.split(',').map { it.trim().toIntOrNull() ?: return emptyList() } }
            return blocks
        }
    }

    /** One stored row with its parsed payload, origin platform and source `seq`. */
    private class Event(val record: TelemetryRecord, localPlatform: String) {
        val data: JsonObject = TelemetryExporter.payloadOf(record.payloadJson)
        val participant: String get() = record.participant
        val type: String get() = record.type
        val caseId: String get() = record.caseId.orEmpty()
        val platform: String = record.originPlatform ?: if (record.isImported) "" else localPlatform
        val sourceSeq: Long = record.originSeq ?: record.seq

        fun primitive(key: String): JsonPrimitive? = (data[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }

        fun text(key: String): String = primitive(key)?.content?.takeUnless { it == "NaN" || it == "Infinity" || it == "-Infinity" }.orEmpty()

        fun int(key: String): Int? = primitive(key)?.intOrNull

        fun long(key: String): Long? = primitive(key)?.longOrNull

        fun bool(key: String): Boolean? = primitive(key)?.booleanOrNull

        fun probeElements(key: String): Int? {
            val element: JsonElement = data[key] ?: return null
            if (element is JsonNull) return null
            return try {
                ProbeSize.of(ProbeJson.json.decodeFromJsonElement(Probe.serializer(), element)).elements
            } catch (e: CancellationException) {
                throw e
            } catch (e: SerializationException) {
                null
            } catch (e: IllegalArgumentException) {
                null
            }
        }
    }

    private class SessionRow(val cells: List<String>, val family: String, val found: Boolean, val probesTotal: Int, val arbitration: Boolean)

    private class Attempt(val family: String, val actor: String, val rank: Int, val found: Boolean, val probes: Int?)

    private class Context(private val events: List<Event>, private val facts: Map<String, ThesisCaseFacts>) {
        private val opened: Map<Pair<String, String>, Event>
        private val openedAny: Map<String, Event>

        init {
            val own = HashMap<Pair<String, String>, Event>()
            val any = HashMap<String, Event>()
            for (e in events) {
                if (e.type != TelemetryEvents.CASE_OPENED || e.caseId.isEmpty()) continue
                own.getOrPut(e.participant to e.caseId) { e }
                any.getOrPut(e.caseId) { e }
            }
            opened = own
            openedAny = any
        }

        private fun of(type: String): List<Event> = events.filter { it.type == type }

        /** (claim, family) of [caseId] as [participant] saw it, else anyone, else the local case; blank when unknown. */
        private fun caseInfo(participant: String, caseId: String): Pair<String, String> {
            val e = opened[participant to caseId] ?: openedAny[caseId]
            val f = facts[caseId]
            val claim = e?.text("claim")?.ifEmpty { null } ?: f?.claim.orEmpty()
            val family = e?.text("family")?.ifEmpty { null } ?: f?.family.orEmpty()
            return claim to family
        }

        fun sessions(): List<SessionRow> {
            val bySession = events.filter { it.record.sessionId != null }.groupBy { it.participant to it.record.sessionId }
            return of(TelemetryEvents.SESSION_CONCLUDED).map { c ->
                val group = c.record.sessionId?.let { bySession[c.participant to it] }.orEmpty()
                val witness = group.firstOrNull { it.type == TelemetryEvents.WITNESS_FOUND }
                val reduce = group.lastOrNull { it.type == TelemetryEvents.REDUCE_COMPLETED }
                val committed = group.filter { it.type == TelemetryEvents.PROBE_COMMITTED }
                val total = witness?.int("probesTotal") ?: committed.size
                val valid = witness?.int("probesValid") ?: committed.count { it.bool("valid") == true }
                val (claim, family) = caseInfo(c.participant, c.caseId)
                val outcome = c.text("outcome")
                SessionRow(
                    cells = listOf(
                        c.participant,
                        c.platform,
                        c.caseId,
                        claim,
                        family,
                        outcome,
                        total.toString(),
                        valid.toString(),
                        witness?.long("elapsedMs")?.toString().orEmpty(),
                        c.int("efficiency")?.toString().orEmpty(),
                        witness?.probeElements("probe")?.toString().orEmpty(),
                        reduce?.int("toElements")?.toString().orEmpty(),
                    ),
                    family = family,
                    found = outcome == WITNESS,
                    probesTotal = total,
                    arbitration = claim == ClaimKind.ARBITRATE.name || group.any { it.type == TelemetryEvents.RULING_DECIDED },
                )
            }
        }

        private fun familyOf(participant: String, caseId: String): String = caseInfo(participant, caseId).second.ifEmpty { UNKNOWN_FAMILY }

        /**
         * The `run_probe` calls of each `agent.run`: those of its execution tag (`session`), else (older exports) the
         * untagged calls of the participant on that case since the previous untagged run. Null when no call was logged.
         */
        private fun agentProbes(): Map<Event, Int?> {
            val result = HashMap<Event, Int?>()
            val tagged = events.filter { it.type == TelemetryEvents.AGENT_TOOL && it.record.sessionId != null }.groupBy { it.participant to it.record.sessionId }
            for ((_, mine) in events.groupBy { it.participant }) {
                val probes = HashMap<String, Int>()
                val logged = HashSet<String>()
                for (e in mine) {
                    val tag = e.record.sessionId
                    if (tag != null) {
                        if (e.type == TelemetryEvents.AGENT_RUN) result[e] = tagged[e.participant to tag]?.count { it.text("tool") == RUN_PROBE }
                        continue
                    }
                    when (e.type) {
                        TelemetryEvents.AGENT_TOOL -> {
                            logged += e.caseId
                            if (e.text("tool") == RUN_PROBE) probes[e.caseId] = (probes[e.caseId] ?: 0) + 1
                        }

                        TelemetryEvents.AGENT_RUN -> {
                            result[e] = if (e.caseId in logged) probes[e.caseId] ?: 0 else null
                            logged -= e.caseId
                            probes -= e.caseId
                        }
                    }
                }
            }
            return result
        }

        fun falsification(): List<List<String>> {
            val attempts = ArrayList<Attempt>()
            for (s in sessions()) if (!s.arbitration) attempts += Attempt(s.family.ifEmpty { UNKNOWN_FAMILY }, HUMAN, 0, s.found, s.probesTotal)
            for (p in of(TelemetryEvents.PROBER_SESSION)) {
                attempts += Attempt(familyOf(p.participant, p.caseId), p.text("prober").ifEmpty { "prober" }, 1, p.bool("found") == true, p.int("probes"))
            }
            val toolProbes = agentProbes()
            for (a in of(TelemetryEvents.AGENT_RUN)) {
                if (a.text("agent") != ADVERSARY || a.bool("replay") != false) continue
                val probes = toolProbes[a] ?: a.int("toolCalls")
                attempts += Attempt(familyOf(a.participant, a.caseId), "$ADVERSARY:${a.text("model")}", 2, a.text("outcome") == WITNESS, probes)
            }
            return attempts.groupBy { Triple(it.family, it.rank, it.actor) }
                .toList()
                .sortedWith(compareBy<Pair<Triple<String, Int, String>, List<Attempt>>> { it.first.first }.thenBy { it.first.second }.thenBy { it.first.third })
                .map { (key, group) ->
                    val found = group.count { it.found }
                    listOf(key.first, key.third, group.size.toString(), found.toString(), rate(found, group.size), median(group.filter { it.found }.mapNotNull { it.probes }))
                }
        }

        fun rulings(): List<List<String>> = of(TelemetryEvents.RULING_DECIDED).map { r ->
            listOf(r.participant, r.caseId, r.text("questionIndex"), r.text("classKey"), r.text("decision"), r.text("agreedWithMajority"), r.text("matchedTruth"), r.text("thinkMs"))
        }

        /** Whether the majority block of ruling [r] was correct; null when that cannot be known. */
        private fun majorityCorrect(r: Event, truth: Map<Int, Boolean>): Boolean? {
            val blocks = parsePartition(r.text("partition"))
            val majority = r.int("majorityBlock")
            if (truth.isNotEmpty() && majority != null && majority in blocks.indices) {
                val correct = blocks.flatten().filter { truth[it] == true }
                return correct.isNotEmpty() && blocks[majority].containsAll(correct)
            }
            val matched = r.bool("matchedTruth") ?: return null
            if (r.text("decision") != "BLOCK") return null
            return when {
                r.bool("agreedWithMajority") == true -> matched
                matched -> false
                else -> null
            }
        }

        /** The lanes ruling [r] struck: its `struckLanes`, else (older exports) read from its class and decision. */
        private fun struckBy(r: Event): Set<Int> {
            (r.data["struckLanes"] as? JsonArray)?.let { lanes -> return lanes.mapNotNullTo(HashSet()) { (it as? JsonPrimitive)?.intOrNull } }
            val blocks = parsePartition(r.text("partition"))
            return when (r.text("decision")) {
                "BLOCK" -> {
                    val chosen = r.int("chosenBlock")?.let { blocks.getOrNull(it) }?.toSet() ?: return emptySet()
                    blocks.flatten().filterTo(HashSet()) { it !in chosen }
                }

                "NEITHER" -> blocks.flatten().toSet()

                else -> emptySet()
            }
        }

        fun consensus(): List<List<String>> {
            val rulings = of(TelemetryEvents.RULING_DECIDED).filter { it.caseId.isNotEmpty() }.groupBy { it.caseId }
            val guards = of(TelemetryEvents.GUARD_VIOLATION).filter { it.caseId.isNotEmpty() }.groupBy { it.caseId }
            return (rulings.keys + guards.keys).sorted().map { caseId ->
                val rs = rulings[caseId].orEmpty()
                val truth = facts[caseId]?.laneTruth.orEmpty()
                val judged = rs.mapNotNull { it.bool("matchedTruth") }
                val majorities = rs.mapNotNull { majorityCorrect(it, truth) }
                var struckCorrectly = 0
                val participants = (rs.map { it.participant } + guards[caseId].orEmpty().map { it.participant }).distinct()
                for (p in participants) {
                    val wrong = HashSet<Int>()
                    for (r in rs.filter { it.participant == p }) {
                        val lanes = struckBy(r)
                        if (truth.isNotEmpty()) {
                            lanes.filterTo(wrong) { truth[it] == false }
                        } else if (r.bool("matchedTruth") == true) {
                            wrong += lanes
                        }
                    }
                    if (truth.isNotEmpty()) {
                        for (g in guards[caseId].orEmpty().filter { it.participant == p }) g.int("lane")?.takeIf { truth[it] == false }?.let { wrong += it }
                    }
                    struckCorrectly += wrong.size
                }
                listOf(caseId, rs.size.toString(), rate(majorities.count { it }, majorities.size), rate(judged.count { it }, judged.size), struckCorrectly.toString())
            }
        }

        fun agents(): List<List<String>> = of(TelemetryEvents.AGENT_RUN).map { a ->
            listOf(a.text("agent"), a.text("provider"), a.text("model"), a.caseId, a.text("replay"), a.text("outcome"), a.text("llmCalls"), a.text("toolCalls"), a.text("inputTokens"), a.text("outputTokens"), a.text("durationMs"))
        }

        fun reductions(): List<List<String>> = of(TelemetryEvents.REDUCE_COMPLETED).map { r ->
            listOf(r.caseId, r.text("fromElements"), r.text("toElements"), r.text("evaluations"), r.text("minimal"))
        }
    }
}
