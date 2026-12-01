package dev.counterproof.app.presentation.components.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography

/** Tier 2 of the control system: toggles, filters and presets are 10 dp rounded rectangles with a 1 dp hairline. */
val ToggleChipShape = RoundedCornerShape(10.dp)

/**
 * A tier-2 input preset (`Triangle + isolated`, `Cycle`, a bot `Saboteur · 1300`): `bgElevated` with a 1 dp
 * `borderSubtle` hairline. [selected] swaps to a 14% [accent] tint with a solid [accent] border.
 */
@Composable
fun PresetPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    accent: Color = CounterproofColors.buggyAccent,
    height: Dp = CounterproofTokens.PillHeight,
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(ToggleChipShape)
            .background(if (selected) accent.copy(alpha = 0.14f) else CounterproofColors.bgElevated)
            .border(1.dp, if (selected) accent else CounterproofColors.borderSubtle, ToggleChipShape)
            .selectable(selected = selected, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = CounterproofTokens.PillPaddingH),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = CounterproofTypography.uiBody,
            color = if (enabled) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
            maxLines = 1,
        )
    }
}

/**
 * A tier-2 filter toggle. Active is the warm-white fill with near-black ink (well above 7:1); inactive is
 * `bgElevated` with primary text and a 1 dp `borderSubtle` hairline.
 */
@Composable
fun FilterPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(CounterproofTokens.PillHeightCompact)
            .clip(ToggleChipShape)
            .background(if (selected) CounterproofColors.ctaPrimaryFill else CounterproofColors.bgElevated)
            .border(1.dp, if (selected) CounterproofColors.ctaPrimaryFill else CounterproofColors.borderSubtle, ToggleChipShape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = CounterproofTokens.PillPaddingH),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = if (selected) CounterproofTypography.uiLabel else CounterproofTypography.uiBody,
            color = if (selected) CounterproofColors.ctaPrimaryInk else CounterproofColors.textPrimary,
            maxLines = 1,
        )
    }
}

/** Which side of the output comparison an [OutputPill] shows. */
enum class OutputSide { Buggy, Expected }

/**
 * `Buggy: false` / `Expected: false`: the [label] in sans (`textSecondary`, as required on a tint), the literal [value]
 * in JetBrains Mono with ligatures off. Borderless, on `buggyTint` or `expectedTint`.
 */
@Composable
fun OutputPill(
    side: OutputSide,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val tint = when (side) {
        OutputSide.Buggy -> CounterproofColors.buggyTint
        OutputSide.Expected -> CounterproofColors.expectedTint
    }
    Row(
        modifier = modifier
            .height(CounterproofTokens.PillHeightCompact)
            .clip(CircleShape)
            .background(tint)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = "$label $value" }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = CounterproofTypography.uiBody, color = CounterproofColors.textSecondary, maxLines = 1)
        Spacer(Modifier.width(6.dp))
        Text(text = value, style = CounterproofTypography.codeInline, color = CounterproofColors.textPrimary, maxLines = 1)
    }
}

/** The canvas the `studio` previews sit on. */
@Composable
internal fun StudioPreviewSurface(content: @Composable ColumnScope.() -> Unit) {
    CounterproofPreviewTheme {
        Column(
            modifier = Modifier.background(CounterproofColors.bgCanvas).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Preview
@Composable
private fun PillsPreview() {
    StudioPreviewSurface {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetPill(text = "Triangle + isolated", onClick = {})
            PresetPill(text = "Cycle", onClick = {}, selected = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterPill(text = "All", selected = true, onClick = {})
            FilterPill(text = "Compare", selected = false, onClick = {})
            FilterPill(text = "Versions", selected = false, onClick = {})
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutputPill(side = OutputSide.Buggy, label = "Buggy:", value = "false")
            OutputPill(side = OutputSide.Expected, label = "Expected:", value = "[0, 0]")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetPill(text = "Scatter · 800", onClick = {})
            PresetPill(text = "Saboteur · 1300", onClick = {})
        }
    }
}
