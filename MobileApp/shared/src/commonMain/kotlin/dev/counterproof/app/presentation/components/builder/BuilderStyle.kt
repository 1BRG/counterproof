package dev.counterproof.app.presentation.components.builder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography

/**
 * The shared warm-charcoal dialect of the seven input builders (North Star Phase 2): matte `bgHover` / `bgElevated`
 * shapes, a crisp 2 dp `buggyAccent` ring for the selected element, Root Cause as a `rootCauseTint` fill with a 2 dp
 * `rootCause` outline, dashed `borderSubtle` ghost slots for `+ Add`, and borderless tonal pills for every control.
 */
internal object BuilderStyle {
    val Shape = CounterproofColors.bgHover
    val Tile = CounterproofColors.bgElevated
    val Selected = CounterproofColors.buggyAccent
    val RootCause = CounterproofColors.rootCause
    val RootCauseFill = CounterproofColors.rootCauseTint
    val Ghost = CounterproofColors.borderSubtle
    val Ring = 2.dp
}

/**
 * A borderless tonal pill for a builder control (`+ Child`, `Move`, `+ Node`, `+ Add interval`). [selected] lifts it to
 * `bgHover`. On `bgSurface` stages the `bgElevated` fill reads as a soft raised pill.
 */
@Composable
internal fun BuilderPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    description: String? = null,
    height: Dp = CounterproofTokens.PillHeightCompact,
) {
    Box(
        modifier
            .height(height)
            .widthIn(min = height)
            .clip(CircleShape)
            .background(if (selected) CounterproofColors.bgHover else CounterproofColors.bgElevated)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = if (selected) CounterproofTypography.uiLabel else CounterproofTypography.uiBody,
            color = if (enabled) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The one-line first-use micro-cue under a builder: `textMuted` 12 sp (the stage is `bgSurface`, so AA holds). */
@Composable
internal fun BuilderMicroCue(text: String, modifier: Modifier = Modifier) {
    Text(text, style = CounterproofTypography.uiCaption, color = CounterproofColors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** A dashed 1 dp `borderSubtle` outline: the ghost slot of `+ Add`, `+ Interval` and `+`. */
internal fun Modifier.ghostSlot(radius: Dp): Modifier = drawWithCache {
    val stroke = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
    val corner = CornerRadius(radius.toPx())
    onDrawBehind { drawRoundRect(BuilderStyle.Ghost, cornerRadius = corner, style = stroke) }
}
