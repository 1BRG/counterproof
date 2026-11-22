package dev.counterproof.app.presentation.screens.telemetry

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.repository.TelemetryRepository
import dev.counterproof.app.data.telemetry.ExportBundle
import dev.counterproof.app.data.telemetry.TelemetryExporter
import dev.counterproof.app.data.telemetry.TelemetryLogger
import dev.counterproof.app.data.telemetry.TelemetryTime
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.domain.model.TelemetryRecord
import dev.counterproof.app.domain.model.TelemetryTypeCount
import dev.counterproof.app.util.AppUtil
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.coroutines.cancellation.CancellationException

/**
 * The Telemetry screen (blueprint Sections 5.4 and 7.1): the opt-in switch (through [TelemetryLogger.setOptIn], so the
 * change is logged), counts and per-type chips, the newest [ROWS] raw rows, JSONL export and Delete all.
 *
 * - **Export.** [TelemetryUiEvent.Export] flushes the logger, builds the JSONL with [TelemetryExporter] and emits
 *   [TelemetryEffect.SaveFile]; [TelemetryUiEvent.FileSaved] marks the exported rows only when the file was written.
 * - **Share** (Android) hands every own row to [AppUtil.shareText]; nothing is marked, since a share cannot be confirmed.
 * - **Delete all** asks for confirmation first.
 * - The raw viewer never shows `matchedTruth` (a ruling's stored truth stays hidden on screen; the export keeps it).
 */
