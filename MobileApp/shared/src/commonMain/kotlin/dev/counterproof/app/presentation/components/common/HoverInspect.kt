package dev.counterproof.app.presentation.components.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.hover_sealed
import dev.counterproof.app.generated.resources.hover_unset
import dev.counterproof.app.generated.resources.hover_writes
import dev.counterproof.app.presentation.components.replay.HoverUi
import dev.counterproof.app.presentation.components.replay.HoverValueUi
import dev.counterproof.app.presentation.components.replay.StepList
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * Hover inspection (blueprint Sections 1.3 and 7.2): a mouse entering the element reports [name] and leaving reports
 * null; on touch a tap toggles it ([hovered] says whether it is the inspected one). The screen then shows the value
 * at the playhead in every lane ([HoverInspectBar]) and marks the variable's writes on the timeline.
 */
fun Modifier.hoverInspect(name: String, hovered: Boolean, onHover: ((String?) -> Unit)?): Modifier {
    if (onHover == null) return this
    return pointerInput(name, hovered, onHover) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull() ?: continue
                when {
                    change.type == PointerType.Mouse && event.type == PointerEventType.Enter -> onHover(name)
                    change.type == PointerType.Mouse && event.type == PointerEventType.Exit -> onHover(null)
                    change.type != PointerType.Mouse && event.type == PointerEventType.Release -> onHover(if (hovered) null else name)
                }
            }
        }
    }
}

/** "best · Suspect 2 · Reference sealed · written at 3 steps" for the inspected variable. */
@Composable
fun HoverInspectBar(hover: HoverUi?, modifier: Modifier = Modifier) {
    if (hover == null) return
    val sealed = stringResource(Res.string.hover_sealed)
    val unset = stringResource(Res.string.hover_unset)
    val writes = stringResource(Res.string.hover_writes, hover.writeSteps.size)
    val values = hover.values.joinToString(" · ") { v ->
        "${v.label} ${when {
            v.sealed -> sealed
            v.value == null -> unset
            else -> v.value
        }}"
    }
    val text = listOf(hover.name, values.ifEmpty { null }, writes).filterNotNull().joinToString(" · ")
    val current by rememberUpdatedState(text)
    MonoText(
        text,
        style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
        modifier = modifier
            .fillMaxWidth()
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .semantics {
                contentDescription = "Hover inspect"
                stateDescription = current
            },
        maxLines = 2,
    )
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
        )
    }
}
