package dev.counterproof.app.presentation.screens.foundry

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamSpec
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.presentation.screens.agentrun.AgentTranscriptItemUi

/** One-tap starting points: two statements with a known ambiguity, and the person's own. */
enum class FoundryPreset { MergeIntervals, DedupKeepOrder, Custom }

/** The input kinds a Foundry parameter can take, each with fixed schema bounds (see [paramType]). */
enum class FoundryParamKind { Int, Long, Boolean, String, IntArray, Intervals, Tree, Graph }

/** The Kite type `contract` and `solve` take for this kind. */
val FoundryParamKind.kiteType: KiteType
    get() = when (this) {
        FoundryParamKind.Int -> KiteType.Int
        FoundryParamKind.Long -> KiteType.Long
        FoundryParamKind.Boolean -> KiteType.Boolean
        FoundryParamKind.String -> KiteType.String
        FoundryParamKind.IntArray -> KiteType.IntArray
        FoundryParamKind.Intervals -> KiteType.ListOf(KiteType.Interval)
        FoundryParamKind.Tree -> KiteType.IntArray
        FoundryParamKind.Graph -> KiteType.Graph
    }

/** The schema type (with its default bounds) of this kind. */
val FoundryParamKind.paramType: ParamType
    get() = when (this) {
        FoundryParamKind.Int -> ParamType.IntP(-1000, 1000)
        FoundryParamKind.Long -> ParamType.LongP(-1_000_000L, 1_000_000L)
        FoundryParamKind.Boolean -> ParamType.BoolP
        FoundryParamKind.String -> ParamType.StrP(alphabet = "abc", minLength = 0, maxLength = 16)
        FoundryParamKind.IntArray -> ParamType.IntArrP(minLength = 0, maxLength = 64, min = -1000, max = 1000)
        FoundryParamKind.Intervals -> ParamType.IntervalsP(minCount = 0, maxCount = 32, min = -100, max = 100)
        FoundryParamKind.Tree -> ParamType.TreeP(minNodes = 1, maxNodes = 32)
        FoundryParamKind.Graph -> ParamType.GraphP(minNodes = 1, maxNodes = 16, maxEdges = 32, directed = false, weightMin = 1, weightMax = 10, simple = true)
    }

/** The distance bound `D` this kind's values need (the schema's magnitude is the largest over its parameters). */
val FoundryParamKind.magnitude: Long
    get() = when (this) {
        FoundryParamKind.Int, FoundryParamKind.IntArray -> 2000L
        FoundryParamKind.Long -> 2_000_000L
        FoundryParamKind.Boolean -> 1L
        FoundryParamKind.String -> 16L
        FoundryParamKind.Intervals -> 100L
        FoundryParamKind.Tree -> 32L
        FoundryParamKind.Graph -> 16L
    }

/** `IntArray`, `List<Interval>`, `Tree (IntArray)`: the chip label. */
val FoundryParamKind.label: String
    get() = when (this) {
        FoundryParamKind.Intervals -> "List<Interval>"
        FoundryParamKind.Tree -> "Tree (IntArray)"
        else -> name
    }

/** One parameter of the Foundry's schema, in order. */
data class FoundryParamUi(val name: String, val kind: FoundryParamKind)

/** One generated variant; [expanded] shows its source. */
data class FoundryVariantUi(
    val lane: Int,
    val label: String,
    val rationale: String,
    val source: String,
    val expanded: Boolean = false,
)

/**
 * The Foundry (blueprint Section 7.1): a statement, its parameters, return type and Kite contract, and the number of
 * variants to write ([count], 2 to 7); then the live Koog strategy graph ([activeNode], [visitedNodes]), the
 * [transcript] and the [variants] as the agent submits them. [canSave] once two or more variants are in: the variants
 * become a new Arbitrate case ([savedCaseId]). [contractError] holds the contract's diagnostics after a failed Start.
 */
data class FoundryUiState(
    val preset: FoundryPreset = FoundryPreset.MergeIntervals,
    val title: String = "",
    val statement: String = "",
    val params: List<FoundryParamUi> = emptyList(),
    val returnType: KiteType = KiteType.Int,
    val contractSource: String = "",
    val count: Int = DEFAULT_COUNT,
    val canRunLive: Boolean = false,
    val providerLabel: String = "",
    val model: String = "",
    val running: Boolean = false,
    val activeNode: String? = null,
    val visitedNodes: Set<String> = emptySet(),
    val transcript: List<AgentTranscriptItemUi> = emptyList(),
    val variants: List<FoundryVariantUi> = emptyList(),
    val runId: String? = null,
    val saving: Boolean = false,
    val savedCaseId: String? = null,
    val contractError: String? = null,
    val error: String? = null,
    val message: String? = null,
    val reduceMotion: Boolean = false,
) {
    /** Start is offered whenever nothing is running or saving; the view model names any missing field. */
    val canStart: Boolean get() = !running && !saving

    val canSave: Boolean get() = !running && !saving && variants.size >= MIN_VARIANTS

    val canDecreaseCount: Boolean get() = !running && count > MIN_VARIANTS

    val canIncreaseCount: Boolean get() = !running && count < MAX_VARIANTS

    /** The schema the parameters describe. */
    fun schema(): InputSchema = schemaOf(params)

    companion object {
        const val MIN_VARIANTS = 2
        const val MAX_VARIANTS = 7
        const val DEFAULT_COUNT = 4
        const val MAX_PARAMS = 4

        /** The return types offered for `solve`. */
        val RETURN_TYPES: List<KiteType> = listOf(
            KiteType.Int,
            KiteType.Long,
            KiteType.Boolean,
            KiteType.String,
            KiteType.IntArray,
            KiteType.ListOf(KiteType.Int),
            KiteType.ListOf(KiteType.Interval),
        )

        fun schemaOf(params: List<FoundryParamUi>): InputSchema = InputSchema(
            params = params.map { ParamSpec(it.name.trim(), it.kind.paramType) },
            magnitude = params.maxOfOrNull { it.kind.magnitude } ?: 1L,
        )
    }
}

