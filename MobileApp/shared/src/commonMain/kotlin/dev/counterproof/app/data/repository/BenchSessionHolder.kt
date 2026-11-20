package dev.counterproof.app.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App-wide holder of the case open on the Bench. The Docket, the Daily Case and the Lineage screen open a case by
 * writing here; the Bench observes [openCaseId]. A Koin `single`.
 *
 * On Expanded windows Debrief, Capsule, Replay, Rulings and Tunnel are not pushed: the `InspectorRouter` posts an
 * [InspectorRequest] here and the Bench shows it in its right-hand Inspector (blueprint Section 7.1). The request is
 * held until the Bench [consumes][consumeInspectorRequest] it, so a Bench that is not on screen yet still picks it up.
 *
 * The Bench's fuzz key (F) does not run a fuzzer itself: it posts a [FuzzToggle] that the case's Rulings ViewModel
 * (the single owner of the live arbitration) consumes, even when that ViewModel is created after the request.
 */
class BenchSessionHolder {
    private val _openCaseId = MutableStateFlow<String?>(null)

    /** The id of the case on the Bench, or null when the Bench is empty. */
    val openCaseId: StateFlow<String?> = _openCaseId.asStateFlow()

    private val _inspectorRequest = MutableStateFlow<InspectorRequest?>(null)

    /** The newest Inspector request the Bench has not shown yet. */
    val inspectorRequest: StateFlow<InspectorRequest?> = _inspectorRequest.asStateFlow()

    private val _fuzzToggle = MutableStateFlow<FuzzToggle?>(null)

    /** The newest fuzz start/pause request no Rulings ViewModel has consumed yet. */
    val fuzzToggle: StateFlow<FuzzToggle?> = _fuzzToggle.asStateFlow()

    private var fuzzSerial = 0L

    /** Opens [caseId] on the Bench; a fuzz request for another case that nobody consumed is dropped. */
    fun open(caseId: String) {
        _openCaseId.value = caseId
        _fuzzToggle.value?.takeIf { it.caseId != caseId }?.let { consumeFuzzToggle(it) }
    }

    /** Empties the Bench and drops any unconsumed fuzz request. */
    fun close() {
        _openCaseId.value = null
        _fuzzToggle.value?.let { consumeFuzzToggle(it) }
    }

    /** Asks the Bench to show [request] in its Inspector (Expanded windows). */
    fun inspect(request: InspectorRequest) {
        _inspectorRequest.value = request
    }

    /** Clears [request] once the Bench has shown it (a newer request is kept). */
    fun consumeInspectorRequest(request: InspectorRequest) {
        _inspectorRequest.compareAndSet(request, null)
    }

    /** Asks the Rulings of [caseId] to start fuzzing, or to pause when it is running. */
    fun requestFuzzToggle(caseId: String) {
        _fuzzToggle.value = FuzzToggle(caseId, ++fuzzSerial)
    }

    /** Clears [toggle] once it was applied (a newer request is kept). */
    fun consumeFuzzToggle(toggle: FuzzToggle) {
        _fuzzToggle.compareAndSet(toggle, null)
    }
}

/** What the Expanded Bench Inspector should show. */
sealed interface InspectorRequest {
    data class Debrief(val sessionId: String) : InspectorRequest
    data class Capsule(val capsuleId: String) : InspectorRequest
    data class Replay(val witnessId: String) : InspectorRequest
    data class Rulings(val caseId: String) : InspectorRequest
    data class Tunnel(val caseId: String) : InspectorRequest
}

/** A start/pause request for the fuzzer of [caseId]; [serial] makes two presses two requests. */
data class FuzzToggle(val caseId: String, val serial: Long)
