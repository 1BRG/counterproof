package dev.counterproof.app.tools

import dev.counterproof.app.engine.bots.BotRoster
import dev.counterproof.app.engine.bots.Prober
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.rating.Glicko2
import dev.counterproof.app.engine.rating.RatingState
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToLong

/**
 * Prober calibration (blueprint Section 6.1): every prober of [BotRoster] plays every bundled Refute, Stress and
 * Lineage case with [FULL_SEEDS] seeds, then Glicko-2 runs [PASSES] joint passes over probers and cases (see
 * [calibrate]). It prints a table and the JSON to paste into `BotRoster` and each `case.json`
 * (Epic 13 applies it; this tool never writes the corpus).
 *
 * Run it in full with `COUNTERPROOF_RUN_CALIBRATION=1 ./gradlew :shared:jvmTest --tests
 * "dev.counterproof.app.tools.BotCalibrationReportTest"`, or through [main]. The default `jvmTest` run plays
 * [FAST_SEEDS] seeds and asserts the regression bar on Gradient (see `BotCalibrationReportTest`).
 */
object BotCalibrationReport {
    const val RUN_ENV = "COUNTERPROOF_RUN_CALIBRATION"
    const val FULL_SEEDS = 20
    const val FAST_SEEDS = 2
    const val PASSES = 10

    /** Seeds are `FIRST_SEED`, `FIRST_SEED + 1`, ... */
    const val FIRST_SEED = 1L

    /** The share of authored-target Refute cases Gradient must break. */
    const val GRADIENT_REFUTE_BAR = 0.8

    /** One session: [broke] when it ended on a split. */
    data class Bout(val prober: String, val caseId: String, val claim: ClaimKind, val seed: Long, val broke: Boolean, val probesUsed: Int)

    data class Report(
        val seeds: Int,
        val bouts: List<Bout>,
        /** By prober id, in roster order. */
        val probers: Map<String, RatingState>,
        /** By case id, in corpus order. */
        val cases: Map<String, RatingState>,
        /** Authored-target Refute case ids, in corpus order. */
        val authoredRefute: List<String>,
    ) {
        /** Case ids [prober] broke on at least half of its seeds, in corpus order. */
        fun brokenBy(prober: String, ids: List<String> = cases.keys.toList()): List<String> = ids.filter { id ->
            val mine = bouts.filter { it.prober == prober && it.caseId == id }
            mine.isNotEmpty() && mine.count { it.broke } * 2 >= mine.size
        }

        /** Gradient's broken authored-target Refute cases over all of them. */
        val gradientRefuteRate: Double get() = if (authoredRefute.isEmpty()) 0.0 else brokenBy("gradient", authoredRefute).size.toDouble() / authoredRefute.size

        val gradientMissed: List<String> get() = authoredRefute - brokenBy("gradient", authoredRefute).toSet()

        /** The printed table: one row per case (breaks per prober over seeds), then the calibrated ratings. */
        fun table(): String = buildString {
            val ids = probers.keys.toList()
            append("Bot calibration · $seeds seed${if (seeds == 1) "" else "s"} · $PASSES Glicko-2 passes\n")
            append("case".padEnd(28)).append("claim".padEnd(10))
            for (id in ids) append(id.padStart(12))
            append("resilience".padStart(12)).append('\n')
            for ((caseId, rating) in cases) {
                val claim = bouts.first { it.caseId == caseId }.claim
                append(caseId.padEnd(28)).append(claim.name.padEnd(10))
                for (id in ids) {
                    val mine = bouts.filter { it.prober == id && it.caseId == caseId }
                    append("${mine.count { it.broke }}/${mine.size}".padStart(12))
                }
                append(rating.rating.roundToLong().toString().padStart(12)).append('\n')
            }
            append('\n')
            for ((id, r) in probers) {
                val mine = bouts.filter { it.prober == id }
                append(id.padEnd(12)).append("rating ${r.rating.roundToLong()} ± ${r.deviation.roundToLong()}  ")
                append("broke ${mine.count { it.broke }}/${mine.size} sessions\n")
            }
            val rate = (gradientRefuteRate * 100).roundToLong()
            append("gradient breaks $rate% of authored-target Refute cases (${authoredRefute.size - gradientMissed.size}/${authoredRefute.size})")
            if (gradientMissed.isNotEmpty()) append("; missed ${gradientMissed.joinToString()}")
            append('\n')
        }

        /** `{"probers": {id: {rating, deviation, volatility}}, "cases": {id: {resilience}}}`, ratings to one decimal. */
        fun json(): JsonObject = buildJsonObject {
            putJsonObject("probers") {
                for ((id, r) in probers) {
                    putJsonObject(id) {
                        put("rating", round1(r.rating))
                        put("deviation", round1(r.deviation))
                        put("volatility", (r.volatility * 1e6).roundToLong() / 1e6)
                    }
                }
            }
            putJsonObject("cases") {
                for ((id, r) in cases) putJsonObject(id) { put("resilience", round1(r.rating)) }
            }
        }

        fun jsonText(): String = PRETTY.encodeToString(JsonObject.serializer(), json())
    }

