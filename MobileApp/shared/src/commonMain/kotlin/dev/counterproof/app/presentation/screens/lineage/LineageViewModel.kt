package dev.counterproof.app.presentation.screens.lineage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.data.repository.WitnessRepository
import dev.counterproof.app.domain.model.Witness
import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.presentation.screens.bench.state.RunController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Lineage screen (blueprint Section 7.1): a Lineage case's revisions `S1..Sk` and, for each adjacent pair
 * `(S_i, S_i+1)`, whether one of your stored witnesses of the case separates it (each witness is re-run under that
 * pair's split context on [engineDispatcher], newest first, minimal probe before the probe as found).
 *
 * [LineageUiEvent.PairSelected] opens the Bench on the case focused on that pair through [BenchSessionHolder] (only
 * the pair splits; only its two revisions show) and asks the host to show the Bench.
 */
class LineageViewModel(
    private val caseId: String,
    private val cases: CaseRepository,
    private val engine: BenchEngine,
    private val witnesses: WitnessRepository,
    private val benchSession: BenchSessionHolder,
    private val engineDispatcher: CoroutineDispatcher,
) : ViewModel() {
    private val _uiState = MutableStateFlow(LineageUiState(caseId = caseId))
    val uiState: StateFlow<LineageUiState> = _uiState.asStateFlow()

    private val _effects = Channel<LineageEffect>(Channel.BUFFERED)
    val effects: Flow<LineageEffect> = _effects.receiveAsFlow()

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch {
            benchSession.focus.collect { focus ->
                _uiState.update { it.copy(activePair = focus?.takeIf { f -> f.caseId == caseId }?.lineagePair) }
            }
        }
    }

    fun onUiEvent(event: LineageUiEvent) {
        when (event) {
            is LineageUiEvent.PairSelected -> {
                if (_uiState.value.pairs.none { it.index == event.index }) return
                benchSession.open(caseId, event.index)
                _effects.trySend(LineageEffect.ShowBench)
            }

            // Back is the host's.
            LineageUiEvent.Back -> Unit
        }
    }

    private suspend fun load() {
        val spec = cases.loadSpec(caseId).getOrNull()
        if (spec == null) {
            _uiState.update { it.copy(loading = false, error = "Case $caseId is not installed.") }
            return
        }
        val case = when (val r = withContext(engineDispatcher) { engine.compile(spec) }) {
            is CompileOutcome.Success -> r.case

            is CompileOutcome.Failure -> {
                _uiState.update { it.copy(loading = false, error = "Case $caseId does not compile.") }
                return
            }
        }
        val claim = case.claim as? Claim.Lineage
        if (claim == null) {
            _uiState.update { it.copy(loading = false, error = "${case.manifest.title} is not a Lineage case.") }
            return
        }
        val label = { lane: Int -> case.lanes[lane].label }
        val pairs = claim.pairs.mapIndexed { i, (a, b) -> LineagePairUi(i, label(a), label(b)) }
        _uiState.update {
            it.copy(
                loading = false,
                caseTitle = case.manifest.title,
                statement = case.manifest.statement,
                revisions = claim.revisions.map { lane -> LineageRevisionUi(lane, label(lane)) },
                pairs = pairs,
            )
        }
        witnesses.observeByCase(caseId).collectLatest { stored ->
            _uiState.update { it.copy(checking = true) }
            val found = separators(case, claim, stored)
            _uiState.update { s ->
                s.copy(
                    checking = false,
                    pairs = s.pairs.map { p ->
                        val probe = found[p.index]
                        p.copy(witnessFound = probe != null, probeText = probe?.let(RunController::probeText))
                    },
                )
            }
        }
    }

    /** For each pair, the first stored probe (newest witness first, minimal before as found) that splits that pair. */
    private suspend fun separators(case: CompiledCase, claim: Claim.Lineage, stored: List<Witness>): Map<Int, Probe> = withContext(engineDispatcher) {
        val candidates = stored.take(MAX_WITNESSES).flatMap { listOf(it.minimalProbe, it.probe) }.distinct()
        val result = HashMap<Int, Probe>()
        for (pair in claim.pairs.indices) {
            val session = engine.session(case).also { it.lineagePair = pair }
            for (probe in candidates) {
                ensureActive()
                if (engine.run(case, probe, RunConfig.Standard, session).split != null) {
                    result[pair] = probe
                    break
                }
            }
        }
        result
    }

    companion object {
        /** The newest witnesses checked against the pairs. */
        const val MAX_WITNESSES = 32
    }
}
