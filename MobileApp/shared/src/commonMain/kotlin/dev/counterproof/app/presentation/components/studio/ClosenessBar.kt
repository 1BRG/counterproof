package dev.counterproof.app.presentation.components.studio

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.presentation.theme.CounterproofTokens

/*
 * The temperature bands of the fill (whole-bar colour by closeness): cool blue up to 45%, warm amber 45%–85%, hot coral
 * 85%–99%, mint only at 100%. Each change of band blends over a short 10-point window centred on its boundary, so the
 * colour shifts smoothly as the fraction animates instead of snapping.
 */
private const val COOL_END = 0.40f
private const val WARM_START = 0.50f
private const val WARM_END = 0.80f
private const val HOT_START = 0.90f
private const val HIT_AT = 0.999f

/** How far the invalid-input fill is pulled from amber toward the track: a calm, muted warning, not progress. */
private const val INVALID_MUTE = 0.55f

/**
 * Closeness as a temperature: a crisp 8 dp rounded track ([CounterproofColors.closenessTrack]) filled up to [fraction]
 * in one solid colour that warms with it ([closenessColor]: cool blue → warm amber → hot coral, and mint only for a
 * full bar, i.e. the bug is found). An invalid input ([valid] `false`) instead fills the whole track with a calm muted
 * amber, so it never reads as closeness progress. No blur, no halo, no shadow.
 *
 * [fraction] animates with a spring; the animated value is read only in the draw phase, so the bar redraws without
 * recomposing. Colours are value classes resolved in the draw phase; the draw lambda allocates nothing.
 */
@Composable
fun ClosenessBar(
    fraction: Float,
    contentDescription: String,
    modifier: Modifier = Modifier,
    stateDescription: String? = null,
    animate: Boolean = true,
    valid: Boolean = true,
) {
    val target = fraction.coerceIn(0f, 1f)
    val animated: State<Float> = animateFloatAsState(
        targetValue = target,
        animationSpec = if (animate) spring(stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "closeness",
    )
    ClosenessBar(
        fraction = { animated.value },
        contentDescription = contentDescription,
        modifier = modifier,
        stateDescription = stateDescription,
        semanticsFraction = target,
        valid = valid,
    )
}

/**
 * The draw-phase overload for callers that drive [fraction] themselves (for example from a playhead). [semanticsFraction]
 * is what accessibility and tests read, since [fraction] is not observed outside the draw phase. [valid] `false` draws
 * the muted invalid-input fill instead of the temperature fill.
 */
@Composable
fun ClosenessBar(
    fraction: () -> Float,
    contentDescription: String,
    semanticsFraction: Float,
    modifier: Modifier = Modifier,
    stateDescription: String? = null,
    valid: Boolean = true,
) {
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(CounterproofTokens.ClosenessBarHeight)
            .semantics {
                this.contentDescription = contentDescription
                progressBarRangeInfo = ProgressBarRangeInfo(semanticsFraction.coerceIn(0f, 1f), 0f..1f)
                if (stateDescription != null) this.stateDescription = stateDescription
            }
            .drawWithCache {
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                val invalidFill = lerp(CounterproofColors.closenessWarm, CounterproofColors.closenessTrack, INVALID_MUTE)
                onDrawBehind {
                    drawRoundRect(color = CounterproofColors.closenessTrack, cornerRadius = radius)
                    if (!valid) {
                        drawRoundRect(color = invalidFill, cornerRadius = radius)
                        return@onDrawBehind
                    }
                    val f = fraction().coerceIn(0f, 1f)
                    if (f > 0f) {
                        // Never narrower than the pill's own height, so a small fill stays a clean rounded cap.
                        val width = (size.width * f).coerceAtLeast(size.height)
                        drawRoundRect(color = closenessColor(f), size = Size(width, size.height), cornerRadius = radius)
                    }
                }
            },
    )
}

/**
 * The closeness temperature at [fraction]: cool blue (0%–45%) → warm amber (45%–85%) → hot coral (85%–99%), and mint
 * only at 100% or for a [hit]. The same colour the bar fills with, for small marks such as the Tries dots.
 */
fun closenessColor(fraction: Float, hit: Boolean = false): Color {
    val f = fraction.coerceIn(0f, 1f)
    if (hit || f >= HIT_AT) return CounterproofColors.closenessHit
    return when {
        f <= COOL_END -> CounterproofColors.closenessCold
        f < WARM_START -> lerp(CounterproofColors.closenessCold, CounterproofColors.closenessWarm, (f - COOL_END) / (WARM_START - COOL_END))
        f <= WARM_END -> CounterproofColors.closenessWarm
        f < HOT_START -> lerp(CounterproofColors.closenessWarm, CounterproofColors.closenessHot, (f - WARM_END) / (HOT_START - WARM_END))
        else -> CounterproofColors.closenessHot
    }
}

@Preview
@Composable
private fun ClosenessBarPreview() {
    StudioPreviewSurface {
        ClosenessBar(fraction = 1f, contentDescription = "Closeness", animate = false)
        ClosenessBar(fraction = 0.62f, contentDescription = "Closeness", stateDescription = "62% close", animate = false)
        ClosenessBar(fraction = 0.2f, contentDescription = "Closeness", animate = false)
        ClosenessBar(fraction = 0f, contentDescription = "Closeness", animate = false)
        ClosenessBar(fraction = 0.9f, contentDescription = "Closeness", animate = false)
        ClosenessBar(fraction = 0.3f, contentDescription = "Closeness", stateDescription = "Invalid input", animate = false, valid = false)
    }
}