    private val PRETTY = Json { prettyPrint = true }

    private fun round1(x: Double): Double = (x * 10).roundToLong() / 10.0

    /** The bundled Refute, Stress and Lineage cases, compiled, in corpus order. */
    suspend fun cases(): List<CompiledCase> = CaseFixtures.loadCorpus().filter { it.manifest.claim != ClaimKind.ARBITRATE }.map { CaseFixtures.compile(it) }

    /** Plays every prober on every case with [seeds] seeds and calibrates. */
    fun run(cases: List<CompiledCase>, seeds: Int, roster: List<Prober> = BotRoster.default(), engine: BenchEngine = BenchEngine()): Report {
        val bouts = ArrayList<Bout>()
        for (case in cases) {
            for (prober in roster) {
                for (k in 0 until seeds) {
                    val seed = FIRST_SEED + k
                    val session = prober.open(case, engine, seed)
                    var broke = false
                    while (true) {
                        val step = session.next() ?: break
                        if (step.outcome.split != null) broke = true
                    }
                    bouts += Bout(prober.id, case.id, case.manifest.claim, seed, broke, session.probesUsed)
                }
            }
        }
        val authored = cases.filter { it.manifest.claim == ClaimKind.REFUTE && it.lanes.any { lane -> lane.target != null } }.map { it.id }
        val (probers, rated) = calibrate(roster, cases, bouts)
        return Report(seeds, bouts, probers, rated, authored)
    }

    /**
     * [PASSES] joint Glicko-2 rating periods. In each, every `(prober, case)` pair plays one game scored by the
     * prober's break rate over its seeds (so 20 seeds weigh no more than 2 and a pair is never double counted), every
     * player is updated against the opponents' ratings from the start of the pass (the order of players does not
     * matter), and the next pass continues from the result, its deviation shrinking. Probers start at their shipped
     * rigor, cases at their manifest resilience, both with the default deviation so the games decide.
     *
     * Rating every bout as its own game and iterating to a fixed point both diverge here: a case every prober breaks
     * (or only one does) is a perfect record with no finite maximum-likelihood rating, and 640 identical games a
     * period drive the volatility up without bound.
     */
    fun calibrate(roster: List<Prober>, cases: List<CompiledCase>, bouts: List<Bout>): Pair<Map<String, RatingState>, Map<String, RatingState>> {
        val glicko = Glicko2()
        val rate = LinkedHashMap<Pair<String, String>, Double>()
        for (prober in roster) {
            for (case in cases) {
                val mine = bouts.filter { it.prober == prober.id && it.caseId == case.id }
                if (mine.isNotEmpty()) rate[prober.id to case.id] = mine.count { it.broke }.toDouble() / mine.size
            }
        }
        var probers: Map<String, RatingState> = LinkedHashMap<String, RatingState>().apply { roster.forEach { put(it.id, RatingState(rating = it.rigor.rating)) } }
        var rated: Map<String, RatingState> = LinkedHashMap<String, RatingState>().apply { cases.forEach { put(it.id, RatingState(rating = it.manifest.resilience)) } }
        repeat(PASSES) {
            val nextProbers = LinkedHashMap<String, RatingState>()
            for ((id, r) in probers) {
                val games = cases.mapNotNull { c -> rate[id to c.id]?.let { rated.getValue(c.id) to it } }
                nextProbers[id] = glicko.update(r, games, today = 0L)
            }
            val nextCases = LinkedHashMap<String, RatingState>()
            for ((id, r) in rated) {
                val games = roster.mapNotNull { p -> rate[p.id to id]?.let { probers.getValue(p.id) to 1.0 - it } }
                nextCases[id] = glicko.update(r, games, today = 0L, minDeviation = Glicko2.BUNDLED_CASE_MIN_DEVIATION)
            }
            probers = nextProbers
            rated = nextCases
        }
        return probers to rated
    }

    /** `main [seeds]`: the full calibration (default [FULL_SEEDS] seeds), printed. */
    @JvmStatic
    fun main(args: Array<String>) {
        val seeds = args.firstOrNull()?.toIntOrNull() ?: FULL_SEEDS
        val report = run(runBlocking { cases() }, seeds)
        println(report.table())
        println(report.jsonText())
    }
}
