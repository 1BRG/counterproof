package dev.counterproof.app.fixtures

import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.local.dao.TelemetryEventDao
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.data.source.local.entity.TypeCountRow
import dev.counterproof.app.data.telemetry.TelemetryExporter
import dev.counterproof.app.data.telemetry.TelemetryLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** An in-memory [TelemetryEventDao] mirroring the SQL (auto-increment `seq`, own vs imported rows). */
class FakeTelemetryDao : TelemetryEventDao {
    val rows = MutableStateFlow<List<TelemetryEventEntity>>(emptyList())
    private var nextSeq = 1L

    /** Inserts that throw before succeeding again (a failing database). */
    var failingInserts = 0

    override suspend fun insert(row: TelemetryEventEntity): Long {
        if (failingInserts > 0) {
            failingInserts--
            throw IllegalStateException("disk full")
        }
        val stored = row.copy(seq = nextSeq++)
        rows.update { it + stored }
        return stored.seq
    }

    override suspend fun insertAll(rows: List<TelemetryEventEntity>) {
        for (r in rows) insert(r)
    }

    override suspend fun pending(limit: Int) = rows.value.filter { !it.exported && it.importedFrom == null }.sortedBy { it.seq }.take(limit)

    override suspend fun markExported(maxSeq: Long) = rows.update { all -> all.map { if (it.seq <= maxSeq && it.importedFrom == null) it.copy(exported = true) else it } }

    override fun observeLatest(limit: Int): Flow<List<TelemetryEventEntity>> = rows.map { all -> all.sortedByDescending { it.seq }.take(limit) }

    override suspend fun allOrdered() = rows.value.sortedBy { it.seq }

    override fun observeCount(): Flow<Int> = rows.map { it.size }

    override fun observePendingCount(): Flow<Int> = rows.map { all -> all.count { !it.exported && it.importedFrom == null } }

    override fun observeImportedCount(): Flow<Int> = rows.map { all -> all.count { it.importedFrom != null } }

    override suspend fun countByType() = typeCounts(rows.value)

    override fun observeCountByType(): Flow<List<TypeCountRow>> = rows.map(::typeCounts)

    override suspend fun deleteAll() = rows.update { emptyList() }

    /** Every stored type, in `seq` order. */
    val types: List<String> get() = rows.value.sortedBy { it.seq }.map { it.type }

    /** The payloads of every [type] row, in `seq` order. */
    fun payloads(type: String): List<JsonObject> = rows.value.sortedBy { it.seq }.filter { it.type == type }.map { Json.parseToJsonElement(it.payloadJson).jsonObject }

    fun rowsOf(type: String): List<TelemetryEventEntity> = rows.value.sortedBy { it.seq }.filter { it.type == type }

    private fun typeCounts(all: List<TelemetryEventEntity>) = all.groupBy { it.type }.toSortedMap().map { (t, r) -> TypeCountRow(t, r.size) }
}

/**
 * A real [TelemetryLogger] over [FakeTelemetryDao] for tests: the writer runs on [scope] (a test's `backgroundScope`),
 * timestamps come from [now], and participant ids are predictable.
 */
class TelemetryHarness(val settings: SettingsRepository, scope: CoroutineScope, var now: Long = T0) {
    val dao = FakeTelemetryDao()
    private var ids = 0
    val logger = TelemetryLogger(dao, settings, scope, clock = { now }, newParticipantId = { "3f6c1e0a-1b2c-4d5e-8f90-00000000000${++ids}" })

    fun exporter(platform: String = "desktop-jvm", appVersion: String = "1.0.0") = TelemetryExporter(dao, settings, appVersion, platform, clock = { now })

    /** Opts in (as "Record my sessions" does), waits for `consent.changed` and clears the log. */
    suspend fun optInFresh() {
        logger.setOptIn(true)
        logger.flush()
        dao.deleteAll()
    }

    companion object {
        /** 2026-11-28T14:03:11Z. */
        const val T0 = 1_795_874_591_000L
    }
}
