package dev.counterproof.app.data.source.local

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

/**
 * An in-memory [AppDatabase] on the bundled SQLite driver — the same driver the app uses on Android and desktop, so
 * DAO tests need no emulator.
 */
fun inMemoryDatabase(): AppDatabase = Room.inMemoryDatabaseBuilder<AppDatabase>()
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.Default)
    .build()
