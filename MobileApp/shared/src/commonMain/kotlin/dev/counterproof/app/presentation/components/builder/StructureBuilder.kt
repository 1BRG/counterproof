package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_params_description
import dev.counterproof.app.generated.resources.builder_unsupported
import dev.counterproof.app.generated.resources.cue_bars
import dev.counterproof.app.generated.resources.cue_bool
import dev.counterproof.app.generated.resources.cue_graph
import dev.counterproof.app.generated.resources.cue_intervals
import dev.counterproof.app.generated.resources.cue_scalar
import dev.counterproof.app.generated.resources.cue_string
import dev.counterproof.app.generated.resources.cue_tree
import dev.counterproof.app.presentation.screens.bench.BrushUi
import dev.counterproof.app.presentation.screens.bench.ParamUi
import dev.counterproof.app.presentation.screens.bench.ReductionUi
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min

/**
 * One input element named by the Slice: element `index` of parameter `param` (`InputRef.WHOLE` = the parameter as a
 * whole: a scalar's value or a structure's length). The engine type, re-exported for the builder.
 */
typealias InputRef = dev.counterproof.app.engine.slice.InputRef

/** A value as a Kotlin-like literal: `[3, 9, 4]`, `5L`, `"ab"`. */
fun valueText(value: ProbeValue): String = ProbeCodec.render(ProbeCodec.encode(value))

/**
 * The Structure Builder (blueprint Section 7.2) in the North Star tactile dialect: a borderless pill bar when a puzzle
 * has more than one input (`• a = [4, 8, 15]`, `k = 3`), one editor chosen by [ParamType], the input presets
 * ([BrushStrip], unless the screen shows them itself: [showBrushes] false), and a one-line micro-cue (`Drag bars to
 * resize · Tap value to type`) that stays until the first edit in that kind of builder. With [reduction] set the builder
 * is read-only and plays the shrink in a [ReductionTheatre]; once the shrink is done a compact [ReductionSummary] sits
 * over the editable builder instead.
 *
 * Arrays use [ArrayBarsEditor], scalars [ScalarStepper] (and a segmented `false | true` toggle), interval lists
 * [IntervalsEditor], strings [StringCellsEditor], trees [TreeCanvasEditor] and graphs [GraphCanvasEditor] (view-only
 * above [ForceLayout.MAX_INTERACTIVE_NODES] nodes, where presets set them). [canvasHeight] sizes the bar, tree and
 * graph canvases to the stage (their defaults otherwise).
 */
@Composable
fun StructureBuilder(
    params: List<ParamUi>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onChange: (param: Int, value: ProbeValue) -> Unit,
    onCommit: () -> Unit,
    onBrush: (param: Int, brushId: String) -> Unit,
    modifier: Modifier = Modifier,
    highlight: Set<InputRef> = emptySet(),
    reduction: ReductionUi? = null,
    reduceMotion: Boolean = false,
    enabled: Boolean = true,
    showBrushes: Boolean = true,
    canvasHeight: Dp? = null,
) {
    if (params.isEmpty()) return
    val index = selected.coerceIn(0, params.lastIndex)
    val param = params[index]
    // The kinds of builder the person has already edited this session: their micro-cue is no longer needed.
    var edited by rememberSaveable { mutableStateOf("") }
    val kind = cueKind(param.type)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (params.size > 1) ParamPills(params, index, onSelect)
        if (reduction != null && !reduction.done) {
            ReductionTheatre(reduction, param, index, reduceMotion = reduceMotion, height = canvasHeight ?: 220.dp)
            return@Column
        }
        // Finished: a one-line summary over the live builder, so the minimal input can be edited straight away.
        if (reduction != null) ReductionSummary(reduction, param, index)
        // One editor instance per parameter: two parameters of one type share a call site, and an editor's gesture
        // handlers, open keypad and drag state must not carry over (with the old bounds) to the next tab.
        key(index) {
            ParamEditor(
                param = param,
                readOnly = !enabled,
                highlight = highlight.filter { it.param == index && it.index >= 0 }.mapTo(HashSet()) { it.index },
                reduceMotion = reduceMotion,
                canvasHeight = canvasHeight,
                onChange = {
                    if (kind != null && !edited.split(',').contains(kind.name)) edited = "$edited,${kind.name}"
                    onChange(index, it)
                },
                onCommit = onCommit,
            )
        }
        if (enabled && kind != null && !edited.split(',').contains(kind.name)) BuilderMicroCue(stringResource(kind.cue))
        if (showBrushes) BrushStrip(param.brushes, onBrush = { onBrush(index, it) }, enabled = enabled)
    }
}

