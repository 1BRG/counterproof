package dev.counterproof.app.presentation.screens.docket

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.domain.model.CaseSource
import dev.counterproof.app.domain.model.CaseSummary
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.rating.RatingBands
import dev.counterproof.app.presentation.components.common.FaultFamilies
import dev.counterproof.app.util.extensions.nowEpochMillis
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The Docket (blueprint Sections 1.3, 5.2 and 7.1, F12): every installed case, filtered by claim kind, fault family and
 * solved state and sorted by corpus order or Resilience, under the Daily Case.
 *
 * **Daily Case.** `epochDay = clock() / 86 400 000`; the case is `refute[epochDay mod refute.size]` over the bundled
 * Refute cases in corpus order (`sortOrder`, then id), so every device shows the same case on the same day whatever the
 * corpus size. When the day or the case changes, `dailyCaseDay` / `dailyCaseId` are written to [SettingsRepository].
 *
 * **Preview.** The selected case (picked with [DocketUiEvent.CaseSelected], else the Daily Case when it is listed,
 * else the first listed case) gets its statement, lanes and par from [CaseRepository.loadSpec] and
 * [CaseRepository.getLanes]; its Resilience and solved state stay live from the case list.
 *
 * [DocketUiEvent.CaseOpened] opens the case in [BenchSessionHolder] and emits [DocketEffect.ShowBench].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DocketViewModel(
    private val cases: CaseRepository,
    private val settings: SettingsRepository,
    private val benchSession: BenchSessionHolder,
    private val clock: () -> Long = ::nowEpochMillis,
) : ViewModel() {
    private val filter = MutableStateFlow(DocketFilter())
    private val picked = MutableStateFlow<String?>(null)
    private val detail = MutableStateFlow<CaseDetail?>(null)

    private val _uiState = MutableStateFlow(DocketUiState())
    val uiState: StateFlow<DocketUiState> = _uiState.asStateFlow()

    private val _effects = Channel<DocketEffect>(Channel.BUFFERED)
    val effects: Flow<DocketEffect> = _effects.receiveAsFlow()

    private val listing: Flow<Listing> = combine(cases.observeAll(), filter, picked) { all, f, sel -> listing(all, f, sel) }
        .shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    init {
        viewModelScope.launch {
            combine(listing, detail) { l, d -> l.toState(d) }.collect { _uiState.value = it }
        }
        viewModelScope.launch {
            listing.map { it.selectedCaseId }.distinctUntilChanged().collectLatest { id ->
                detail.value = id?.let { loadDetail(it) }
            }
        }
        viewModelScope.launch {
            listing.map { it.dailyDay to it.daily?.id }.distinctUntilChanged().collect { (day, id) -> rememberDaily(day, id) }
        }
    }

    fun onUiEvent(event: DocketUiEvent) {
        when (event) {
            is DocketUiEvent.ClaimFilterChanged -> filter.update { it.copy(claim = event.claim) }

            is DocketUiEvent.FamilyFilterChanged -> filter.update { it.copy(family = event.family) }

            is DocketUiEvent.StatusFilterChanged -> filter.update { it.copy(status = event.status) }

            is DocketUiEvent.SortChanged -> filter.update { it.copy(sort = event.sort) }

            DocketUiEvent.ClearFilters -> filter.update { DocketFilter(sort = it.sort) }

            is DocketUiEvent.CaseSelected -> picked.value = event.caseId

            is DocketUiEvent.CaseOpened -> {
                picked.value = event.caseId
                benchSession.open(event.caseId)
                _effects.trySend(DocketEffect.ShowBench)
            }
        }
    }

    private fun listing(all: List<CaseSummary>, f: DocketFilter, sel: String?): Listing {
        val day = epochDay(clock())
        val daily = dailyCase(all, day)
        val rows = all.map { it.toUi(isDaily = it.id == daily?.id) }
        val shown = sorted(rows.filter { it.matches(f) }, all, f.sort)
        val selected = sel?.takeIf { id -> shown.any { it.id == id } }
            ?: daily?.id?.takeIf { id -> shown.any { it.id == id } }
            ?: shown.firstOrNull()?.id
        return Listing(
            dailyDay = day,
            daily = rows.firstOrNull { it.isDaily },
            cases = shown,
            totalCount = all.size,
            solvedCount = all.count { it.isClosed },
            filter = f,
            families = FaultFamilies.ordered(all.map { it.family }).map { FamilyOptionUi(it, FaultFamilies.label(it)) },
            selectedCaseId = selected,
        )
    }

    private suspend fun loadDetail(caseId: String): CaseDetail {
        val spec = cases.loadSpec(caseId).getOrNull()
        val lanes = cases.getLanes(caseId).getOrNull().orEmpty()
        return CaseDetail(
            caseId = caseId,
            statement = spec?.manifest?.statement.orEmpty(),
            lanes = lanes.map { DocketLaneUi(it.label, it.role, it.sealed, it.isStruck) },
            parProbes = spec?.manifest?.parProbes,
        )
    }

    private suspend fun rememberDaily(day: Long, caseId: String?) {
        if (caseId == null) return
        val current = settings.current()
        if (current.dailyCaseDay == day && current.dailyCaseId == caseId) return
        settings.update { it.copy(dailyCaseDay = day, dailyCaseId = caseId) }
    }

    /** What the case list alone decides; [toState] adds the loaded preview details. */
    private data class Listing(
        val dailyDay: Long,
        val daily: DocketCaseUi?,
        val cases: List<DocketCaseUi>,
        val totalCount: Int,
        val solvedCount: Int,
        val filter: DocketFilter,
        val families: List<FamilyOptionUi>,
        val selectedCaseId: String?,
    ) {
        fun toState(detail: CaseDetail?): DocketUiState {
            val selectedCase = cases.firstOrNull { it.id == selectedCaseId }
            val preview = selectedCase?.let { c ->
                val d = detail?.takeIf { it.caseId == c.id }
                DocketPreviewUi(c, d?.statement.orEmpty(), d?.lanes.orEmpty(), d?.parProbes, loading = d == null)
            }
            return DocketUiState(
                loading = false,
                daily = daily,
                dailyDay = dailyDay,
                cases = cases,
                totalCount = totalCount,
                solvedCount = solvedCount,
                filter = filter,
                families = families,
                selectedCaseId = selectedCaseId,
                preview = preview,
            )
        }
    }

    private data class CaseDetail(val caseId: String, val statement: String, val lanes: List<DocketLaneUi>, val parProbes: Int?)

    companion object {
        const val MILLIS_PER_DAY = 86_400_000L

        /** Days since the Unix epoch (floored, so instants before 1970 fall on negative days). */
        fun epochDay(epochMillis: Long): Long = epochMillis.floorDiv(MILLIS_PER_DAY)

        /**
         * The Daily Case of [epochDay]: the bundled Refute cases in corpus order (`sortOrder`, then id) indexed by
         * `epochDay mod count` (non-negative). Falls back to every Refute case when none is bundled; null when there is no
         * Refute case at all.
         */
        fun dailyCase(all: List<CaseSummary>, epochDay: Long): CaseSummary? {
            val refute = all.filter { it.claim == ClaimKind.REFUTE }
            val pool = refute.filter { it.source == CaseSource.BUNDLED }.ifEmpty { refute }
                .sortedWith(compareBy<CaseSummary> { it.sortOrder }.thenBy { it.id })
            if (pool.isEmpty()) return null
            return pool[epochDay.mod(pool.size.toLong()).toInt()]
        }

        private fun CaseSummary.toUi(isDaily: Boolean): DocketCaseUi {
            val rating = resilience.rating
            return DocketCaseUi(
                id = id,
                title = title,
                claim = claim,
                family = family,
                familyLabel = FaultFamilies.label(family),
                resilience = if (rating.isFinite()) rating.roundToInt() else 0,
                resilienceBand = RatingBands.of(rating).label,
                closed = isClosed,
                bestEfficiency = bestEfficiency,
                isDaily = isDaily,
            )
        }

        private fun DocketCaseUi.matches(f: DocketFilter): Boolean = (f.claim.claim == null || claim == f.claim.claim) &&
            (f.family == null || family == f.family) &&
            when (f.status) {
                StatusFilter.All -> true
                StatusFilter.Open -> !closed
                StatusFilter.Solved -> closed
            }

        /** [rows] in [sort] order; corpus order (`sortOrder`, id) breaks ties. */
        private fun sorted(rows: List<DocketCaseUi>, all: List<CaseSummary>, sort: DocketSort): List<DocketCaseUi> {
            val byId = all.associateBy { it.id }
            val corpus = compareBy<DocketCaseUi> { byId[it.id]?.sortOrder ?: Int.MAX_VALUE }.thenBy { it.id }
            val resilience = compareBy<DocketCaseUi> { byId[it.id]?.resilience?.rating ?: 0.0 }
            return when (sort) {
                DocketSort.Corpus -> rows.sortedWith(corpus)
                DocketSort.ResilienceAsc -> rows.sortedWith(resilience.then(corpus))
                DocketSort.ResilienceDesc -> rows.sortedWith(resilience.reversed().then(corpus))
            }
        }
    }
}
