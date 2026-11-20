package dev.counterproof.app.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App-wide holder of the case open on the Bench. The Docket, the Daily Case and the Lineage screen open a case by
 * writing here; the Bench observes [focus] (others may watch [openCaseId]). A Koin `single`.
 *
 * The Lineage screen opens a Lineage case focused on one adjacent pair of revisions `(S_i, S_i+1)`: [focus] carries
 * that pair index, so reopening the same case on another pair is a new focus the Bench reacts to.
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

    private val _focus = MutableStateFlow<BenchFocus?>(null)

    /** The case on the Bench and, for a Lineage case opened from the Lineage screen, its pair; null when empty. */
    val focus: StateFlow<BenchFocus?> = _focus.asStateFlow()

    /** The Lineage pair the Bench is focused on, or null (any pair). */
    val lineagePair: Int? get() = _focus.value?.lineagePair

    private val _inspectorRequest = MutableStateFlow<InspectorRequest?>(null)

    /** The newest Inspector request the Bench has not shown yet. */
    val inspectorRequest: StateFlow<InspectorRequest?> = _inspectorRequest.asStateFlow()

    private val _fuzzToggle = MutableStateFlow<FuzzToggle?>(null)

    /** The newest fuzz start/pause request no Rulings ViewModel has consumed yet. */
    val fuzzToggle: StateFlow<FuzzToggle?> = _fuzzToggle.asStateFlow()

    private var fuzzSerial = 0L

    /**
     * Opens [caseId] on the Bench, focused on Lineage pair [lineagePair] (null = the first pair that separates); a fuzz
     * request for another case that nobody consumed is dropped.
     */
    fun open(caseId: String, lineagePair: Int? = null) {
        _focus.value = BenchFocus(caseId, lineagePair)
        _openCaseId.value = caseId
        _fuzzToggle.value?.takeIf { it.caseId != caseId }?.let { consumeFuzzToggle(it) }
    }

    /** Empties the Bench and drops any unconsumed fuzz request. */
    fun close() {
        _focus.value = null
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

/** What the Bench shows: [caseId], focused on Lineage pair [lineagePair] `(S_i, S_i+1)` when set. */
data class BenchFocus(val caseId: String, val lineagePair: Int? = null)

/** What the Expanded Bench Inspector should show. */
sealed interface InspectorRequest {
    data class Debrief(val sessionId: String) : InspectorRequest
    data class Capsule(val capsuleId: String) : InspectorRequest

    /** Replay [witnessId], with the playhead on [initialStep] when it is set. */
    data class Replay(val witnessId: String, val initialStep: Long? = null) : InspectorRequest
    data class Rulings(val caseId: String) : InspectorRequest
    data class Tunnel(val caseId: String) : InspectorRequest
}

/** A start/pause request for the fuzzer of [caseId]; [serial] makes two presses two requests. */
data class FuzzToggle(val caseId: String, val serial: Long)
