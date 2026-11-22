package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_unsupported
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.screens.bench.BrushUi
import dev.counterproof.app.presentation.screens.bench.ParamUi
import dev.counterproof.app.presentation.screens.bench.ReductionUi
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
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
 * The Structure Builder (blueprint Section 7.2): parameter tabs when a case has more than one parameter, one editor
 * chosen by [ParamType], and the [BrushStrip] underneath. With [reduction] set the builder is read-only and plays the
 * reduction frames in a [ReductionTheatre].
 *
 * Arrays use [ArrayBarsEditor], scalars [ScalarStepper] (and a Boolean toggle), interval lists [IntervalsEditor],
 * strings [StringCellsEditor], trees [TreeCanvasEditor] and graphs [GraphCanvasEditor] (view-only above
 * [ForceLayout.MAX_INTERACTIVE_NODES] nodes, where brushes set them).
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
    editorHeight: Dp? = null,
    showBrushes: Boolean = true,
) {
    if (params.isEmpty()) return
    val index = selected.coerceIn(0, params.lastIndex)
    val param = params[index]
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (params.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                params.forEachIndexed { i, p ->
                    FilterChip(
                        selected = i == index,
                        onClick = { onSelect(i) },
                        label = { Text("${p.name} = ${valueText(p.value).take(24)}", style = MonoType.caption, color = BenchTokens.TextPrimary, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = BenchTokens.Surface, selectedContainerColor = BenchTokens.SurfaceRaised),
                    )
                }
            }
        }
        if (reduction != null) {
            ReductionTheatre(reduction, param, index, reduceMotion = reduceMotion, height = editorHeight ?: 220.dp)
            return@Column
        }
        // One editor instance per parameter: two parameters of one type share a call site, and an editor's gesture
        // handlers, open keypad and drag state must not carry over (with the old bounds) to the next tab.
        key(index) {
            ParamEditor(
                param = param,
                readOnly = !enabled,
                highlight = highlight.filter { it.param == index && it.index >= 0 }.mapTo(HashSet()) { it.index },
                reduceMotion = reduceMotion,
                onChange = { onChange(index, it) },
                onCommit = onCommit,
                editorHeight = editorHeight,
            )
        }
        if (showBrushes) BrushStrip(param.brushes, onBrush = { onBrush(index, it) }, enabled = enabled)
    }
}

@Composable
private fun ParamEditor(
    param: ParamUi,
    readOnly: Boolean,
    highlight: Set<Int>,
    reduceMotion: Boolean,
    onChange: (ProbeValue) -> Unit,
    onCommit: () -> Unit,
    editorHeight: Dp? = null,
) {
    val barsHeight = editorHeight ?: 220.dp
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
            height = barsHeight,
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
            height = barsHeight,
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

        ParamType.BoolP -> {
            val current = (param.value as? ProbeValue.BoolV)?.value ?: false
            Row(Modifier.fillMaxWidth().heightIn(min = 96.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                listOf(false, true).forEach { b ->
                    FilterChip(
                        selected = current == b,
                        enabled = !readOnly,
                        onClick = {
                            onChange(ProbeValue.BoolV(b))
                            onCommit()
                        },
                        label = { Text(b.toString(), style = MonoType.value, color = BenchTokens.TextPrimary) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = BenchTokens.Surface, selectedContainerColor = BenchTokens.SurfaceRaised),
                    )
                }
            }
        }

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
        )

        else -> Box(Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(8.dp), contentAlignment = Alignment.Center) {
            MonoText(stringResource(Res.string.builder_unsupported, valueText(param.value)), style = MonoType.caption, maxLines = 4)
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
    AppTheme(isDarkMode = true) {
        StructureBuilder(
            params = listOf(
                ParamUi(
                    "a",
                    ParamType.IntArrP(2, 64, 0, 1000),
                    ProbeValue.IntArrV(listOf(4, 8, 15, 16, 23, 42)),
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
            modifier = Modifier.background(BenchTokens.Surface).padding(12.dp),
        )
    }
}
