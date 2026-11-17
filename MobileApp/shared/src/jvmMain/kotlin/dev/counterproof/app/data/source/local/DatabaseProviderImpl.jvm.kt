package dev.counterproof.app.data.source.local

import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import dev.counterproof.app.util.Constants
import java.io.File

class DatabaseProviderImpl : DatabaseProvider {
    override fun provideAppDatabaseBuilder(): RoomDatabase.Builder<AppDatabase> {
        // Not java.io.tmpdir — the OS may wipe it, and ratings, witnesses and telemetry must survive.
        // Lives beside the DataStore preferences file (see PreferencesDataStoreProviderImpl.jvm.kt).
        val dbFile = File(System.getProperty("user.home"), ".dev.counterproof.app/${Constants.LOCAL_DB_STORAGE_NAME}")
            .apply { parentFile?.mkdirs() }
        return Room.databaseBuilder<AppDatabase>(
            name = dbFile.absolutePath,
        ).setDriver(BundledSQLiteDriver())
    }
}