/** The builders that teach themselves with a micro-cue, keyed so the cue hides after the first edit of that kind. */
private enum class CueKind(val cue: StringResource) {
    Bars(Res.string.cue_bars),
    Scalar(Res.string.cue_scalar),
    Bool(Res.string.cue_bool),
    Intervals(Res.string.cue_intervals),
    Cells(Res.string.cue_string),
    Tree(Res.string.cue_tree),
    Graph(Res.string.cue_graph),
}

private fun cueKind(type: ParamType): CueKind? = when (type) {
    is ParamType.IntArrP, is ParamType.LongArrP -> CueKind.Bars
    is ParamType.IntP, is ParamType.LongP -> CueKind.Scalar
    ParamType.BoolP -> CueKind.Bool
    is ParamType.IntervalsP -> CueKind.Intervals
    is ParamType.StrP -> CueKind.Cells
    is ParamType.TreeP -> CueKind.Tree
    is ParamType.GraphP -> CueKind.Graph
    else -> null
}

/**
 * The multi-input pill bar: the active input on `bgHover` with a `buggyAccent` dot, the others on `bgElevated`; the
 * name in Plus Jakarta Sans SemiBold and `= <compact value>` in JetBrains Mono.
 */
@Composable
private fun ParamPills(params: List<ParamUi>, selected: Int, onSelect: (Int) -> Unit) {
    val description = stringResource(Res.string.builder_params_description)
    Row(
        Modifier.horizontalScroll(rememberScrollState()).semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        params.forEachIndexed { i, p ->
            val active = i == selected
            Row(
                Modifier
                    .height(CounterproofTokens.PillHeightCompact)
                    .clip(CircleShape)
                    .background(if (active) CounterproofColors.bgHover else CounterproofColors.bgElevated)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(i) })
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (active) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(CounterproofColors.buggyAccent))
                    Spacer(Modifier.width(8.dp))
                }
                Text(p.name, style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
                Text(
                    " = " + valueText(p.value).take(PREVIEW_CHARS),
                    style = CounterproofTypography.codeInline,
                    color = CounterproofColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private const val PREVIEW_CHARS = 24

@Composable
private fun ParamEditor(
    param: ParamUi,
    readOnly: Boolean,
    highlight: Set<Int>,
    reduceMotion: Boolean,
    canvasHeight: Dp?,
    onChange: (ProbeValue) -> Unit,
    onCommit: () -> Unit,
) {
    when (val type = param.type) {
        is ParamType.IntArrP -> ArrayBarsEditor(
            values = longsOf(param.value).orEmpty(),
            lo = type.min.toLong(),
            hi = type.max.toLong(),
            minLength = type.minLength,
            maxLength = min(type.maxLength, param.builderMax ?: type.maxLength),
            label = param.name,
            onChange = { vs -> onChange(ProbeValue.IntArrV(vs.map { it.toInt() })) },
            onCommit = onCommit,
            readOnly = readOnly,
            highlight = highlight,
            height = canvasHeight ?: 220.dp,
        )

        is ParamType.LongArrP -> ArrayBarsEditor(
            values = longsOf(param.value).orEmpty(),
            lo = type.min,
            hi = type.max,
            minLength = type.minLength,
            maxLength = min(type.maxLength, param.builderMax ?: type.maxLength),
            label = param.name,
            onChange = { onChange(ProbeValue.LongArrV(it)) },
            onCommit = onCommit,
            readOnly = readOnly,
            highlight = highlight,
            height = canvasHeight ?: 220.dp,
        )

        is ParamType.IntP -> ScalarStepper(
            value = scalarOf(param.value),
            lo = type.min.toLong(),
            hi = type.max.toLong(),
            label = param.name,
            onChange = { onChange(ProbeValue.IntV(it.toInt())) },
            onCommit = onCommit,
            readOnly = readOnly,
        )

        is ParamType.LongP -> ScalarStepper(
            value = scalarOf(param.value),
            lo = type.min,
            hi = type.max,
            label = param.name,
            onChange = { onChange(ProbeValue.LongV(it)) },
            onCommit = onCommit,
            readOnly = readOnly,
        )

        ParamType.BoolP -> BooleanToggle(
            value = (param.value as? ProbeValue.BoolV)?.value ?: false,
            readOnly = readOnly,
            onSet = { b ->
                onChange(ProbeValue.BoolV(b))
                onCommit()
            },
        )

        is ParamType.IntervalsP -> IntervalsEditor(
            items = (param.value as? ProbeValue.IntervalsV)?.items.orEmpty(),
            lo = type.min,
            hi = type.max,
            minCount = type.minCount,
            maxCount = min(type.maxCount, param.builderMax ?: type.maxCount),
            label = param.name,
            onChange = { onChange(ProbeValue.IntervalsV(it)) },
            onCommit = onCommit,
            readOnly = readOnly,
            highlight = highlight,
        )

        is ParamType.StrP -> StringCellsEditor(
            value = (param.value as? ProbeValue.StrV)?.value.orEmpty(),
            alphabet = type.alphabet,
            minLength = type.minLength,
            maxLength = min(type.maxLength, param.builderMax ?: type.maxLength),
            label = param.name,
            onChange = { onChange(ProbeValue.StrV(it)) },
            onCommit = onCommit,
            readOnly = readOnly,
            highlight = highlight,
        )

        is ParamType.TreeP -> TreeCanvasEditor(
            parent = (param.value as? ProbeValue.TreeV)?.parent.orEmpty(),
            minNodes = type.minNodes,
            maxNodes = min(type.maxNodes, param.builderMax ?: type.maxNodes),
            label = param.name,
            onChange = { onChange(ProbeValue.TreeV(it)) },
            onCommit = onCommit,
            readOnly = readOnly,
            highlight = highlight,
            reduceMotion = reduceMotion,
            height = canvasHeight ?: 240.dp,
        )

        is ParamType.GraphP -> GraphCanvasEditor(
            graph = param.value as? ProbeValue.GraphV ?: ProbeValue.GraphV(0, emptyList(), type.directed),
            type = type,
            maxNodes = min(type.maxNodes, param.builderMax ?: type.maxNodes),
            label = param.name,
            onChange = { onChange(it) },
            onCommit = onCommit,
            readOnly = readOnly,
            highlight = highlight,
            reduceMotion = reduceMotion,
            height = canvasHeight ?: 260.dp,
        )

        else -> Box(Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(8.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(Res.string.builder_unsupported, valueText(param.value)), style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 4)
        }
    }
}

/**
 * The borderless segmented `false | true` pill: a `bgElevated` track, the chosen half on `bgHover` with a crisp 2 dp
 * `buggyAccent` ring. Each half is a 48 dp-tall touch target.
 */
@Composable
private fun BooleanToggle(value: Boolean, readOnly: Boolean, onSet: (Boolean) -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 96.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .height(CounterproofTokens.MinTouch)
                .clip(CircleShape)
                .background(CounterproofColors.bgElevated)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(false, true).forEach { b ->
                val chosen = b == value
                Box(
                    Modifier
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(if (chosen) CounterproofColors.bgHover else CounterproofColors.bgElevated)
                        .then(if (chosen) Modifier.border(BuilderStyle.Ring, BuilderStyle.Selected, CircleShape) else Modifier)
                        .selectable(selected = chosen, enabled = !readOnly, role = Role.RadioButton, onClick = { if (!chosen) onSet(b) })
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(b.toString(), style = CounterproofTypography.codeBodyDesktop, color = if (chosen) CounterproofColors.textPrimary else CounterproofColors.textSecondary)
                }
            }
        }
    }
}

