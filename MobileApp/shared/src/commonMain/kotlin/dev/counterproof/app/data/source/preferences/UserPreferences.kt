package dev.counterproof.app.data.source.preferences

/**
 * Simple key/value local storage (backed by DataStore Preferences). For small primitive flags
 * and counters — not for structured data, which belongs in Room. Keys live in [Keys] (blueprint
 * Section 5.2); read and write them through `SettingsRepository`, the single writer.
 * There is no `Double` accessor, so rating values are stored as strings.
 */
interface UserPreferences {

    companion object Keys {
        // Rigor (Glicko-2), stored as strings.
        const val KEY_RIGOR_RATING = "KEY_RIGOR_RATING"
        const val KEY_RIGOR_DEVIATION = "KEY_RIGOR_DEVIATION"
        const val KEY_RIGOR_VOLATILITY = "KEY_RIGOR_VOLATILITY"
        const val KEY_RIGOR_LAST_DAY = "KEY_RIGOR_LAST_DAY"

        // First-run and consent.
        const val KEY_INTRO_SEEN = "KEY_INTRO_SEEN"
        const val KEY_CONSENT_ASKED = "KEY_CONSENT_ASKED"
        const val KEY_TELEMETRY_OPT_IN = "KEY_TELEMETRY_OPT_IN"
        const val KEY_PARTICIPANT_ID = "KEY_PARTICIPANT_ID"

        // AI providers. API keys never leave SettingsRepository except into the executor factory.
        const val KEY_AI_PROVIDER = "KEY_AI_PROVIDER"
        const val KEY_AI_MODEL = "KEY_AI_MODEL"
        const val KEY_AI_BASE_URL = "KEY_AI_BASE_URL"
        const val KEY_AI_KEY_OPENAI = "KEY_AI_KEY_OPENAI"
        const val KEY_AI_KEY_ANTHROPIC = "KEY_AI_KEY_ANTHROPIC"
        const val KEY_AI_KEY_GOOGLE = "KEY_AI_KEY_GOOGLE"
        const val KEY_AI_KEY_OPENROUTER = "KEY_AI_KEY_OPENROUTER"
        const val KEY_AI_DEIDENTIFY = "KEY_AI_DEIDENTIFY"

        // Bench behaviour.
        const val KEY_HAPTICS = "KEY_HAPTICS"
        const val KEY_SOUND_EFFECTS = "KEY_SOUND_EFFECTS"
        const val KEY_REDUCE_MOTION = "KEY_REDUCE_MOTION"
        const val KEY_FUZZ_WORKERS = "KEY_FUZZ_WORKERS"
        const val KEY_SESSION_SEED = "KEY_SESSION_SEED"
        const val KEY_LAST_CASE_ID = "KEY_LAST_CASE_ID"
        const val KEY_DAILY_CASE_DAY = "KEY_DAILY_CASE_DAY"
        const val KEY_DAILY_CASE_ID = "KEY_DAILY_CASE_ID"

        // Bundled corpus.
        const val KEY_CORPUS_VERSION = "KEY_CORPUS_VERSION"

        // Guided tour (stored as `booleanPreferencesKey("tour_seen")`).
        const val KEY_TOUR_SEEN = "tour_seen"
    }

    suspend fun getString(key: String, defaultValue: String? = null): String?
    suspend fun getInt(key: String, defaultValue: Int? = null): Int?
    suspend fun getLong(key: String, defaultValue: Long? = null): Long?
    suspend fun getBoolean(key: String, defaultValue: Boolean = false): Boolean

    suspend fun putString(key: String, value: String)
    suspend fun putInt(key: String, value: Int)
    suspend fun putLong(key: String, value: Long)
    suspend fun putBoolean(key: String, value: Boolean)
    suspend fun remove(key: String)

    suspend fun clear()
}
