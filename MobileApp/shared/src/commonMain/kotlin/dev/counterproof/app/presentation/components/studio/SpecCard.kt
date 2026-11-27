package dev.counterproof.app.presentation.components.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.spec_overline
import dev.counterproof.app.generated.resources.spec_show_less
import dev.counterproof.app.generated.resources.spec_show_more
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.navigation.LocalAppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/**
 * The puzzle spec: a borderless `bgSurface` card with a 3 dp warm-amber accent bar **inset** from the rounded corners
 * (it never touches or clips the outer radius), an optional `SPEC` overline (Desktop by default) and the spec text in
 * Plus Jakarta Sans.
 *
 * Long statements collapse to [collapsedLines] lines with an ellipsis and an inline `Show more` / `Show less` toggle;
 * a spec that fits shows no toggle at all. Expanded, the text scrolls inside [expandedMaxHeight] (180 dp on Desktop,
 * 140 dp on phone), so a multi-paragraph spec never crushes the code card or pushes the phone dock off-screen.
 * [verticalPadding] tightens the card where every dp counts (the phone Solve column).
 */
@Composable
fun SpecCard(
    text: String,
    modifier: Modifier = Modifier,
    compact: Boolean = LocalAppWindowClass.current == AppWindowClass.Compact,
    showOverline: Boolean = !compact,
    collapsedLines: Int = SPEC_COLLAPSED_LINES,
    expandedMaxHeight: Dp = if (compact) SPEC_MAX_HEIGHT_COMPACT else SPEC_MAX_HEIGHT,
    verticalPadding: Dp = CounterproofTokens.CardPadding,
) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var hasOverflow by remember(text) { mutableStateOf(false) }
    val toggleLabel = stringResource(if (expanded) Res.string.spec_show_less else Res.string.spec_show_more)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CounterproofTokens.CardRadius))
            .background(CounterproofColors.bgSurface)
            .height(IntrinsicSize.Min)
            .padding(start = CounterproofTokens.SpecAccentInset, end = CounterproofTokens.CardPadding)
            .padding(vertical = verticalPadding),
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
                maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
                overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) hasOverflow = it.hasVisualOverflow },
                modifier = if (expanded) Modifier.heightIn(max = expandedMaxHeight).verticalScroll(rememberScrollState()) else Modifier,
            )
            if (expanded || hasOverflow) {
                Text(
                    text = toggleLabel,
                    style = CounterproofTypography.uiLabel,
                    color = CounterproofColors.textSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { expanded = !expanded }
                        .padding(vertical = 2.dp),
                )
            }
        }
    }
}

private const val SPEC_COLLAPSED_LINES = 3
private val SPEC_MAX_HEIGHT = 180.dp
private val SPEC_MAX_HEIGHT_COMPACT = 140.dp

@Preview
@Composable
private fun SpecCardPreview() {
    StudioPreviewSurface {
        SpecCard(text = "Return true if the undirected graph is a tree: connected and without a cycle.", compact = true)
        SpecCard(text = "Return true if the undirected graph is a tree: connected and without a cycle.", compact = false)
        SpecCard(text = LONG_SPEC, compact = true)
    }
}

private const val LONG_SPEC = "Merge every overlapping interval and return the merged list sorted by start. Two intervals " +
    "overlap when one starts at or before the other ends. Touching intervals such as [1, 2] and [2, 3] merge into [1, 3]. " +
    "An empty list stays empty, and a single interval is returned unchanged."
