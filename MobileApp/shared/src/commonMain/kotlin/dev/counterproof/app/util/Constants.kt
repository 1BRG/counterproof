package dev.counterproof.app.util

object Constants {

    /** Room database file name (Android: app database dir; desktop: `~/.dev.counterproof.app/`). */
    const val LOCAL_DB_STORAGE_NAME = "counterproof.db"

    // DataStore requires the file name to end with ".preferences_pb"
    const val PREFERENCES_STORAGE_NAME = "user_preferences.preferences_pb"
}
