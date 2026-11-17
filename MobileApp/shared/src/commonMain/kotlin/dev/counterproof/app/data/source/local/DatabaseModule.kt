package dev.counterproof.app.data.source.local

import dev.counterproof.app.util.defaultAsyncDispatcher
import org.koin.dsl.module

// Koin wiring for the database + DAOs. The single AppDatabase is built from the platform's
// DatabaseProvider.
val databaseModule = module {
    single<AppDatabase> {
        get<DatabaseProvider>()
            .provideAppDatabaseBuilder()
            // No real migrations yet: on any schema change Room drops & recreates all tables.
            // Replace with proper Migrations before shipping data you can't lose.
            .fallbackToDestructiveMigration(dropAllTables = true)
            .setQueryCoroutineContext(defaultAsyncDispatcher)
            .build()
    }
    single { get<AppDatabase>().exampleDao() }
    // Add new DAO accessors above — make_local.sh inserts here.
}
