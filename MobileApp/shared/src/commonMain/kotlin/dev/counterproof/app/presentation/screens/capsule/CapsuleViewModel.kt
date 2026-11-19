package dev.counterproof.app.presentation.screens.capsule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CapsuleRepository
import dev.counterproof.app.domain.model.Capsule
import dev.counterproof.app.domain.usecase.CapsuleCheck
import dev.counterproof.app.domain.usecase.VerifyCapsuleUseCase
import dev.counterproof.app.domain.usecase.capsulePlatformName
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.engine.capsule.CapsuleError
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.capsule.VerifyOutcome
import dev.counterproof.app.presentation.components.capsule.CapsuleCardUi
import dev.counterproof.app.presentation.components.capsule.CapsuleLaneUi
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus
import dev.counterproof.app.presentation.components.common.VisibleSource
import dev.counterproof.app.util.AppUtil
import dev.counterproof.app.util.Platform
import dev.counterproof.app.util.getPlatform
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One proof capsule (blueprint Sections 4.5 and 7.1). With a [capsuleId] it shows the stored capsule at once and
 * verifies it on this device ([VerifyCapsuleUseCase.verifyStored]); with an empty id it opens in Import mode (paste a
 * `cp1.` token, or open a `.cproof` file through the screen shell). [CapsuleUiEvent.ImportToken] decodes, re-runs and
 * stores a capsule ([VerifyCapsuleUseCase.importAndVerify]) and switches to it, or shows the exact codec error.
 *
 * Share hands the token to [AppUtil.shareText] (the Android share sheet; the desktop clipboard, so desktop says
 * "Copied"). Open on Bench opens the capsule's case through [BenchSessionHolder].
 */
