package dev.counterproof.app.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App-wide holder of the case open on the Bench. The Docket, the Daily Case and the Lineage screen open a case by
 * writing here; the Bench observes [openCaseId]. A Koin `single`.
 *
 * On Expanded windows Debrief, Capsule and Replay are not pushed: the `InspectorRouter` posts an [InspectorRequest]
 * here and the Bench shows it in its right-hand Inspector (blueprint Section 7.1). The request is held until the Bench
 * [consumes][consumeInspectorRequest] it, so a Bench that is not on screen yet still picks it up.
 */
class BenchSessionHolder {
    private val _openCaseId = MutableStateFlow<String?>(null)

    /** The id of the case on the Bench, or null when the Bench is empty. */
    val openCaseId: StateFlow<String?> = _openCaseId.asStateFlow()

    private val _inspectorRequest = MutableStateFlow<InspectorRequest?>(null)

    /** The newest Inspector request the Bench has not shown yet. */
    val inspectorRequest: StateFlow<InspectorRequest?> = _inspectorRequest.asStateFlow()

    fun open(caseId: String) {
        _openCaseId.value = caseId
    }

    fun close() {
        _openCaseId.value = null
    }

    /** Asks the Bench to show [request] in its Inspector (Expanded windows). */
    fun inspect(request: InspectorRequest) {
        _inspectorRequest.value = request
    }

    /** Clears [request] once the Bench has shown it (a newer request is kept). */
    fun consumeInspectorRequest(request: InspectorRequest) {
        _inspectorRequest.compareAndSet(request, null)
    }
}

/** What the Expanded Bench Inspector should show. */
sealed interface InspectorRequest {
    data class Debrief(val sessionId: String) : InspectorRequest
    data class Capsule(val capsuleId: String) : InspectorRequest
    data class Replay(val witnessId: String) : InspectorRequest
}
