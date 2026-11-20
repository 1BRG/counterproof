package dev.counterproof.app.presentation.components.builder

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.builder_reset_zoom
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/**
 * Zoom about the canvas centre for the tree and graph editors: the draw phase scales by `zoom` around the centre, and
 * pointer positions map back to layout coordinates with [toContent].
 */
internal object CanvasZoom {
    const val MIN = 0.5f
    const val MAX = 3f
    private const val WHEEL_STEP = 1.1f

    fun clamp(zoom: Float): Float = if (zoom.isFinite()) zoom.coerceIn(MIN, MAX) else 1f

    /** The layout coordinate under screen coordinate [v] on an axis centred at [center]. */
    fun toContent(v: Float, center: Float, zoom: Float): Float = center + (v - center) / clamp(zoom)

    /** The screen coordinate of layout coordinate [v]. */
    fun toScreen(v: Float, center: Float, zoom: Float): Float = center + (v - center) * clamp(zoom)

    /** One wheel notch: up (negative delta) zooms in. */
    fun wheel(zoom: Float, deltaY: Float): Float = clamp(if (deltaY < 0f) zoom * WHEEL_STEP else zoom / WHEEL_STEP)

    fun isZoomed(zoom: Float): Boolean = kotlin.math.abs(zoom - 1f) > 0.01f
}

/**
 * How a press on a canvas editor ended its slop phase (a still press is a long press: the caller's timeout). [Cancel]:
 * the gesture was torn down (see [isCancelUp]), which must not act like a tap.
 */
internal enum class CanvasPress { Tap, Drag, Pinch, Cancel }

/**
 * An up that arrives already consumed: the synthetic release Compose sends when the pointer input is cancelled (the
 * editor turned read-only or left the composition mid-gesture), or one an ancestor claimed. Like Compose's own tap and
 * drag detectors, the editors treat it as a cancellation, never as a drop.
 */
internal fun PointerInputChange.isCancelUp(): Boolean = !pressed && isConsumed

/**
 * After a down: a tap, a drag past the touch slop in any direction, or a second finger (a pinch). With [claimDrag] the
 * move that crosses the slop is consumed, so a scrolling parent stays still while a node is dragged; a drag that
 * starts on empty canvas is left to the parent.
 */
internal suspend fun AwaitPointerEventScope.awaitCanvasPress(id: PointerId, start: Offset, claimDrag: Boolean): CanvasPress {
    while (true) {
        val event = awaitPointerEvent()
        var pressed = 0
        for (c in event.changes) if (c.pressed) pressed++
        if (pressed >= 2) {
            for (c in event.changes) c.consume()
            return CanvasPress.Pinch
        }
        val change = event.changes.firstOrNull { it.id == id } ?: return CanvasPress.Tap
        if (change.isCancelUp()) return CanvasPress.Cancel
        if (!change.pressed) return CanvasPress.Tap
        if ((change.position - start).getDistance() > viewConfiguration.touchSlop) {
            if (claimDrag) change.consume()
            return CanvasPress.Drag
        }
    }
}

/** Follows a pinch until every pointer is up, scaling [zoom] (clamped to [CanvasZoom.MIN]..[CanvasZoom.MAX]). */
internal suspend fun AwaitPointerEventScope.trackPinch(zoom: MutableFloatState) {
    while (true) {
        val event = awaitPointerEvent()
        var pressed = 0
        for (c in event.changes) if (c.pressed) pressed++
        if (pressed == 0) return
        if (pressed >= 2) zoom.floatValue = CanvasZoom.clamp(zoom.floatValue * event.calculateZoom())
        for (c in event.changes) if (c.positionChanged()) c.consume()
    }
}

/** Ctrl (or Cmd) + scroll wheel zooms; a plain wheel is left to the scrolling parent. */
internal fun Modifier.wheelZoom(zoom: MutableFloatState): Modifier = pointerInput(zoom) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type != PointerEventType.Scroll) continue
            val mods = event.keyboardModifiers
            if (!mods.isCtrlPressed && !mods.isMetaPressed) continue
            val c = event.changes.firstOrNull() ?: continue
            if (c.scrollDelta.y == 0f) continue
            zoom.floatValue = CanvasZoom.wheel(zoom.floatValue, c.scrollDelta.y)
            c.consume()
        }
    }
}

/** Puts the zoom back to 1: a spring, or a snap with [reduceMotion]. */
internal suspend fun resetZoom(zoom: MutableFloatState, reduceMotion: Boolean) {
    if (reduceMotion) {
        zoom.floatValue = 1f
    } else {
        animate(zoom.floatValue, 1f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { v, _ -> zoom.floatValue = v }
    }
}

/** The chip that puts the zoom back to 1. */
@Composable
internal fun ResetZoomChip(onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(stringResource(Res.string.builder_reset_zoom), style = MonoType.caption, color = BenchTokens.TextPrimary) },
        colors = AssistChipDefaults.assistChipColors(containerColor = BenchTokens.Surface),
    )
}

/**
 * What a tree or graph above [ForceLayout.MAX_INTERACTIVE_NODES] nodes shows instead of a canvas: a one-line summary and
 * the view-only notice. Brush-made structures with thousands of nodes stay instant.
 */
@Composable
internal fun ViewOnlySummary(description: String, state: String, summary: String, banner: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = 96.dp)
            .background(BenchTokens.SurfaceRaised, RoundedCornerShape(8.dp))
            .padding(12.dp)
            .semantics {
                contentDescription = description
                stateDescription = state
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MonoText(summary, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 2)
        MonoText(banner, style = MonoType.caption, color = BenchTokens.TextMuted, maxLines = 1)
    }
}
