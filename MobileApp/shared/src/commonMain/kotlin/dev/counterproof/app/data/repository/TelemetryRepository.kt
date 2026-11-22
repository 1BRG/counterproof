package dev.counterproof.app.data.repository

import dev.counterproof.app.data.BackgroundExecutor
import dev.counterproof.app.data.source.local.dao.TelemetryEventDao
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.TelemetryRecord
import dev.counterproof.app.domain.model.TelemetryTypeCount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * The stored telemetry log as the Telemetry screen reads it (blueprint Section 5.4). Writes come only from
 * `TelemetryLogger` (and the desktop importer); this repository observes, marks exported rows and deletes.
 */
class TelemetryRepository(
    private val dao: TelemetryEventDao,
    private val executor: BackgroundExecutor,
) {
    /** The newest [limit] rows, newest first. */
    fun observeLatest(limit: Int): Flow<List<TelemetryRecord>> = dao.observeLatest(limit).map { rows -> rows.map { it.toModel() } }

    /** Every stored row (own and imported). */
    fun observeCount(): Flow<Int> = dao.observeCount()

    /** This device's own rows not exported yet. */
    fun observePendingCount(): Flow<Int> = dao.observePendingCount()

    /** Rows brought in by the desktop importer. */
    fun observeImportedCount(): Flow<Int> = dao.observeImportedCount()

    /** Stored rows per event type, by type. */
    fun observeCountByType(): Flow<List<TelemetryTypeCount>> = dao.observeCountByType().map { rows -> rows.map { it.toModel() } }

    suspend fun countByType(): Result<List<TelemetryTypeCount>> = executor.execute { Result.success(dao.countByType().map { it.toModel() }) }

    /** Own rows not exported yet, oldest first. */
    suspend fun pending(limit: Int): Result<List<TelemetryRecord>> = executor.execute { Result.success(dao.pending(limit).map { it.toModel() }) }

    /** Every stored row, oldest first. */
    suspend fun allOrdered(): Result<List<TelemetryRecord>> = executor.execute { Result.success(dao.allOrdered().map { it.toModel() }) }

    /** Marks own rows up to [maxSeq] as exported. */
    suspend fun markExported(maxSeq: Long): Result<Unit> = executor.execute { Result.success(dao.markExported(maxSeq)) }

    /** Deletes every stored event (own and imported). */
    suspend fun deleteAll(): Result<Unit> = executor.execute { Result.success(dao.deleteAll()) }
}
