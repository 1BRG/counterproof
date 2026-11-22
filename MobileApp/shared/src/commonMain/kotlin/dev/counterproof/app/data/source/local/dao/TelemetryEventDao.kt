package dev.counterproof.app.data.source.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.data.source.local.entity.TypeCountRow
import kotlinx.coroutines.flow.Flow

@Dao
interface TelemetryEventDao {
    @Insert
    suspend fun insert(row: TelemetryEventEntity): Long

    @Insert
    suspend fun insertAll(rows: List<TelemetryEventEntity>)

    /** This device's own rows that have not been exported yet, oldest first. */
    @Query("SELECT * FROM telemetry_events WHERE exported = 0 AND importedFrom IS NULL ORDER BY seq LIMIT :limit")
    suspend fun pending(limit: Int): List<TelemetryEventEntity>

    @Query("UPDATE telemetry_events SET exported = 1 WHERE seq <= :maxSeq AND importedFrom IS NULL")
    suspend fun markExported(maxSeq: Long)

    @Query("SELECT * FROM telemetry_events ORDER BY seq DESC LIMIT :limit")
    fun observeLatest(limit: Int): Flow<List<TelemetryEventEntity>>

    @Query("SELECT * FROM telemetry_events ORDER BY seq")
    suspend fun allOrdered(): List<TelemetryEventEntity>

    @Query("SELECT COUNT(*) FROM telemetry_events")
    fun observeCount(): Flow<Int>

    /** How many of this device's own rows have not been exported yet. */
    @Query("SELECT COUNT(*) FROM telemetry_events WHERE exported = 0 AND importedFrom IS NULL")
    fun observePendingCount(): Flow<Int>

    /** How many rows the desktop importer brought in (read-only; no schema change). */
    @Query("SELECT COUNT(*) FROM telemetry_events WHERE importedFrom IS NOT NULL")
    fun observeImportedCount(): Flow<Int>

    @Query("SELECT type AS type, COUNT(*) AS count FROM telemetry_events GROUP BY type ORDER BY type")
    suspend fun countByType(): List<TypeCountRow>

    @Query("SELECT type AS type, COUNT(*) AS count FROM telemetry_events GROUP BY type ORDER BY type")
    fun observeCountByType(): Flow<List<TypeCountRow>>

    @Query("DELETE FROM telemetry_events")
    suspend fun deleteAll()
}
