package dev.counterproof.app.presentation.screens.debrief

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.RatingRepository
import dev.counterproof.app.data.repository.RulingRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.CaseSummary
import dev.counterproof.app.domain.model.ProbeAttempt
import dev.counterproof.app.domain.model.RatingHistoryEntry
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.domain.usecase.ArbitrateUseCase
import dev.counterproof.app.domain.usecase.RunBoutUseCase
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.engine.bots.Prober
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.debrief.AttemptClassifier
import dev.counterproof.app.engine.debrief.AttemptFacts
import dev.counterproof.app.engine.debrief.AttemptGrade
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.rating.RatingBands
import dev.counterproof.app.presentation.components.rulings.RulingText
import dev.counterproof.app.presentation.screens.bench.state.RunController
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The Debrief of one Bench session (blueprint Sections 1.2 step 7, 4.5 and 7.1): every probe with its grade and how
 * far a witness could shrink, Efficiency, the Rigor change and band, your witness against the case's reference, the
 * case's Resilience change and family.
 *
 * Everything is read from what [ConcludeSessionUseCase][dev.counterproof.app.domain.usecase.ConcludeSessionUseCase]
 * stored: the session row, its attempts (grades as written), its witnesses, the case and its manifest, and the
 * rating history rows the session appended (the row before is the "before" value). An unfinished session shows its
 * current grades and no rating change.
 *
 * Events: [DebriefUiEvent.Seal] seals the session's best witness and asks the host to open the capsule;
 * [DebriefUiEvent.NextCase] opens the next unsolved case in corpus order (else the next case) through
 * [BenchSessionHolder]; [DebriefUiEvent.OpenReplay] asks the host to replay the witness; [DebriefUiEvent.Distill] asks
 * it to open Distill for the case; [DebriefUiEvent.StartBout] asks it to open a Bout on the case against the prober of
 * [roster] rated closest to your current Rigor (none on Arbitrate cases); [DebriefUiEvent.AskDetective] asks it to start
 * the Detective on the session's witness.
 *
 * Arbitrate sessions list their rulings from [rulings] (this session's, oldest first), each masked through
 * `Ruling.revealedIf` with `ArbitrateUseCase.revealsTruth`, so the stored truth never shows before the case is closed
 * by a concluded arbitration (a reset keeps the case closed but hides it again).
 */
class DebriefViewModel(
    private val sessionId: String,
    private val sessions: SessionRepository,
    private val witnesses: WitnessRepository,
    private val cases: CaseRepository,
    private val ratings: RatingRepository,
    private val sealWitness: SealWitnessUseCase,
    private val benchSession: BenchSessionHolder,
    private val rulings: RulingRepository? = null,
    private val roster: List<Prober> = emptyList(),
) : ViewModel() {
    private val _uiState = MutableStateFlow(DebriefUiState(sessionId = sessionId))
    val uiState: StateFlow<DebriefUiState> = _uiState.asStateFlow()

    private val _effects = Channel<DebriefEffect>(Channel.BUFFERED)
    val effects: Flow<DebriefEffect> = _effects.receiveAsFlow()

    init {
        viewModelScope.launch { load() }
    }

    fun onUiEvent(event: DebriefUiEvent) {
        when (event) {
            DebriefUiEvent.OpenReplay -> _uiState.value.witnessId?.let { _effects.trySend(DebriefEffect.OpenReplay(it)) }

            DebriefUiEvent.Seal -> seal()

            DebriefUiEvent.NextCase -> viewModelScope.launch { openNextCase() }

            DebriefUiEvent.Distill -> _uiState.value.caseId?.let { _effects.trySend(DebriefEffect.OpenDistill(it)) }

            DebriefUiEvent.StartBout -> {
                val s = _uiState.value
                val caseId = s.caseId
                val proberId = s.boutOpponentId
                if (s.canBout && caseId != null && proberId != null) _effects.trySend(DebriefEffect.OpenBout(caseId, proberId))
            }

            DebriefUiEvent.AskDetective -> {
                val s = _uiState.value
                val caseId = s.caseId
                val witnessId = s.witnessId
                if (caseId != null && witnessId != null) _effects.trySend(DebriefEffect.OpenDetective(caseId, witnessId))
            }

            // Back is the host's.
            DebriefUiEvent.Back -> Unit
        }
    }

    private suspend fun load() {
        val session = sessions.get(sessionId).getOrNull()
        if (session == null) {
            _uiState.update { it.copy(loading = false, error = "Session $sessionId was not found.") }
            return
        }
        val attempts = sessions.attempts(sessionId).getOrNull().orEmpty()
        val found = witnesses.bySession(sessionId).getOrNull().orEmpty()
        val summary = cases.getCase(session.caseId).getOrNull()
        val manifest = cases.loadSpec(session.caseId).getOrNull()?.manifest
        val graded = AttemptClassifier.classify(attempts.map { it.facts(found) }).associateBy { it.facts.ordinal }
        val best = found.filter { it.isMinimal }.maxByOrNull { it.createdAt } ?: found.maxByOrNull { it.createdAt }

        val (rigorBefore, rigorAfter) = ratingAround(BenchSession.ACTOR_ME, firstBefore = RatingSnapshot.Default)
            ?: (session.ratingBefore?.let { RatingSnapshot(it, 0.0, 0.0) } to session.ratingAfter?.let { RatingSnapshot(it, 0.0, 0.0) })
        val caseFirst = manifest?.resilience?.let { RatingSnapshot(it, 0.0, 0.0) }
        val (resilienceBefore, resilienceAfter) = ratingAround(RatingRepository.caseActorId(session.caseId), firstBefore = caseFirst) ?: (null to null)
        val reference = manifest?.referenceWitness
        // Stored truth is shown only once the case is closed by a concluded arbitration (blueprint Section 4.5): a reset
        // keeps the case closed, and a re-run's rulings stay hidden until it completes.
        val closed = summary?.isClosed == true
        val caseRulings = rulings?.byCase(session.caseId)?.getOrNull().orEmpty()
        val revealed = ArbitrateUseCase.revealsTruth(summary?.closedAt, caseRulings, sessions)
        val ruled = caseRulings
            .filter { it.sessionId == sessionId }
            .map { it.revealedIf(revealed) }
        val claim = manifest?.claim ?: summary?.claim
        val opponent = if (claim == null || claim == ClaimKind.ARBITRATE) null else RunBoutUseCase.suggestOpponent(roster, ratings.currentRigor().rating)

        _uiState.update {
            it.copy(
                loading = false,
                caseId = session.caseId,
                caseTitle = manifest?.title ?: summary?.title ?: session.caseId,
                family = manifest?.family ?: summary?.family.orEmpty(),
                claim = claim,
                boutOpponentId = opponent?.id,
                boutOpponentName = opponent?.displayName,
                outcome = session.outcome,
                finished = session.isFinished,
                attempts = attempts.map { a ->
                    val g = graded[a.ordinal]
                    DebriefAttemptUi(
                        ordinal = a.ordinal,
                        grade = AttemptGrade.fromName(a.grade) ?: g?.grade,
                        proximity = a.proximity,
                        elements = a.elements,
                        probeText = RunController.probeText(a.probe),
                        valid = a.valid,
                        reducibleBy = g?.reducibleBy,
                    )
                },
                efficiency = session.efficiency,
                score = session.score,
                validProbes = session.probesValid,
                totalProbes = session.probesTotal,
                parProbes = manifest?.parProbes ?: summary?.parProbes ?: 0,
                ratingBefore = rigorBefore?.toUi(),
                ratingAfter = rigorAfter?.toUi(),
                resilienceBefore = resilienceBefore?.rating?.roundToInt(),
                resilienceAfter = resilienceAfter?.rating?.roundToInt(),
                yourWitness = best?.let { w -> RunController.probeText(w.minimalProbe) },
                yourWitnessElements = best?.let { w -> ProbeSize.of(w.minimalProbe).elements },
                yourWitnessMinimal = best?.isMinimal == true,
                witnessId = best?.id,
                referenceWitness = reference?.let { r -> RunController.probeText(r) },
                referenceElements = reference?.let { r -> ProbeSize.of(r).elements },
                caseClosed = closed,
                rulings = ruled.map { r ->
                    DebriefRulingUi(
                        id = r.id,
                        representative = RunController.probeText(r.representative),
                        partition = RulingText.partitionText(r.partition.blocks),
                        decision = RulingText.decisionText(r),
                        guardTexts = RulingText.guardTexts(r.guardFlags.map { f -> f.blockIndex to f.guard }),
                        struckLanes = r.struckLanes,
                        matchedTruth = r.matchedTruth,
                    )
                },
            )
        }
    }

    /** The [actorId] triple before and after this session, from its history rows; null when the session was not rated. */
    private suspend fun ratingAround(actorId: String, firstBefore: RatingSnapshot?): Pair<RatingSnapshot?, RatingSnapshot?>? {
        val history: List<RatingHistoryEntry> = ratings.observeHistory(actorId).first()
        val index = history.indexOfLast { it.sessionId == sessionId }
        if (index < 0) return null
        val before = if (index > 0) history[index - 1].rating else firstBefore
        return before to history[index].rating
    }

    private fun seal() {
        val state = _uiState.value
        val witnessId = state.witnessId ?: return
        if (state.sealing) return
        state.capsuleId?.let {
            _effects.trySend(DebriefEffect.OpenCapsule(it))
            return
        }
        _uiState.update { it.copy(sealing = true, message = null) }
        viewModelScope.launch {
            sealWitness(witnessId).fold(
                onSuccess = { sealed ->
                    _uiState.update { it.copy(sealing = false, capsuleId = sealed.capsule.id) }
                    _effects.trySend(DebriefEffect.OpenCapsule(sealed.capsule.id))
                },
                onFailure = { e -> _uiState.update { it.copy(sealing = false, message = "Could not save the proof card: ${e.message ?: e::class.simpleName}") } },
            )
        }
    }

    private suspend fun openNextCase() {
        val current = _uiState.value.caseId ?: return
        val all = cases.getAll().getOrNull().orEmpty()
        val next = nextCase(all, current)
        if (next == null) {
            _uiState.update { it.copy(message = "No other case is installed.") }
            return
        }
        benchSession.open(next.id)
        _effects.trySend(DebriefEffect.ShowBench)
    }

    companion object {
        /**
         * The next case after [currentId] in corpus order (`sortOrder`, then id), wrapping around: the first unsolved
         * one, else simply the next one. Null when [currentId] is the only case.
         */
        fun nextCase(all: List<CaseSummary>, currentId: String): CaseSummary? {
            val ordered = all.sortedWith(compareBy<CaseSummary> { it.sortOrder }.thenBy { it.id })
            val start = ordered.indexOfFirst { it.id == currentId }
            val rotated = if (start < 0) ordered else ordered.drop(start + 1) + ordered.take(start)
            val others = rotated.filter { it.id != currentId }
            return others.firstOrNull { !it.isClosed } ?: others.firstOrNull()
        }

        private fun RatingSnapshot.toUi() = DebriefRatingUi(rating.roundToInt(), deviation.roundToInt(), RatingBands.of(rating).label)

        /** The classifier's facts for a stored attempt; a reduced witness of the same probe gives its reduced size. */
        private fun ProbeAttempt.facts(found: List<Witness>): AttemptFacts {
            val size = ProbeSize.of(probe)
            val witness = if (split) found.filter { it.probe == probe }.maxByOrNull { it.createdAt } else null
            val reduced = witness?.takeIf { it.isMinimal || it.minimalProbe != it.probe }?.let { ProbeSize.of(it.minimalProbe) }
            return AttemptFacts(ordinal, valid, split, proximity, pathSignature, size, reduced)
        }
    }
}
