package dev.counterproof.app.data.repository

import dev.counterproof.app.data.source.preferences.UserPreferences
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_AI_BASE_URL
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_AI_DEIDENTIFY
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_AI_KEY_ANTHROPIC
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_AI_KEY_GOOGLE
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_AI_KEY_OPENAI
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_AI_KEY_OPENROUTER
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_AI_MODEL
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_AI_PROVIDER
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_CONSENT_ASKED
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_CORPUS_VERSION
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_DAILY_CASE_DAY
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_DAILY_CASE_ID
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_FUZZ_WORKERS
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_HAPTICS
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_INTRO_SEEN
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_LAST_CASE_ID
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_PARTICIPANT_ID
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_REDUCE_MOTION
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_RIGOR_DEVIATION
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_RIGOR_LAST_DAY
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_RIGOR_RATING
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_RIGOR_VOLATILITY
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_SESSION_SEED
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_SOUND_EFFECTS
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_TELEMETRY_OPT_IN
import dev.counterproof.app.data.source.preferences.UserPreferences.Keys.KEY_TOUR_SEEN
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.model.RatingSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Every DataStore preference as one [AppSettings] value (blueprint Section 5.2). This is the single writer of the
 * preference keys: [update] runs under a mutex, writes only the keys whose value changed, then publishes.
 *
 * API keys stay here. They leave only on their way into the AI executor factory and are never logged
 * ([AiSettings.toString] masks them).
 */