private fun scalarOf(value: ProbeValue): Long = when (value) {
    is ProbeValue.IntV -> value.value.toLong()
    is ProbeValue.LongV -> value.value
    else -> 0L
}

@Preview
@Composable
private fun StructureBuilderPreview() {
    CounterproofPreviewTheme {
        StructureBuilder(
            params = listOf(
                ParamUi(
                    "a",
                    ParamType.IntArrP(2, 64, 0, 30),
                    ProbeValue.IntArrV(listOf(4, 8, 15, 16, 23)),
                    builderMax = 12,
                    brushes = listOf(BrushUi("sorted-up", "Sorted up"), BrushUi("all-equal", "All equal")),
                ),
                ParamUi("k", ParamType.IntP(1, 64), ProbeValue.IntV(3), builderMax = 12),
            ),
            selected = 0,
            onSelect = {},
            onChange = { _, _ -> },
            onCommit = {},
            onBrush = { _, _ -> },
            highlight = setOf(InputRef(0, 3)),
            modifier = Modifier.background(CounterproofColors.bgSurface).padding(16.dp),
        )
    }
}

@Preview
@Composable
private fun BooleanTogglePreview() {
    CounterproofPreviewTheme {
        StructureBuilder(
            params = listOf(ParamUi("flag", ParamType.BoolP, ProbeValue.BoolV(true))),
            selected = 0,
            onSelect = {},
            onChange = { _, _ -> },
            onCommit = {},
            onBrush = { _, _ -> },
            modifier = Modifier.background(CounterproofColors.bgSurface).padding(16.dp),
        )
    }
}