class CapsuleViewModel(
    capsuleId: String,
    private val capsules: CapsuleRepository,
    private val verifyCapsule: VerifyCapsuleUseCase,
    private val benchSession: BenchSessionHolder,
    private val appUtil: AppUtil,
    private val engineDispatcher: CoroutineDispatcher,
    private val platform: String = capsulePlatformName(),
    private val isDesktop: Boolean = getPlatform() == Platform.Desktop,
) : ViewModel() {
    private val _uiState = MutableStateFlow(CapsuleUiState(loading = capsuleId.isNotEmpty(), importing = capsuleId.isEmpty()))
    val uiState: StateFlow<CapsuleUiState> = _uiState.asStateFlow()

    private val _effects = Channel<CapsuleEffect>(Channel.BUFFERED)
    val effects: Flow<CapsuleEffect> = _effects.receiveAsFlow()

    /** The capsule on screen (changes after an import). */
    private var currentId: String? = capsuleId.ifEmpty { null }
    private var verifyJob: Job? = null

    init {
        currentId?.let { id -> viewModelScope.launch { load(id) } }
    }

    fun onUiEvent(event: CapsuleUiEvent) {
        when (event) {
            CapsuleUiEvent.Verify -> currentId?.let { verify(it) }

            CapsuleUiEvent.Share -> onShare()

            // The screen shell opens FileKit's saver and reports FileSaved; nothing to do until then.
            CapsuleUiEvent.SaveFile, CapsuleUiEvent.OpenFile, CapsuleUiEvent.Back -> Unit

            is CapsuleUiEvent.FileSaved -> _uiState.update {
                it.copy(
                    message = when {
                        event.error != null -> "Could not save the capsule: ${event.error}"
                        event.fileName != null -> "Saved ${event.fileName}"
                        else -> null
                    },
                )
            }

            is CapsuleUiEvent.FileUnreadable -> _uiState.update { it.copy(importing = true, importError = event.reason) }

            is CapsuleUiEvent.ImportTextChanged -> _uiState.update { it.copy(importText = event.text, importError = null) }

            is CapsuleUiEvent.ImportToken -> import(event.raw)

            CapsuleUiEvent.ImportAnother -> _uiState.update { it.copy(importing = true, importError = null, message = null) }

            CapsuleUiEvent.CancelImport -> _uiState.update { if (it.card != null) it.copy(importing = false, importError = null) else it }

            is CapsuleUiEvent.ToggleUnseal -> _uiState.update { s ->
                val card = s.card ?: return@update s
                s.copy(card = card.copy(lanes = card.lanes.map { if (it.index == event.lane) it.copy(expanded = !it.expanded) else it }))
            }

            CapsuleUiEvent.OpenOnBench -> {
                val caseId = _uiState.value.card?.caseId ?: return
                benchSession.open(caseId)
                _effects.trySend(CapsuleEffect.ShowBench)
            }
        }
    }

    private suspend fun load(id: String) {
        val stored = capsules.get(id).getOrNull()
        if (stored == null) {
            _uiState.update { it.copy(loading = false, error = "Capsule $id was not found.", importing = true) }
            return
        }
        _uiState.update { it.copy(loading = false, card = cardOf(stored, CapsuleVerifyStatus.Running)) }
        verify(id)
    }

    private fun verify(id: String) {
        verifyJob?.cancel()
        _uiState.update { s -> s.copy(card = s.card?.copy(verify = CapsuleVerifyStatus.Running), message = null) }
        verifyJob = viewModelScope.launch {
            val result = withContext(engineDispatcher) { verifyCapsule.verifyStored(id, platform) }
            result.fold(
                onSuccess = { check -> applyCheck(check) },
                onFailure = { e ->
                    _uiState.update { s -> s.copy(card = s.card?.copy(verify = CapsuleVerifyStatus.Idle, verifyDetail = "Could not verify: ${e.message ?: e::class.simpleName}")) }
                },
            )
        }
    }

    private fun import(raw: String) {
        // One import at a time: two concurrent imports of one token would both miss the dedupe and store it twice.
        if (_uiState.value.importBusy) return
        val text = raw.trim()
        when {
            text.isEmpty() -> {
                _uiState.update { it.copy(importError = "Paste a capsule token (cp1.…) first.") }
                return
            }

            text.length > MAX_IMPORT_CHARS -> {
                _uiState.update { it.copy(importError = "That text is too large to be a capsule.") }
                return
            }
        }
        _uiState.update { it.copy(importBusy = true, importError = null, message = null) }
        viewModelScope.launch {
            val result = withContext(engineDispatcher) { verifyCapsule.importAndVerify(text, platform) }
            result.fold(
                onSuccess = { check ->
                    when (check) {
                        is CapsuleCheck.Rejected -> _uiState.update { it.copy(importBusy = false, importError = CapsuleCodec.describe(check.error)) }

                        is CapsuleCheck.Checked -> {
                            verifyJob?.cancel()
                            currentId = check.capsule.id
                            _uiState.update { it.copy(importBusy = false, importing = false, importText = "", error = null, card = null) }
                            applyCheck(check)
                            _uiState.update { it.copy(message = if (check.isNew) "Imported" else "Already in your Ledger; verified again") }
                        }
                    }
                },
                onFailure = { e -> _uiState.update { it.copy(importBusy = false, importError = "Could not import: ${e.message ?: e::class.simpleName}") } },
            )
        }
    }

    private fun applyCheck(check: CapsuleCheck) {
        _uiState.update { s ->
            val expanded = s.card?.lanes?.filter { it.expanded }?.mapTo(HashSet()) { it.index }.orEmpty()
            val card = when (check) {
                is CapsuleCheck.Checked -> {
                    val proof = check.proof
                    val outcome = check.outcome
                    cardOf(check.capsule, statusOf(outcome)).copy(
                        verifyDetail = if (outcome is VerifyOutcome.Verified) null else CapsuleVerifier.describe(outcome),
                        stepsTotal = proof.expected.sumOf { it.steps },
                        laneCount = (outcome as? VerifyOutcome.Verified)?.laneCount ?: proof.lanes.size,
                        matchesOtherPlatform = check.matchesOtherPlatform,
                        caseId = proof.caseId,
                        note = proof.note,
                        lanes = proof.lanes.mapIndexed { i, lane ->
                            CapsuleLaneUi(
                                index = i,
                                label = lane.label,
                                role = lane.role,
                                sealed = lane.sealed,
                                expanded = i in expanded,
                                // Shown without `//@target` (Section 6.2); the embedded source stays as sealed.
                                lines = VisibleSource.linesOf(lane.source),
                                steps = proof.expected.firstOrNull { it.lane == i }?.steps,
                            )
                        },
                    )
                }

                is CapsuleCheck.Rejected -> {
                    val stored = check.capsule ?: return@update s.copy(importError = CapsuleCodec.describe(check.error))
                    val status = when (check.error) {
                        is CapsuleError.VmMismatch, is CapsuleError.UnsupportedFormat -> CapsuleVerifyStatus.Incompatible
                        else -> CapsuleVerifyStatus.Mismatch
                    }
                    cardOf(stored, status).copy(verifyDetail = CapsuleCodec.describe(check.error))
                }
            }
            s.copy(card = card, loading = false)
        }
    }

    private fun onShare() {
        val card = _uiState.value.card ?: return
        if (card.token.isEmpty()) return
        appUtil.shareText(card.title, card.token)
        if (isDesktop) _uiState.update { it.copy(message = "Copied") }
    }

    companion object {
        /** Imported text is capped like the platform readers (512 KB of UTF-8 is at most this many chars). */
        const val MAX_IMPORT_CHARS: Int = 512 * 1024

        fun statusOf(outcome: VerifyOutcome): CapsuleVerifyStatus = when (outcome) {
            is VerifyOutcome.Verified -> CapsuleVerifyStatus.Verified
            is VerifyOutcome.Mismatch, is VerifyOutcome.Invalid -> CapsuleVerifyStatus.Mismatch
            is VerifyOutcome.Incompatible -> CapsuleVerifyStatus.Incompatible
        }

        private fun cardOf(capsule: Capsule, status: CapsuleVerifyStatus) = CapsuleCardUi(
            id = capsule.id,
            title = capsule.title,
            hashHi = capsule.hashHi,
            origin = capsule.origin,
            originPlatform = capsule.originPlatform,
            verify = status,
            verifyDetail = capsule.verifyDetail.takeIf { status != CapsuleVerifyStatus.Running && !capsule.verifiedHere },
            token = capsule.token,
            caseId = capsule.caseId,
        )
    }
}
