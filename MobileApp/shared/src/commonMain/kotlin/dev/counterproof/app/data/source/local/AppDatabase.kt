package dev.counterproof.app.data.source.local

import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import dev.counterproof.app.data.source.local.dao.ExampleDao
import dev.counterproof.app.data.source.local.entity.ExampleEntity

// The app's Room 3 database (lives in commonMain). Bump `version` and add a Migration when you
// change the schema after shipping; otherwise DatabaseModule drops all tables on schema change.
// ExampleEntity/ExampleDao stay as the DAO-test template until Epic 5 adds the real entities.
@Database(
    entities = [ExampleEntity::class],
    version = 1,
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun exampleDao(): ExampleDao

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
