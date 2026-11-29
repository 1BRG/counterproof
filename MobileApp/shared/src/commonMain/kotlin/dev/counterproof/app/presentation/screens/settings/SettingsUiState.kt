package dev.counterproof.app.presentation.screens.settings

import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.AppSettings

/** Settings' Ollama "Test connection" (desktop only). */
sealed interface OllamaTestState {
    data object Idle : OllamaTestState

    data object Testing : OllamaTestState

    /** Reached; [models] are the installed model names (possibly none). */
    data class Connected(val models: List<String>) : OllamaTestState

    data class Failed(val message: String) : OllamaTestState
}

/** A cloud provider's stored key as Settings shows it: [masked] is `••••1234`, or null when no key is set. */
data class ApiKeyUi(val kind: AiProviderKind, val masked: String?) {
    val isSet: Boolean get() = masked != null
}

/**
 * Settings (blueprint Section 7.1). Never holds an API key: only [keys]' masked forms. A new key is typed into a field
 * the screen owns and reaches the view model once, in [SettingsUiEvent.SaveApiKey].
 */
data class SettingsUiState(
    val loading: Boolean = true,
    val isDesktop: Boolean = false,
    val provider: AiProviderKind = AiProviderKind.NONE,
    /** The model field as typed; blank means [defaultModel]. */
    val model: String = "",
    val defaultModel: String = "",
    val modelSuggestions: List<String> = emptyList(),
    /** The Ollama address as typed (desktop only). */
    val baseUrl: String = AiSettings.DEFAULT_OLLAMA_URL,
    val keys: List<ApiKeyUi> = AiProviderKind.cloud.map { ApiKeyUi(it, null) },
    val deidentify: Boolean = true,
    val ollamaTest: OllamaTestState = OllamaTestState.Idle,
    val haptics: Boolean = true,
    val soundEffects: Boolean = true,
    val reduceMotion: Boolean = false,
    /** 0 means the platform default, [defaultParallelism]. */
    val fuzzWorkers: Int = 0,
    val defaultParallelism: Int = 1,
    /** The seed field as typed. */
    val seedText: String = AppSettings.DEFAULT_SESSION_SEED.toString(),
    val seedError: String? = null,
    val confirmDelete: Boolean = false,
    val deleting: Boolean = false,
) {
    /** The providers offered here: Ollama only on desktop. */
    val providers: List<AiProviderKind>
        get() = AiProviderKind.entries.filter { it != AiProviderKind.OLLAMA || isDesktop }

    val isCloud: Boolean get() = provider.isCloud
    val isOllama: Boolean get() = provider == AiProviderKind.OLLAMA

    /** The contest demo server: no key and no model to pick (the proxy forces its own model). */
    val isDemo: Boolean get() = provider == AiProviderKind.DEMO

    /** The selected cloud provider's key, or null. */
    val activeKey: ApiKeyUi? get() = keys.firstOrNull { it.kind == provider }

    /** The fuzz worker count in effect. */
    val effectiveFuzzWorkers: Int get() = if (fuzzWorkers == 0) defaultParallelism else fuzzWorkers

    val canDecreaseWorkers: Boolean get() = fuzzWorkers > 0
    val canIncreaseWorkers: Boolean get() = fuzzWorkers < SettingsViewModel.MAX_FUZZ_WORKERS
}

sealed interface SettingsUiEvent {
    data class ProviderChanged(val kind: AiProviderKind) : SettingsUiEvent

    data class ModelChanged(val model: String) : SettingsUiEvent

    data class BaseUrlChanged(val url: String) : SettingsUiEvent

    /** Stores [key] for cloud provider [kind]. */
    data class SaveApiKey(val kind: AiProviderKind, val key: String) : SettingsUiEvent {
        override fun toString(): String = "SaveApiKey(kind=${kind.id}, key=<hidden>)"
    }

    data class ClearApiKey(val kind: AiProviderKind) : SettingsUiEvent

    data class DeidentifyToggled(val enabled: Boolean) : SettingsUiEvent

    data object TestOllamaConnection : SettingsUiEvent

    data class HapticsToggled(val enabled: Boolean) : SettingsUiEvent

    data class SoundEffectsToggled(val enabled: Boolean) : SettingsUiEvent

    data class ReduceMotionToggled(val enabled: Boolean) : SettingsUiEvent

    /** 0 = the platform default, else 1 to [SettingsViewModel.MAX_FUZZ_WORKERS]. */
    data class FuzzWorkersChanged(val workers: Int) : SettingsUiEvent

    data class SessionSeedChanged(val text: String) : SettingsUiEvent

    data object RequestDeleteAllData : SettingsUiEvent

    data object ConfirmDeleteAllData : SettingsUiEvent

    data object DismissDeleteAllData : SettingsUiEvent

    data object Back : SettingsUiEvent
}

sealed interface SettingsEffect {
    data class Message(val text: String) : SettingsEffect

    /** "Delete all data" finished; the screen may leave. */
    data object DataCleared : SettingsEffect
}
