package dev.counterproof.app.presentation.components.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.hover_clear
import dev.counterproof.app.generated.resources.hover_hint
import dev.counterproof.app.generated.resources.hover_sealed
import dev.counterproof.app.generated.resources.hover_unset
import dev.counterproof.app.generated.resources.hover_writes
import dev.counterproof.app.generated.resources.solve_buggy_code
import dev.counterproof.app.generated.resources.solve_expected
import dev.counterproof.app.presentation.components.replay.HoverUi
import dev.counterproof.app.presentation.components.replay.HoverValueUi
import dev.counterproof.app.presentation.components.replay.StepList
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * Variable inspection (blueprint Sections 1.3 and 7.2): a tap or click on the element inspects [name]; another tap
 * while it is the inspected one ([hovered]) clears it. The screen then shows the value at the playhead in every lane
 * ([HoverInspectBar]) and marks the variable's writes on the timeline.
 *
 * It is deliberately not a mouse-over: moving the pointer across a list toggled the inspection on every row it
 * crossed, and on touch a raw pointer-up fired at the end of a scroll. `detectTapGestures` only reports an up that
 * stayed within the touch slop and was not consumed by a scrolling parent. Screen readers get the same toggle as a
 * click action.
 */
fun Modifier.hoverInspect(name: String, hovered: Boolean, onHover: ((String?) -> Unit)?): Modifier {
    if (onHover == null) return this
    val next = if (hovered) null else name
    return this
        .semantics {
            onClick(label = if (hovered) "Clear $name" else "Inspect $name") {
                onHover(next)
                true
            }
        }
        .pointerInput(name, hovered, onHover) { detectTapGestures(onTap = { onHover(next) }) }
}

/**
 * "best · Suspect 2 · Reference sealed · written at 3 steps" for the inspected variable, else a hint. The bar always
 * takes the same two lines, so inspecting a variable or clearing it never moves what sits below. With [onClear], a
 * tap on the bar (or its `✕`) clears the inspection.
 */
@Composable
fun HoverInspectBar(hover: HoverUi?, modifier: Modifier = Modifier, onClear: (() -> Unit)? = null) {
    val sealed = stringResource(Res.string.hover_sealed)
    val unset = stringResource(Res.string.hover_unset)
    val hint = stringResource(Res.string.hover_hint)
    val clearLabel = stringResource(Res.string.hover_clear)
    val buggyLabel = stringResource(Res.string.solve_buggy_code)
    val expectedLabel = stringResource(Res.string.solve_expected)

    // The engine's lane labels read as the plain names, mapped at render time only.
    fun plain(label: String) = when (label) {
        "Suspect" -> buggyLabel
        "Reference" -> expectedLabel
        else -> label
    }
    val text = if (hover == null) {
        hint
    } else {
        val writes = stringResource(Res.string.hover_writes, hover.writeSteps.size)
        val values = hover.values.joinToString(" · ") { v ->
            "${plain(v.label)} ${when {
                v.sealed -> sealed
                v.value == null -> unset
                else -> v.value
            }}"
        }
        listOf(hover.name, values.ifEmpty { null }, writes).filterNotNull().joinToString(" · ")
    }
    val current by rememberUpdatedState(text)
    val clearable = hover != null && onClear != null
    val caption = MonoType.caption
    // Two caption lines plus padding, fixed: neither the text nor the clear mark (a fallback glyph with taller
    // metrics) may change the bar's height when an inspection starts or ends.
    val barHeight = with(LocalDensity.current) { (caption.lineHeight * 2).toDp() } + 8.dp
    Row(
        modifier
            .fillMaxWidth()
            .height(barHeight)
            .semantics {
                contentDescription = "Hover inspect"
                stateDescription = current
            }
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(4.dp))
            .then(if (clearable) Modifier.clickable(onClickLabel = clearLabel) { onClear?.invoke() } else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            modifier = Modifier.weight(1f),
            style = caption.copy(color = if (hover == null) BenchTokens.TextMuted else BenchTokens.TextPrimary),
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (clearable) Text("✕", style = caption.copy(color = BenchTokens.TextMuted), maxLines = 1)
    }
}

@Preview
@Composable
private fun HoverInspectBarPreview() {
    AppTheme(isDarkMode = true) {
        HoverInspectBar(
            HoverUi(
                "run",
                listOf(HoverValueUi(0, "Suspect", "2"), HoverValueUi(1, "Reference", null, sealed = true)),
                StepList(longArrayOf(3, 5)),
            ),
            onClear = {},
        )
    }
}
