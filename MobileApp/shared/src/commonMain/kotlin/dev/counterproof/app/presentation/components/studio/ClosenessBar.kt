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
import androidx.compose.ui.graphics.Brush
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

/** Where the four ramp colours sit along the full track (cold → warm → hot → hit). */
private const val STOP_WARM = 0.55f
private const val STOP_HOT = 0.8f

/**
 * Closeness: the only gradient in the app. A crisp 8 dp rounded track ([CounterproofColors.closenessTrack]) with the
 * 4-stop ramp laid across the **full** track width and revealed up to [fraction], so 62% shows blue through amber and
 * only a full bar reaches green. No blur, no halo, no shadow.
 *
 * [fraction] animates with a spring; the animated value is read only in the draw phase, so the bar redraws without
 * recomposing. The brush is built once per size in [drawWithCache]; the draw lambda allocates nothing.
 */
@Composable
fun ClosenessBar(
    fraction: Float,
    contentDescription: String,
    modifier: Modifier = Modifier,
    stateDescription: String? = null,
    animate: Boolean = true,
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
    )
}

/**
 * The draw-phase overload for callers that drive [fraction] themselves (for example from a playhead). [semanticsFraction]
 * is what accessibility and tests read, since [fraction] is not observed outside the draw phase.
 */
@Composable
fun ClosenessBar(
    fraction: () -> Float,
    contentDescription: String,
    semanticsFraction: Float,
    modifier: Modifier = Modifier,
    stateDescription: String? = null,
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
                val ramp = Brush.horizontalGradient(
                    0f to CounterproofColors.closenessCold,
                    STOP_WARM to CounterproofColors.closenessWarm,
                    STOP_HOT to CounterproofColors.closenessHot,
                    1f to CounterproofColors.closenessHit,
                    startX = 0f,
                    endX = size.width,
                )
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                onDrawBehind {
                    drawRoundRect(color = CounterproofColors.closenessTrack, cornerRadius = radius)
                    val f = fraction().coerceIn(0f, 1f)
                    if (f > 0f) {
                        // Never narrower than the pill's own height, so a small fill stays a clean rounded cap.
                        val width = (size.width * f).coerceAtLeast(size.height)
                        drawRoundRect(brush = ramp, size = Size(width, size.height), cornerRadius = radius)
                    }
                }
            },
    )
}

/**
 * The closeness ramp's colour at [fraction] (cold indigo → warm amber → hot coral), or mint for a [hit]: the same
 * spectrum as the bar, for small marks such as the Tries dots. Below a hit the colour never passes hot coral.
 */
fun closenessColor(fraction: Float, hit: Boolean = false): Color {
    if (hit) return CounterproofColors.closenessHit
    val f = fraction.coerceIn(0f, 1f)
    return when {
        f <= STOP_WARM -> lerp(CounterproofColors.closenessCold, CounterproofColors.closenessWarm, f / STOP_WARM)
        f <= STOP_HOT -> lerp(CounterproofColors.closenessWarm, CounterproofColors.closenessHot, (f - STOP_WARM) / (STOP_HOT - STOP_WARM))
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
    }
}
