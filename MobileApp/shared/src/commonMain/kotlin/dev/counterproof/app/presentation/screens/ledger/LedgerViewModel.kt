package dev.counterproof.app.presentation.screens.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.CapsuleRepository
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.RatingRepository
import dev.counterproof.app.data.repository.SessionRepository
import dev.counterproof.app.data.repository.SuiteRepository
import dev.counterproof.app.domain.model.ActorKind
import dev.counterproof.app.domain.model.BenchSession
import dev.counterproof.app.domain.model.Capsule
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.domain.model.CaseSummary
import dev.counterproof.app.domain.model.DistilledSuite
import dev.counterproof.app.domain.model.FamilyStat
import dev.counterproof.app.domain.model.RatingHistoryEntry
import dev.counterproof.app.domain.model.RatingSnapshot
import dev.counterproof.app.engine.capsule.SealGlyphBits
import dev.counterproof.app.engine.rating.RatingState
import dev.counterproof.app.presentation.components.capsule.CapsuleCardUi
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus
import dev.counterproof.app.presentation.components.common.FaultFamilies
import dev.counterproof.app.presentation.components.ledger.FamilyTileUi
import dev.counterproof.app.presentation.components.ledger.RatingPointUi
import dev.counterproof.app.presentation.components.ledger.RigorUi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The Ledger (blueprint Section 7.1, F5): live views over five repositories.
 *
 * - Rigor from [RatingRepository.rigor] (`1562?` while RD is above 110, with its band), and how many cases you solved.
 * - The Rigor history ([RatingRepository.observeHistory] for `"me"`) as chart points, oldest first.
 * - [SessionRepository.observeFamilyStats] merged onto the fourteen canonical fault families (plus any other family).
 * - Your recent finished sessions ([SessionRepository.observeRecent], `HUMAN` + `"me"` only) with case titles.
 * - Stored capsules with their seal glyphs, and distilled suites.
 *
 * Events: [LedgerUiEvent.OpenDebrief], [LedgerUiEvent.OpenCapsule] and [LedgerUiEvent.ImportCapsule] become effects for
 * the host (which routes them through the Inspector router); [LedgerUiEvent.OpenSuite] becomes
 * [LedgerEffect.OpenSuite] with the suite's case (the host pushes the Distill route).
 */