class SettingsRepository(
    private val prefs: UserPreferences,
    scope: CoroutineScope,
) {
    private val writeLock = Mutex()
    private val _settings = MutableStateFlow<AppSettings?>(null)

    /** Null until the first load from DataStore completes. */
    val settings: StateFlow<AppSettings?> = _settings.asStateFlow()

    val telemetryOptIn: Flow<Boolean> = settings.filterNotNull().map { it.telemetryOptIn }.distinctUntilChanged()
    val rigor: Flow<RatingSnapshot> = settings.filterNotNull().map { it.rigor }.distinctUntilChanged()

    /** The AI configuration; the `ai/` layer turns it into an executor config. */
    val aiConfig: Flow<AiSettings> = settings.filterNotNull().map { it.ai }.distinctUntilChanged()

    init {
        scope.launch { current() }
    }

    /** The current settings, loading them from DataStore first if that has not happened yet. */
    suspend fun current(): AppSettings = _settings.value ?: writeLock.withLock { loadedLocked() }

    /** Applies [transform] to the current settings, writes only the keys that changed, then publishes. Single writer. */
    suspend fun update(transform: (AppSettings) -> AppSettings): AppSettings = writeLock.withLock {
        val old = loadedLocked()
        val new = transform(old)
        if (new != old) {
            write(old, new)
            _settings.value = new
        }
        new
    }

    /** Must be called with [writeLock] held. */
    private suspend fun loadedLocked(): AppSettings = _settings.value ?: load().also { _settings.value = it }

    private suspend fun load(): AppSettings {
        val d = AppSettings.Default
        return AppSettings(
            rigor = RatingSnapshot(
                rating = prefs.getString(KEY_RIGOR_RATING)?.toDoubleOrNull() ?: d.rigor.rating,
                deviation = prefs.getString(KEY_RIGOR_DEVIATION)?.toDoubleOrNull() ?: d.rigor.deviation,
                volatility = prefs.getString(KEY_RIGOR_VOLATILITY)?.toDoubleOrNull() ?: d.rigor.volatility,
            ),
            rigorLastDay = prefs.getLong(KEY_RIGOR_LAST_DAY, d.rigorLastDay) ?: d.rigorLastDay,
            introSeen = prefs.getBoolean(KEY_INTRO_SEEN, d.introSeen),
            consentAsked = prefs.getBoolean(KEY_CONSENT_ASKED, d.consentAsked),
            telemetryOptIn = prefs.getBoolean(KEY_TELEMETRY_OPT_IN, d.telemetryOptIn),
            participantId = prefs.getString(KEY_PARTICIPANT_ID).orEmpty(),
            ai = AiSettings(
                // Unset (fresh install) falls back to the default (Counterproof Server); a stored choice always wins.
                provider = prefs.getString(KEY_AI_PROVIDER)?.let(AiProviderKind::fromId) ?: d.ai.provider,
                model = prefs.getString(KEY_AI_MODEL).orEmpty(),
                baseUrl = prefs.getString(KEY_AI_BASE_URL)?.takeIf { it.isNotBlank() } ?: d.ai.baseUrl,
                keys = buildMap {
                    for ((kind, key) in API_KEY_KEYS) {
                        val value = prefs.getString(key).orEmpty()
                        if (value.isNotEmpty()) put(kind, value)
                    }
                },
                deidentify = prefs.getBoolean(KEY_AI_DEIDENTIFY, d.ai.deidentify),
            ),
            haptics = prefs.getBoolean(KEY_HAPTICS, d.haptics),
            soundEffects = prefs.getBoolean(KEY_SOUND_EFFECTS, d.soundEffects),
            reduceMotion = prefs.getBoolean(KEY_REDUCE_MOTION, d.reduceMotion),
            fuzzWorkers = (prefs.getInt(KEY_FUZZ_WORKERS, d.fuzzWorkers) ?: d.fuzzWorkers).coerceAtLeast(0),
            sessionSeed = prefs.getLong(KEY_SESSION_SEED, d.sessionSeed) ?: d.sessionSeed,
            lastCaseId = prefs.getString(KEY_LAST_CASE_ID)?.takeIf { it.isNotEmpty() },
            dailyCaseDay = prefs.getLong(KEY_DAILY_CASE_DAY, d.dailyCaseDay) ?: d.dailyCaseDay,
            dailyCaseId = prefs.getString(KEY_DAILY_CASE_ID)?.takeIf { it.isNotEmpty() },
            corpusVersion = prefs.getInt(KEY_CORPUS_VERSION, d.corpusVersion) ?: d.corpusVersion,
            tourSeen = prefs.getBoolean(KEY_TOUR_SEEN, d.tourSeen),
        )
    }

    private suspend fun write(old: AppSettings, new: AppSettings) {
        suspend fun string(key: String, get: (AppSettings) -> String) {
            val value = get(new)
            if (value != get(old)) prefs.putString(key, value)
        }
        suspend fun bool(key: String, get: (AppSettings) -> Boolean) {
            val value = get(new)
            if (value != get(old)) prefs.putBoolean(key, value)
        }
        suspend fun long(key: String, get: (AppSettings) -> Long) {
            val value = get(new)
            if (value != get(old)) prefs.putLong(key, value)
        }
        suspend fun int(key: String, get: (AppSettings) -> Int) {
            val value = get(new)
            if (value != get(old)) prefs.putInt(key, value)
        }

        string(KEY_RIGOR_RATING) { it.rigor.rating.toString() }
        string(KEY_RIGOR_DEVIATION) { it.rigor.deviation.toString() }
        string(KEY_RIGOR_VOLATILITY) { it.rigor.volatility.toString() }
        long(KEY_RIGOR_LAST_DAY) { it.rigorLastDay }
        bool(KEY_INTRO_SEEN) { it.introSeen }
        bool(KEY_CONSENT_ASKED) { it.consentAsked }
        bool(KEY_TELEMETRY_OPT_IN) { it.telemetryOptIn }
        string(KEY_PARTICIPANT_ID) { it.participantId }
        string(KEY_AI_PROVIDER) { it.ai.provider.id }
        string(KEY_AI_MODEL) { it.ai.model }
        string(KEY_AI_BASE_URL) { it.ai.baseUrl }
        for ((kind, key) in API_KEY_KEYS) string(key) { it.ai.keyFor(kind) }
        bool(KEY_AI_DEIDENTIFY) { it.ai.deidentify }
        bool(KEY_HAPTICS) { it.haptics }
        bool(KEY_SOUND_EFFECTS) { it.soundEffects }
        bool(KEY_REDUCE_MOTION) { it.reduceMotion }
        int(KEY_FUZZ_WORKERS) { it.fuzzWorkers }
        long(KEY_SESSION_SEED) { it.sessionSeed }
        string(KEY_LAST_CASE_ID) { it.lastCaseId.orEmpty() }
        long(KEY_DAILY_CASE_DAY) { it.dailyCaseDay }
        string(KEY_DAILY_CASE_ID) { it.dailyCaseId.orEmpty() }
        int(KEY_CORPUS_VERSION) { it.corpusVersion }
        bool(KEY_TOUR_SEEN) { it.tourSeen }
    }

    private companion object {
        val API_KEY_KEYS: List<Pair<AiProviderKind, String>> = listOf(
            AiProviderKind.OPENAI to KEY_AI_KEY_OPENAI,
            AiProviderKind.ANTHROPIC to KEY_AI_KEY_ANTHROPIC,
            AiProviderKind.GOOGLE to KEY_AI_KEY_GOOGLE,
            AiProviderKind.OPENROUTER to KEY_AI_KEY_OPENROUTER,
        )
    }
}
