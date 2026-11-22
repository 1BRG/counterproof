package dev.counterproof.app.presentation.screens.telemetry

import dev.counterproof.app.domain.model.TelemetryTypeCount

/** One stored event in the raw viewer: [time] is ISO-8601 UTC and [payload] the compact `data` JSON. */
data class TelemetryRowUi(
    val seq: Long,
    val time: String,
    val type: String,
    val caseId: String?,
    val payload: String,
    val exported: Boolean = false,
    val importedFrom: String? = null,
)

/** Where an export stands. */
sealed interface TelemetryExportState {
    data object Idle : TelemetryExportState

    /** The JSONL is being built (or the save dialog is open). */
    data object Working : TelemetryExportState

    /** [count] events were written to [fileName]. */
    data class Saved(val fileName: String, val count: Int) : TelemetryExportState

    /** [count] events were handed to the share sheet (Android) or copied (desktop). */
    data class Shared(val count: Int) : TelemetryExportState

    data object NothingToExport : TelemetryExportState

    data class Failed(val reason: String) : TelemetryExportState
}

/**
 * The Telemetry screen (blueprint Sections 5.4 and 7.1): the opt-in, the participant (first 8 characters), counts, the
 * per-type chips, export state and the newest raw rows.
 */
data class TelemetryUiState(
    val loading: Boolean = true,
    val optIn: Boolean = false,
    /** The first 8 characters of the participant id, when recording. */
    val participantShort: String? = null,
    val count: Int = 0,
    val pending: Int = 0,
    val typeCounts: List<TelemetryTypeCount> = emptyList(),
    val rows: List<TelemetryRowUi> = emptyList(),
    val exportState: TelemetryExportState = TelemetryExportState.Idle,
    val confirmDelete: Boolean = false,
    val isDesktop: Boolean = false,
    val message: String? = null,
) {
    val canExport: Boolean get() = !loading && count > 0 && exportState != TelemetryExportState.Working
    val canExportPending: Boolean get() = canExport && pending > 0
    val canDelete: Boolean get() = !loading && count > 0
}

sealed interface TelemetryUiEvent {
    data class ToggleOptIn(val optIn: Boolean) : TelemetryUiEvent

    /** Build a JSONL export ([onlyPending]: only rows not exported yet) and ask the screen to save it. */
    data class Export(val onlyPending: Boolean) : TelemetryUiEvent

    /** The save dialog returned: the file's [name], or null with an [error] (both null when cancelled). */
    data class FileSaved(val name: String?, val error: String?) : TelemetryUiEvent

    /** Android: hand every own row to the share sheet (nothing is marked exported). */
    data object Share : TelemetryUiEvent

    data object DeleteAll : TelemetryUiEvent

    data object ConfirmDeleteAll : TelemetryUiEvent

    data object DismissDeleteAll : TelemetryUiEvent

    data object MessageShown : TelemetryUiEvent

    /** Handled by the screen (navigation). */
    data object Back : TelemetryUiEvent
}

/** One-shot effects for the screen shell. */
sealed interface TelemetryEffect {
    /** Open FileKit's saver for [fileName] and write [text] into the chosen file. */
    data class SaveFile(val fileName: String, val text: String) : TelemetryEffect
}

/** The consent sheet's state: [visible] once, after the first closed case, until a choice is made. */
data class TelemetryConsentUiState(val visible: Boolean = false)

sealed interface TelemetryConsentUiEvent {
    /** "Record my sessions". */
    data object Accept : TelemetryConsentUiEvent

    /** "Not now". */
    data object Decline : TelemetryConsentUiEvent

    /** The sheet was swiped or tapped away: same as "Not now", it never shows again. */
    data object Dismiss : TelemetryConsentUiEvent
}
