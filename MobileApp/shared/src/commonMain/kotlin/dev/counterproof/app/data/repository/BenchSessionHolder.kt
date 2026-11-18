package dev.counterproof.app.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App-wide holder of the case open on the Bench. The Docket, the Daily Case and the Lineage screen open a case by
 * writing here; the Bench observes [openCaseId]. A Koin `single`.
 */
class BenchSessionHolder {
    private val _openCaseId = MutableStateFlow<String?>(null)

    /** The id of the case on the Bench, or null when the Bench is empty. */
    val openCaseId: StateFlow<String?> = _openCaseId.asStateFlow()

    fun open(caseId: String) {
        _openCaseId.value = caseId
    }

    fun close() {
        _openCaseId.value = null
    }
}