class LedgerViewModel(
    private val ratings: RatingRepository,
    private val sessions: SessionRepository,
    private val capsules: CapsuleRepository,
    private val suites: SuiteRepository,
    private val cases: CaseRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(LedgerUiState())
    val uiState: StateFlow<LedgerUiState> = _uiState.asStateFlow()

    private val _effects = Channel<LedgerEffect>(Channel.BUFFERED)
    val effects: Flow<LedgerEffect> = _effects.receiveAsFlow()

    init {
        val record = combine(ratings.rigor, ratings.observeHistory(BenchSession.ACTOR_ME), sessions.observeFamilyStats(BenchSession.ACTOR_ME)) { rigor, history, stats ->
            Record(rigor, history, stats)
        }
        val shelves = combine(sessions.observeRecent(RECENT_LIMIT), cases.observeAll(), capsules.observeAll(), suites.observeAll()) { recent, all, stored, distilled ->
            Shelves(recent, all, stored, distilled)
        }
        viewModelScope.launch {
            combine(record, shelves) { r, s -> r to s }.collect { (r, s) ->
                _uiState.update { it.copy(loading = false).withContent(r, s) }
            }
        }
    }

    fun onUiEvent(event: LedgerUiEvent) {
        when (event) {
            is LedgerUiEvent.OpenDebrief -> _effects.trySend(LedgerEffect.OpenDebrief(event.sessionId))

            is LedgerUiEvent.OpenCapsule -> _effects.trySend(LedgerEffect.OpenCapsule(event.capsuleId))

            LedgerUiEvent.ImportCapsule -> _effects.trySend(LedgerEffect.ImportCapsule)

            is LedgerUiEvent.OpenSuite -> {
                val suite = _uiState.value.suites.firstOrNull { it.id == event.suiteId }
                if (suite != null) {
                    _effects.trySend(LedgerEffect.OpenSuite(suite.caseId, suite.id))
                } else {
                    _uiState.update { it.copy(message = SUITE_MISSING) }
                }
            }

            LedgerUiEvent.MessageShown -> _uiState.update { it.copy(message = null) }
        }
    }

    private class Record(val rigor: RatingSnapshot, val history: List<RatingHistoryEntry>, val stats: List<FamilyStat>)

    private class Shelves(val recent: List<BenchSession>, val cases: List<CaseSummary>, val capsules: List<Capsule>, val suites: List<DistilledSuite>)

    private fun LedgerUiState.withContent(r: Record, s: Shelves): LedgerUiState {
        val byId = s.cases.associateBy { it.id }
        return copy(
            rigor = rigorUi(r.rigor),
            solvedCount = s.cases.count { it.isClosed },
            caseCount = s.cases.size,
            history = r.history.map { RatingPointUi(it.rating.rating.toFloat(), it.rating.deviation.toFloat()) },
            families = familyTiles(r.stats),
            recentSessions = s.recent
                .filter { it.isFinished && it.actorKind == ActorKind.HUMAN && it.actorId == BenchSession.ACTOR_ME }
                .map { session ->
                    val case = byId[session.caseId]
                    LedgerSessionUi(
                        id = session.id,
                        caseId = session.caseId,
                        caseTitle = case?.title ?: session.caseId,
                        claim = case?.claim,
                        outcome = session.outcome,
                        efficiency = session.efficiency,
                        ratingBefore = session.ratingBefore?.roundToInt(),
                        ratingAfter = session.ratingAfter?.roundToInt(),
                        endedAt = session.endedAt,
                    )
                },
            capsules = s.capsules.map { it.toUi() },
            suites = s.suites.map { suite ->
                LedgerSuiteUi(
                    id = suite.id,
                    caseId = suite.caseId,
                    caseTitle = byId[suite.caseId]?.title ?: suite.caseId,
                    obligationCount = suite.obligationCount,
                    candidateCount = suite.candidateCount,
                    uncoverableCount = suite.uncoverableCount,
                )
            },
        )
    }

    companion object {
        const val RECENT_LIMIT = 20
        const val SUITE_MISSING = "That suite is no longer stored."

        fun rigorUi(snapshot: RatingSnapshot): RigorUi {
            val state = RatingState(snapshot.rating, snapshot.deviation, snapshot.volatility)
            return RigorUi(state.displayRating, state.displayDeviation, state.isProvisional, state.band.label)
        }

        /** The fourteen canonical families in order (unplayed ones empty), then any other family in [stats]. */
        fun familyTiles(stats: List<FamilyStat>): List<FamilyTileUi> {
            val byFamily = stats.associateBy { it.family }
            return FaultFamilies.ordered(FaultFamilies.canonical + stats.map { it.family }).map { id ->
                val stat = byFamily[id]
                FamilyTileUi(
                    id = id,
                    label = FaultFamilies.label(id),
                    played = stat?.played ?: 0,
                    won = stat?.won ?: 0,
                    meanEfficiency = FamilyTileUi.meanOf(stat?.meanEfficiency),
                )
            }
        }

        /** "Sealed on Android", "Imported · sealed on Desktop JVM", "Bundled · sealed on Android". */
        fun originText(origin: CapsuleOriginKind, platform: String): String {
            val sealedOn = "sealed on " + CapsuleCardUi.platformLabel(platform)
            return when (origin) {
                CapsuleOriginKind.LOCAL -> sealedOn.replaceFirstChar { it.uppercase() }
                CapsuleOriginKind.IMPORTED -> "Imported · $sealedOn"
                CapsuleOriginKind.BUNDLED -> "Bundled · $sealedOn"
            }
        }

        /** Verified here, a recorded failure (Mismatch), or never verified on this device (Idle). */
        fun statusOf(capsule: Capsule): CapsuleVerifyStatus = when {
            capsule.verifiedHere -> CapsuleVerifyStatus.Verified
            capsule.verifyDetail != null -> CapsuleVerifyStatus.Mismatch
            else -> CapsuleVerifyStatus.Idle
        }

        private fun Capsule.toUi() = LedgerCapsuleUi(
            id = id,
            title = title,
            glyph = SealGlyphBits.of(hashHi),
            hashText = CapsuleCardUi.formatHash(hashHi),
            originText = originText(origin, originPlatform),
            status = statusOf(this),
        )
    }
}