/** The starter presets' contents; [FoundryPreset.Custom] keeps whatever the person has typed. */
object FoundryPresets {
    const val MERGE_TITLE = "Merge intervals"
    const val MERGE_STATEMENT = "Merge every pair of overlapping closed intervals [start, end] and return the merged intervals " +
        "in ascending order of start."
    val MERGE_CONTRACT = """
        fun contract(intervals: List<Interval>) {
            require(intervals.size in 0..32) { "at most 32 intervals" }
            for (iv in intervals) require(iv.start in -100..100) { "starts must be within -100..100" }
            for (iv in intervals) require(iv.end in -100..100) { "ends must be within -100..100" }
            for (iv in intervals) require(iv.start <= iv.end) { "each interval must have start <= end" }
        }
    """.trimIndent()

    const val DEDUP_TITLE = "Remove duplicates, keep order"
    const val DEDUP_STATEMENT = "Return the array with every repeated value removed, keeping the first occurrence of each value " +
        "in its original order."
    val DEDUP_CONTRACT = """
        fun contract(a: IntArray) {
            require(a.size in 0..64) { "length must be 0 to 64" }
            for (x in a) require(x in -1000..1000) { "values must be within -1000..1000" }
        }
    """.trimIndent()

    /** [state] with [preset]'s statement, parameters, return type and contract (Custom changes only the preset). */
    fun apply(preset: FoundryPreset, state: FoundryUiState): FoundryUiState = when (preset) {
        FoundryPreset.MergeIntervals -> state.copy(
            preset = preset,
            title = MERGE_TITLE,
            statement = MERGE_STATEMENT,
            params = listOf(FoundryParamUi("intervals", FoundryParamKind.Intervals)),
            returnType = KiteType.ListOf(KiteType.Interval),
            contractSource = MERGE_CONTRACT,
            contractError = null,
        )

        FoundryPreset.DedupKeepOrder -> state.copy(
            preset = preset,
            title = DEDUP_TITLE,
            statement = DEDUP_STATEMENT,
            params = listOf(FoundryParamUi("a", FoundryParamKind.IntArray)),
            returnType = KiteType.IntArray,
            contractSource = DEDUP_CONTRACT,
            contractError = null,
        )

        FoundryPreset.Custom -> state.copy(preset = preset)
    }

    /** The screen's opening state: the merge-intervals preset (the statement of the bundled Foundry recording). */
    val initial: FoundryUiState = apply(FoundryPreset.MergeIntervals, FoundryUiState())
}

sealed interface FoundryUiEvent {
    data class PresetSelected(val preset: FoundryPreset) : FoundryUiEvent

    data class TitleChanged(val title: String) : FoundryUiEvent

    data class StatementChanged(val statement: String) : FoundryUiEvent

    data object AddParam : FoundryUiEvent

    data class RemoveParam(val index: Int) : FoundryUiEvent

    data class ParamNameChanged(val index: Int, val name: String) : FoundryUiEvent

    data class ParamKindChanged(val index: Int, val kind: FoundryParamKind) : FoundryUiEvent

    data class ReturnTypeChanged(val type: KiteType) : FoundryUiEvent

    data class ContractChanged(val source: String) : FoundryUiEvent

    data class CountChanged(val count: Int) : FoundryUiEvent

    data object Start : FoundryUiEvent

    data object Stop : FoundryUiEvent

    data class ToggleVariant(val lane: Int) : FoundryUiEvent

    data object SaveAsCase : FoundryUiEvent

    data object OpenSavedCase : FoundryUiEvent

    data object OpenRunDetail : FoundryUiEvent

    data object MessageShown : FoundryUiEvent

    data object Back : FoundryUiEvent
}

sealed interface FoundryEffect {
    /** The saved case is open on the Bench: show its Rulings to fuzz and arbitrate the variants. */
    data class OpenRulings(val caseId: String) : FoundryEffect

    data class OpenAgentRun(val runId: String) : FoundryEffect

    data class Message(val text: String) : FoundryEffect
}
