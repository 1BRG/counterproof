package dev.counterproof.app.presentation.screens.capsule

import dev.counterproof.app.presentation.components.capsule.CapsuleCardUi

/** The Capsule screen (blueprint Section 7.1): one stored capsule, or Import mode when [card] is null. */
data class CapsuleUiState(
    /** A stored capsule is being read. */
    val loading: Boolean = false,
    val card: CapsuleCardUi? = null,
    /** Import mode: no capsule yet, or the reader chose "Import another". */
    val importing: Boolean = false,
    /** The pasted text in the import field. */
    val importText: String = "",
    /** An import is being decoded and verified. */
    val importBusy: Boolean = false,
    /** Why the last import was rejected (the exact [dev.counterproof.app.engine.capsule.CapsuleError] description). */
    val importError: String? = null,
    /** Transient feedback: "Copied", "Saved longest-run.cproof". */
    val message: String? = null,
    /** The stored capsule could not be loaded. */
    val error: String? = null,
) {
    /** The import panel is shown: explicit Import mode, or nothing to show. */
    val showImport: Boolean get() = importing || (card == null && !loading)
}

sealed interface CapsuleUiEvent {
    data object Verify : CapsuleUiEvent
    data object Share : CapsuleUiEvent

    /** Save the token as `<slug>.cproof`; the screen shell opens FileKit's saver and reports [FileSaved]. */
    data object SaveFile : CapsuleUiEvent

    /** The saver wrote [fileName], or failed with [error] (null for both when cancelled). */
    data class FileSaved(val fileName: String?, val error: String? = null) : CapsuleUiEvent

    /** Open a `.cproof` file; the screen shell runs FileKit's picker and sends [ImportToken] with its text. */
    data object OpenFile : CapsuleUiEvent

    /** The picked file could not be read (or is too large to be a capsule). */
    data class FileUnreadable(val reason: String) : CapsuleUiEvent

    data class ImportTextChanged(val text: String) : CapsuleUiEvent
    data class ImportToken(val raw: String) : CapsuleUiEvent

    /** Show the import panel again while viewing a capsule. */
    data object ImportAnother : CapsuleUiEvent

    /** Close the import panel and go back to the capsule on screen. */
    data object CancelImport : CapsuleUiEvent

    data class ToggleUnseal(val lane: Int) : CapsuleUiEvent
    data object OpenOnBench : CapsuleUiEvent
    data object Back : CapsuleUiEvent
}

/** One-off effects for the screen shell. */
sealed interface CapsuleEffect {
    /** The capsule's case is now open on the Bench; show it. */
    data object ShowBench : CapsuleEffect
}
