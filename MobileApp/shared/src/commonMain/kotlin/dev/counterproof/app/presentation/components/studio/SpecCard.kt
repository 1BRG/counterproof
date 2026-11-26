package dev.counterproof.app.presentation.components.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.spec_overline
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/**
 * The puzzle spec: a borderless `bgSurface` card with a 3 dp warm-amber accent bar **inset** from the rounded corners
 * (it never touches or clips the outer radius), an optional `SPEC` overline (Desktop by default) and the spec text in
 * Plus Jakarta Sans.
 */
@Composable
fun SpecCard(
    text: String,
    modifier: Modifier = Modifier,
    compact: Boolean = LocalAppWindowClass.current == AppWindowClass.Compact,
    showOverline: Boolean = !compact,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CounterproofTokens.CardRadius))
            .background(CounterproofColors.bgSurface)
            .height(IntrinsicSize.Min)
            .padding(start = CounterproofTokens.SpecAccentInset, end = CounterproofTokens.CardPadding)
            .padding(vertical = CounterproofTokens.CardPadding),
    ) {
        Box(
            modifier = Modifier
                .width(CounterproofTokens.SpecAccentWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(CounterproofColors.expectedAccent),
        )
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (showOverline) {
                Text(
                    text = stringResource(Res.string.spec_overline),
                    style = CounterproofTypography.microOverline,
                    color = CounterproofColors.textMuted,
                )
            }
            Text(
                text = text,
                style = if (compact) CounterproofTypography.bodySpecPhone else CounterproofTypography.bodySpecDesktop,
                color = CounterproofColors.textPrimary,
            )
        }
    }
}

@Preview
@Composable
private fun SpecCardPreview() {
    StudioPreviewSurface {
        SpecCard(text = "Return true if the undirected graph is a tree: connected and without a cycle.", compact = true)
        SpecCard(text = "Return true if the undirected graph is a tree: connected and without a cycle.", compact = false)
    }
}
