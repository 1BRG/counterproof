package dev.counterproof.app.presentation.screens.distill

import dev.counterproof.app.domain.usecase.DistillSuiteResult
import dev.counterproof.app.engine.distill.KotlinTestEmitter
import dev.counterproof.app.presentation.components.distill.KillMatrixUi

/**
 * A distilled suite on screen (blueprint Sections 4.5 and 7.1): the kill matrix with its greedy picks and the generated
 * `kotlin.test` source. Shared by the Distill route and the Rulings' inline Distill view.
 */
data class DistillUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val caseId: String = "",
    val caseTitle: String = "",
    val suiteId: String? = null,
    /** Null when a stored suite's matrix could not be rebuilt. */
    val matrix: KillMatrixUi? = null,
    val source: String = "",
    /** `MergeIntervalsDistilledTest.kt`. */
    val fileName: String = "DistilledTest.kt",
    val testCount: Int = 0,
    val candidateCount: Int = 0,
    val obligationCount: Int = 0,
    val uncoverableCount: Int = 0,
    /** Opened from the Ledger by suite id: Re-distill is offered. */
    val stored: Boolean = false,
    /** Why the matrix differs from what was stored, or that it is missing. */
    val matrixNote: String? = null,
    val busy: Boolean = false,
    val reduceMotion: Boolean = false,
    /** Transient feedback ("Copied", "Saved MergeIntervalsDistilledTest.kt"). */
    val message: String? = null,
) {
    val hasSource: Boolean get() = source.isNotEmpty()

    /** Whether this suite is a consensus (no tests, no checks) rather than an export; see [DistillSourceFormatter.Consensus]. */
    val consensus: DistillSourceFormatter.Consensus get() = DistillSourceFormatter.consensusOf(testCount, obligationCount, source)

    companion object {
        /** The state of a fresh [result] for [caseTitle]. */
        fun of(result: DistillSuiteResult, caseTitle: String, stored: Boolean = false): DistillUiState = DistillUiState(
            loading = false,
            caseId = result.suite.caseId,
            caseTitle = caseTitle,
            suiteId = result.suite.id,
            matrix = KillMatrixUi.of(result.matrix, result.distilled.set),
            source = result.kotlinSource,
            fileName = fileNameFor(caseTitle),
            testCount = result.distilled.set.tests.size,
            candidateCount = result.suite.candidateCount,
            obligationCount = result.suite.obligationCount,
            uncoverableCount = result.suite.uncoverableCount,
            stored = stored,
        )

        fun fileNameFor(caseTitle: String): String = KotlinTestEmitter.className(caseTitle.ifBlank { "Case" }) + ".kt"
    }
}

sealed interface DistillUiEvent {
    /** Copies the source (Android share sheet, desktop clipboard). */
    data object Copy : DistillUiEvent

    /** Asks the host to open FileKit's saver (the ViewModel ignores it). */
    data object SaveFile : DistillUiEvent

    /** The saver's result: the file name, or null when cancelled or failed ([error]). */
    data class FileSaved(val name: String?, val error: String? = null) : DistillUiEvent

    /** Distills the case again and stores a new suite. */
    data object Redistill : DistillUiEvent

    data object MessageShown : DistillUiEvent

    /** Handled by the host. */
    data object Back : DistillUiEvent
}
