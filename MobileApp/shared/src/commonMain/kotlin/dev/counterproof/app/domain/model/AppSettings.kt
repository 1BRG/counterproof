package dev.counterproof.app.domain.model

/**
 * The AI providers the Lab can drive. [id] is the value stored in `KEY_AI_PROVIDER`. Declaration order is the order
 * Settings offers them in. [DEMO] is the shared, rate-limited contest demo server: it needs no key of the user's, so it
 * is not [isCloud] (cloud means "bring your own key").
 */
enum class AiProviderKind(val id: String, val isCloud: Boolean) {
    NONE("none", isCloud = false),
    DEMO("demo", isCloud = false),
    OPENAI("openai", isCloud = true),
    ANTHROPIC("anthropic", isCloud = true),
    GOOGLE("google", isCloud = true),
    OPENROUTER("openrouter", isCloud = true),
    OLLAMA("ollama", isCloud = false),
    ;

    companion object {
        /** The providers that need an API key, in Settings order. */
        val cloud: List<AiProviderKind> = entries.filter { it.isCloud }

        fun fromId(id: String?): AiProviderKind = entries.firstOrNull { it.id == id } ?: NONE
    }
}

/**
 * The user's AI configuration. [keys] holds one API key per cloud provider (missing or blank = none).
 * A key leaves the settings only on its way into the executor factory, so [toString] never prints one.
 */
data class AiSettings(
    /** Fresh installs (nothing stored yet) start on [AiProviderKind.DEMO], the Counterproof Server: no setup needed. */
    val provider: AiProviderKind = AiProviderKind.DEMO,
    val model: String = "",
    val baseUrl: String = DEFAULT_OLLAMA_URL,
    val keys: Map<AiProviderKind, String> = emptyMap(),
    val deidentify: Boolean = true,
) {
    /** The key for [kind], or an empty string. */
    fun keyFor(kind: AiProviderKind): String = keys[kind].orEmpty()

    /** The key for the selected [provider], or an empty string (always empty for `none` and `ollama`). */
    val activeKey: String get() = keyFor(provider)

    override fun toString(): String = "AiSettings(provider=${provider.id}, model=$model, baseUrl=$baseUrl, " +
        "keys=${keys.filterValues { it.isNotEmpty() }.keys.map { it.id }}, deidentify=$deidentify)"

    companion object {
        const val DEFAULT_OLLAMA_URL = "http://localhost:11434"
    }
}

/** Everything the app keeps in DataStore preferences, as one immutable value (blueprint Section 5.2). */
data class AppSettings(
    val rigor: RatingSnapshot = RatingSnapshot.Default,
    /** Epoch day of the last rated session; 0 = never rated. */
    val rigorLastDay: Long = 0,
    val introSeen: Boolean = false,
    val consentAsked: Boolean = false,
    val telemetryOptIn: Boolean = false,
    /** Random UUID created at the first opt-in; empty until then. */
    val participantId: String = "",
    val ai: AiSettings = AiSettings(),
    val haptics: Boolean = true,
    val soundEffects: Boolean = true,
    val reduceMotion: Boolean = false,
    /** Worker override for fuzzing and sweeps; 0 = the platform default. */
    val fuzzWorkers: Int = 0,
    val sessionSeed: Long = DEFAULT_SESSION_SEED,
    /** Case to reopen on the Bench, or null. */
    val lastCaseId: String? = null,
    /** Epoch day the Daily Case was picked for; 0 = never. */
    val dailyCaseDay: Long = 0,
    val dailyCaseId: String? = null,
    /** Version of the installed bundled corpus; 0 = not installed. */
    val corpusVersion: Int = 0,
    /** The guided spotlight tour was finished or skipped once; it auto-starts only while this is false. */
    val tourSeen: Boolean = false,
) {
    companion object {
        const val DEFAULT_SESSION_SEED = 42L

        val Default = AppSettings()
    }
}