class TelemetryViewModel(
    private val telemetry: TelemetryLogger,
    private val repository: TelemetryRepository,
    private val exporter: TelemetryExporter,
    settings: SettingsRepository,
    private val appUtil: AppUtil,
    private val isDesktop: Boolean = getPlatform() == Platform.Desktop,
) : ViewModel() {
    private data class Local(
        val exportState: TelemetryExportState = TelemetryExportState.Idle,
        val confirmDelete: Boolean = false,
        val message: String? = null,
    )

    private val local = MutableStateFlow(Local())

    private val _effects = Channel<TelemetryEffect>(Channel.BUFFERED)
    val effects: Flow<TelemetryEffect> = _effects.receiveAsFlow()

    /** The bundle whose save dialog is open; marked exported once the file is written. */
    private var awaitingSave: ExportBundle? = null

    val uiState: StateFlow<TelemetryUiState> = combine(
        combine(settings.settings, repository.observeLatest(ROWS), repository.observeCount(), repository.observePendingCount(), repository.observeCountByType()) { app, rows, count, pending, types ->
            stateOf(app, rows, count, pending, types)
        },
        local,
    ) { state, l -> state.copy(exportState = l.exportState, confirmDelete = l.confirmDelete, message = l.message) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TelemetryUiState(isDesktop = isDesktop))

    fun onUiEvent(event: TelemetryUiEvent) {
        when (event) {
            is TelemetryUiEvent.ToggleOptIn -> viewModelScope.launch { telemetry.setOptIn(event.optIn) }

            is TelemetryUiEvent.Export -> export(event.onlyPending)

            is TelemetryUiEvent.FileSaved -> fileSaved(event.name, event.error)

            TelemetryUiEvent.Share -> share()

            TelemetryUiEvent.DeleteAll -> local.update { it.copy(confirmDelete = true) }

            TelemetryUiEvent.DismissDeleteAll -> local.update { it.copy(confirmDelete = false) }

            TelemetryUiEvent.ConfirmDeleteAll -> {
                local.update { it.copy(confirmDelete = false) }
                viewModelScope.launch {
                    telemetry.flush()
                    val result = repository.deleteAll()
                    local.update {
                        it.copy(
                            exportState = TelemetryExportState.Idle,
                            message = if (result.isSuccess) DELETED else "Could not delete: ${result.exceptionOrNull()?.message}",
                        )
                    }
                }
            }

            TelemetryUiEvent.MessageShown -> local.update { it.copy(message = null) }

            TelemetryUiEvent.Back -> Unit
        }
    }

    private fun export(onlyPending: Boolean) {
        if (!begin()) return
        viewModelScope.launch {
            val bundle = build(onlyPending) ?: return@launch
            awaitingSave = bundle
            _effects.trySend(TelemetryEffect.SaveFile(bundle.fileName, bundle.text))
        }
    }

    private fun fileSaved(name: String?, error: String?) {
        val bundle = awaitingSave
        awaitingSave = null
        when {
            name != null && bundle != null -> viewModelScope.launch {
                val state = try {
                    exporter.markExported(bundle.maxSeq)
                    TelemetryExportState.Saved(name, bundle.count)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    TelemetryExportState.Failed("Saved $name, but the rows could not be marked: ${e.message}")
                }
                local.update { it.copy(exportState = state) }
            }

            error != null -> local.update { it.copy(exportState = TelemetryExportState.Failed(error)) }

            // Cancelled: nothing was written and nothing is marked.
            else -> local.update { it.copy(exportState = TelemetryExportState.Idle) }
        }
    }

    private fun share() {
        if (!begin()) return
        viewModelScope.launch {
            val bundle = build(onlyPending = false) ?: return@launch
            appUtil.shareText(SHARE_TITLE, bundle.text)
            local.update { it.copy(exportState = TelemetryExportState.Shared(bundle.count)) }
        }
    }

    /** Starts an export unless one is running. */
    private fun begin(): Boolean {
        if (local.value.exportState == TelemetryExportState.Working) return false
        local.update { it.copy(exportState = TelemetryExportState.Working) }
        return true
    }

    /** The export, after every queued event was written; null (with the state set) when empty or failed. */
    private suspend fun build(onlyPending: Boolean): ExportBundle? {
        val bundle = try {
            telemetry.flush()
            exporter.build(onlyPending)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            local.update { it.copy(exportState = TelemetryExportState.Failed(e.message ?: e::class.simpleName ?: "export failed")) }
            return null
        }
        if (bundle.isEmpty) {
            local.update { it.copy(exportState = TelemetryExportState.NothingToExport) }
            return null
        }
        return bundle
    }

    private fun stateOf(app: AppSettings?, rows: List<TelemetryRecord>, count: Int, pending: Int, types: List<TelemetryTypeCount>): TelemetryUiState {
        val optIn = app?.telemetryOptIn == true && app.participantId.isNotBlank()
        return TelemetryUiState(
            loading = app == null,
            optIn = optIn,
            participantShort = app?.participantId?.takeIf { optIn }?.take(PARTICIPANT_PREFIX),
            count = count,
            pending = pending,
            typeCounts = types,
            rows = rows.map { it.toUi() },
            isDesktop = isDesktop,
        )
    }

    companion object {
        /** How many of the newest rows the raw viewer shows. */
        const val ROWS = 200
        const val PARTICIPANT_PREFIX = 8
        const val SHARE_TITLE = "Counterproof telemetry"
        const val DELETED = "Deleted every stored event"
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Payload keys the raw viewer leaves out (a ruling's stored truth). */
        val HIDDEN_KEYS: Set<String> = setOf("matchedTruth")

        fun TelemetryRecord.toUi(): TelemetryRowUi = TelemetryRowUi(
            seq = seq,
            time = TelemetryTime.isoUtc(at),
            type = type,
            caseId = caseId,
            payload = displayPayload(payloadJson),
            exported = exported,
            importedFrom = importedFrom,
        )

        /** [json] compacted, without [HIDDEN_KEYS]; text that is not a JSON object is shown as it is. */
        fun displayPayload(json: String): String = try {
            val obj = Json.parseToJsonElement(json) as? JsonObject ?: return json
            JsonObject(obj.filterKeys { it !in HIDDEN_KEYS }).toString()
        } catch (e: IllegalArgumentException) {
            json
        }
    }
}

/**
 * The one-time consent sheet (blueprint Section 5.4): visible once the first case is closed while the consent has not
 * been asked. "Record my sessions" opts in through [TelemetryLogger.setOptIn] (participant id created, `consent.changed`
 * logged); "Not now" and dismissing only mark the consent asked, so the sheet never shows again. The host decides
 * when it may appear (never over another sheet).
 */
class TelemetryConsentViewModel(
    private val settings: SettingsRepository,
    cases: CaseRepository,
    private val telemetry: TelemetryLogger,
) : ViewModel() {
    /**
     * A choice was made here: the sheet goes away at once, before the settings write lands. Once the stored
     * `consentAsked` is set it decides again, so a Clear user data (which resets it while the app runs) asks anew.
     */
    private val decided = MutableStateFlow(false)

    init {
        viewModelScope.launch { settings.settings.collect { if (it?.consentAsked == true) decided.value = false } }
    }

    val uiState: StateFlow<TelemetryConsentUiState> = combine(settings.settings, cases.observeAll(), decided) { app, all, done ->
        TelemetryConsentUiState(visible = app != null && !app.consentAsked && !done && all.any { it.isClosed })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), TelemetryConsentUiState())

    fun onUiEvent(event: TelemetryConsentUiEvent) {
        // A tap that arrives after the choice (or after the sheet went) is ignored.
        if (decided.value || settings.settings.value?.consentAsked != false) return
        decided.value = true
        viewModelScope.launch {
            when (event) {
                TelemetryConsentUiEvent.Accept -> telemetry.setOptIn(true)
                TelemetryConsentUiEvent.Decline, TelemetryConsentUiEvent.Dismiss -> telemetry.declineConsent()
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
