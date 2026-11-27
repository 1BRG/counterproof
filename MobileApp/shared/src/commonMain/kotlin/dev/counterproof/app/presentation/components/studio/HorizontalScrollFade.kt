package dev.counterproof.app.presentation.components.studio

import androidx.compose.foundation.ScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A horizontal scroll hint: the start / end edge of a sideways-scrolling row fades out while [scroll] can still move
 * that way, whatever sits behind it (the content is masked in an offscreen layer, so no background colour is assumed).
 * Apply it *before* `horizontalScroll` so the fade stays pinned to the viewport. The brushes are cached per size and
 * [ScrollState.canScrollForward] / [ScrollState.canScrollBackward] are read in the draw phase only, so scrolling
 * redraws without recomposing and drawing allocates nothing.
 */
fun Modifier.horizontalScrollFade(scroll: ScrollState, width: Dp = 28.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val fade = width.toPx().coerceAtMost(size.width / 2f)
        val stripe = Size(fade, size.height)
        val endOrigin = Offset(size.width - fade, 0f)
        val startMask = Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = fade)
        val endMask = Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - fade, endX = size.width)
        onDrawWithContent {
            drawContent()
            if (scroll.canScrollBackward) drawRect(startMask, topLeft = Offset.Zero, size = stripe, blendMode = BlendMode.DstIn)
            if (scroll.canScrollForward) drawRect(endMask, topLeft = endOrigin, size = stripe, blendMode = BlendMode.DstIn)
        }
    }
