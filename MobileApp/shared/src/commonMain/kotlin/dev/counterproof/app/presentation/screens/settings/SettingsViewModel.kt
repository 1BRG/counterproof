package dev.counterproof.app.presentation.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.ai.provider.ModelCatalog
import dev.counterproof.app.ai.provider.OllamaClientProbe
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.domain.model.AiProviderKind
import dev.counterproof.app.domain.model.AiSettings
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.usecase.ClearUserDataUseCase
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.getPlatform
import dev.counterproof.app.util.platformEngineParallelism
import io.ktor.client.HttpClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Settings (blueprint Section 7.1): the AI provider, model, keys and de-identification; the Ollama test on desktop;
 * Bench and engine preferences; and "Delete all data".
 *
 * Fields reflect what was typed at once and are persisted through [SettingsRepository.update] (which writes only changed
 * keys). API keys go straight from [SettingsUiEvent.SaveApiKey] into the repository; the state only ever holds their
 * masked form, and nothing here logs them.
 */
class SettingsViewModel(
    private val settings: SettingsRepository,
    private val clearUserData: ClearUserDataUseCase,
    private val httpClient: HttpClient,
    private val isDesktop: Boolean = getPlatform() == Platform.Desktop,
    defaultParallelism: Int = platformEngineParallelism(),
) : ViewModel() {
    private val _uiState = MutableStateFlow(SettingsUiState(isDesktop = isDesktop, defaultParallelism = defaultParallelism))
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _effects = Channel<SettingsEffect>(Channel.BUFFERED)
    val effects: Flow<SettingsEffect> = _effects.receiveAsFlow()

    private var testJob: Job? = null

    init {
        viewModelScope.launch { show(settings.current()) }
    }

    fun onUiEvent(event: SettingsUiEvent) {
        if (_uiState.value.loading && event != SettingsUiEvent.Back) return
        when (event) {
            is SettingsUiEvent.ProviderChanged -> changeProvider(event.kind)

            is SettingsUiEvent.ModelChanged -> {
                _uiState.update { it.copy(model = event.model) }
                persist { it.copy(ai = it.ai.copy(model = event.model.trim())) }
            }

            is SettingsUiEvent.BaseUrlChanged -> {
                testJob?.cancel()
                _uiState.update { it.copy(baseUrl = event.url, ollamaTest = OllamaTestState.Idle) }
                persist { it.copy(ai = it.ai.copy(baseUrl = event.url.trim())) }
            }

            is SettingsUiEvent.SaveApiKey -> saveKey(event.kind, event.key)

            is SettingsUiEvent.ClearApiKey -> clearKey(event.kind)

            is SettingsUiEvent.DeidentifyToggled -> {
                _uiState.update { it.copy(deidentify = event.enabled) }
                persist { it.copy(ai = it.ai.copy(deidentify = event.enabled)) }
            }

            SettingsUiEvent.TestOllamaConnection -> testOllama()

            is SettingsUiEvent.HapticsToggled -> {
                _uiState.update { it.copy(haptics = event.enabled) }
                persist { it.copy(haptics = event.enabled) }
            }

            is SettingsUiEvent.SoundEffectsToggled -> {
                _uiState.update { it.copy(soundEffects = event.enabled) }
                persist { it.copy(soundEffects = event.enabled) }
            }

            is SettingsUiEvent.ReduceMotionToggled -> {
                _uiState.update { it.copy(reduceMotion = event.enabled) }
                persist { it.copy(reduceMotion = event.enabled) }
            }

            is SettingsUiEvent.FuzzWorkersChanged -> changeWorkers(event.workers)

            is SettingsUiEvent.SessionSeedChanged -> changeSeed(event.text)

            SettingsUiEvent.RequestDeleteAllData -> _uiState.update { if (it.deleting) it else it.copy(confirmDelete = true) }

            SettingsUiEvent.DismissDeleteAllData -> _uiState.update { it.copy(confirmDelete = false) }

            SettingsUiEvent.ConfirmDeleteAllData -> deleteAll()

            SettingsUiEvent.Back -> Unit
        }
    }

    private fun changeProvider(kind: AiProviderKind) {
        if (kind == AiProviderKind.OLLAMA && !isDesktop) {
            message("Ollama runs on desktop only.")
            return
        }
        if (kind == _uiState.value.provider) return
        testJob?.cancel()
        _uiState.update {
            it.copy(
                provider = kind,
                model = "",
                defaultModel = ModelCatalog.defaultModelId(kind),
                modelSuggestions = ModelCatalog.suggestions(kind),
                ollamaTest = OllamaTestState.Idle,
            )
        }
        // Model ids belong to one provider: a new provider starts on its default.
        persist { it.copy(ai = it.ai.copy(provider = kind, model = "")) }
    }

    private fun saveKey(kind: AiProviderKind, key: String) {
        if (!kind.isCloud) return
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            message("Enter a key first.")
            return
        }
        viewModelScope.launch {
            val saved = settings.update { it.copy(ai = it.ai.copy(keys = it.ai.keys + (kind to trimmed))) }
            _uiState.update { it.copy(keys = keysOf(saved.ai)) }
            message("${providerName(kind)} key saved.")
        }
    }

    private fun clearKey(kind: AiProviderKind) {
        if (!kind.isCloud) return
        viewModelScope.launch {
            val saved = settings.update { it.copy(ai = it.ai.copy(keys = it.ai.keys - kind)) }
            _uiState.update { it.copy(keys = keysOf(saved.ai)) }
            message("${providerName(kind)} key cleared.")
        }
    }

    private fun testOllama() {
        val state = _uiState.value
        if (!isDesktop || state.ollamaTest == OllamaTestState.Testing) return
        val url = state.baseUrl
        _uiState.update { it.copy(ollamaTest = OllamaTestState.Testing) }
        testJob = viewModelScope.launch {
            val result = OllamaClientProbe.fetchInstalledModels(httpClient, url)
            val next = result.fold(
                onSuccess = { OllamaTestState.Connected(it) },
                onFailure = { OllamaTestState.Failed(it.message ?: "Could not reach Ollama.") },
            )
            _uiState.update { if (it.baseUrl == url) it.copy(ollamaTest = next) else it }
        }
    }

    private fun changeWorkers(workers: Int) {
        if (workers != 0 && workers !in 1..MAX_FUZZ_WORKERS) {
            message("Fuzz workers must be Auto (0) or 1 to $MAX_FUZZ_WORKERS.")
            return
        }
        _uiState.update { it.copy(fuzzWorkers = workers) }
        persist { it.copy(fuzzWorkers = workers) }
    }

    private fun changeSeed(text: String) {
        val seed = text.trim().toLongOrNull()
        val error = when {
            seed == null -> "Enter a whole number."
            seed < 0 -> "The seed cannot be negative."
            else -> null
        }
        _uiState.update { it.copy(seedText = text, seedError = error) }
        if (seed != null && error == null) persist { it.copy(sessionSeed = seed) }
    }

    private fun deleteAll() {
        if (_uiState.value.deleting) return
        _uiState.update { it.copy(confirmDelete = false, deleting = true) }
        viewModelScope.launch {
            testJob?.cancel()
            val result = clearUserData()
            show(settings.current())
            _uiState.update { it.copy(deleting = false) }
            result.fold(
                onSuccess = {
                    message("All your data was deleted. The bundled cases are ready again.")
                    _effects.send(SettingsEffect.DataCleared)
                },
                onFailure = { message("Could not delete everything: ${it.message ?: it::class.simpleName}") },
            )
        }
    }

    private fun show(s: AppSettings) {
        val provider = s.ai.provider.takeUnless { it == AiProviderKind.OLLAMA && !isDesktop } ?: AiProviderKind.NONE
        _uiState.update {
            it.copy(
                loading = false,
                provider = provider,
                model = if (provider == s.ai.provider) s.ai.model else "",
                defaultModel = ModelCatalog.defaultModelId(provider),
                modelSuggestions = ModelCatalog.suggestions(provider),
                baseUrl = s.ai.baseUrl,
                keys = keysOf(s.ai),
                deidentify = s.ai.deidentify,
                ollamaTest = OllamaTestState.Idle,
                haptics = s.haptics,
                soundEffects = s.soundEffects,
                reduceMotion = s.reduceMotion,
                fuzzWorkers = s.fuzzWorkers.takeIf { w -> w in 0..MAX_FUZZ_WORKERS } ?: 0,
                seedText = s.sessionSeed.toString(),
                seedError = null,
            )
        }
    }

    private fun persist(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settings.update(transform) }
    }

    private fun message(text: String) {
        _effects.trySend(SettingsEffect.Message(text))
    }

    companion object {
        const val MAX_FUZZ_WORKERS = 16
        private const val MASK = "••••"
        private const val MIN_LENGTH_FOR_TAIL = 8

        /** `••••` and the key's last four characters (only the dots for a short key); null for no key. */
        fun maskKey(key: String): String? {
            val k = key.trim()
            if (k.isEmpty()) return null
            return if (k.length >= MIN_LENGTH_FOR_TAIL) MASK + k.takeLast(4) else MASK
        }

        fun keysOf(ai: AiSettings): List<ApiKeyUi> = AiProviderKind.cloud.map { ApiKeyUi(it, maskKey(ai.keyFor(it))) }

        fun providerName(kind: AiProviderKind): String = when (kind) {
            AiProviderKind.NONE -> "None"
            AiProviderKind.DEMO -> "Counterproof Server"
            AiProviderKind.OPENAI -> "OpenAI"
            AiProviderKind.ANTHROPIC -> "Anthropic"
            AiProviderKind.GOOGLE -> "Google"
            AiProviderKind.OPENROUTER -> "OpenRouter"
            AiProviderKind.OLLAMA -> "Ollama"
        }
    }
}
