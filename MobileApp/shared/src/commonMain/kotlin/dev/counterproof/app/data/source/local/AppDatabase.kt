package dev.counterproof.app.data.source.local

import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import dev.counterproof.app.data.source.local.dao.AgentRunDao
import dev.counterproof.app.data.source.local.dao.CapsuleDao
import dev.counterproof.app.data.source.local.dao.CaseDao
import dev.counterproof.app.data.source.local.dao.DistilledSuiteDao
import dev.counterproof.app.data.source.local.dao.LaneDao
import dev.counterproof.app.data.source.local.dao.ProbeAttemptDao
import dev.counterproof.app.data.source.local.dao.RatingHistoryDao
import dev.counterproof.app.data.source.local.dao.RulingDao
import dev.counterproof.app.data.source.local.dao.SessionDao
import dev.counterproof.app.data.source.local.dao.TelemetryEventDao
import dev.counterproof.app.data.source.local.dao.TunnelRunDao
import dev.counterproof.app.data.source.local.dao.UserDataDao
import dev.counterproof.app.data.source.local.dao.WitnessDao
import dev.counterproof.app.data.source.local.entity.AgentRunEntity
import dev.counterproof.app.data.source.local.entity.CapsuleEntity
import dev.counterproof.app.data.source.local.entity.CaseEntity
import dev.counterproof.app.data.source.local.entity.DistilledSuiteEntity
import dev.counterproof.app.data.source.local.entity.LaneEntity
import dev.counterproof.app.data.source.local.entity.ProbeAttemptEntity
import dev.counterproof.app.data.source.local.entity.RatingHistoryEntity
import dev.counterproof.app.data.source.local.entity.RulingEntity
import dev.counterproof.app.data.source.local.entity.SessionEntity
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.data.source.local.entity.TunnelRunEntity
import dev.counterproof.app.data.source.local.entity.WitnessEntity

// The app's Room 3 database (lives in commonMain): the twelve tables of blueprint Section 5.1. Structured fields are
// JSON strings, enums are stored by name, and there are no type converters or foreign keys, only indices.
// `version` stays 1 with DatabaseModule's destructive fallback until submission.
@Database(
    entities = [
        CaseEntity::class,
        LaneEntity::class,
        SessionEntity::class,
        ProbeAttemptEntity::class,
        WitnessEntity::class,
        RulingEntity::class,
        RatingHistoryEntity::class,
        DistilledSuiteEntity::class,
        TunnelRunEntity::class,
        CapsuleEntity::class,
        AgentRunEntity::class,
        TelemetryEventEntity::class,
    ],
    version = 1,
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun caseDao(): CaseDao
    abstract fun laneDao(): LaneDao
    abstract fun sessionDao(): SessionDao
    abstract fun probeAttemptDao(): ProbeAttemptDao
    abstract fun witnessDao(): WitnessDao
    abstract fun rulingDao(): RulingDao
    abstract fun ratingHistoryDao(): RatingHistoryDao
    abstract fun distilledSuiteDao(): DistilledSuiteDao
    abstract fun tunnelRunDao(): TunnelRunDao
    abstract fun capsuleDao(): CapsuleDao
    abstract fun agentRunDao(): AgentRunDao
    abstract fun telemetryEventDao(): TelemetryEventDao

    /** Bulk deletes across tables for Settings' "Delete all data" (no table of its own). */
    abstract fun userDataDao(): UserDataDao

    // Add new DAOs above — make_local.sh inserts here.
}

// Each platform supplies a DatabaseProvider actual that builds the bundled SQLite driver
// (Android and JVM desktop).
interface DatabaseProvider {
    fun provideAppDatabaseBuilder(): RoomDatabase.Builder<AppDatabase>
}

// The Room compiler generates the `actual` implementations.
@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}
