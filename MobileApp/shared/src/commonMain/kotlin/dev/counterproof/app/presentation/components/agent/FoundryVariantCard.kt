package dev.counterproof.app.presentation.components.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.code_source_description
import dev.counterproof.app.generated.resources.foundry_option_cd
import dev.counterproof.app.generated.resources.foundry_option_state_hidden
import dev.counterproof.app.generated.resources.foundry_option_state_shown
import dev.counterproof.app.generated.resources.foundry_variant_hide_source
import dev.counterproof.app.generated.resources.foundry_variant_show_source
import dev.counterproof.app.presentation.components.rulings.blockAccent
import dev.counterproof.app.presentation.components.rulings.optionName
import dev.counterproof.app.presentation.components.studio.CodeLineUi
import dev.counterproof.app.presentation.components.studio.MetaPill
import dev.counterproof.app.presentation.components.studio.SyntaxCodeCard
import dev.counterproof.app.presentation.components.studio.TonalPillButton
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/** Test tags of Puzzle Creator option cards (shared by the Puzzle Creator and agent run screens). */
object FoundryVariantTags {
    fun variant(lane: Int): String = "foundry_variant_$lane"

    fun toggle(lane: Int): String = "foundry_variant_toggle_$lane"
}

/**
 * One generated option of the Puzzle Creator: a tinted `Option A` pill, its label and rationale, and its code in a
 * [SyntaxCodeCard] when [expanded] (the tonal `Show code` / `Hide code` pill calls [onToggle]). Borderless on
 * `bgRail`. Semantics: "Generated option <label>", state "Option A · code shown|hidden".
 */
@Composable
fun FoundryVariantCard(
    lane: Int,
    label: String,
    rationale: String,
    source: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val option = optionName(lane)
    val visibility = stringResource(if (expanded) Res.string.foundry_variant_hide_source else Res.string.foundry_variant_show_source)
    val description = stringResource(Res.string.foundry_option_cd, label)
    val state = stringResource(if (expanded) Res.string.foundry_option_state_shown else Res.string.foundry_option_state_hidden, option)
    val lines = remember(source) { source.trimEnd().lines().mapIndexed { i, text -> CodeLineUi(i + 1, text) } }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CounterproofColors.bgRail)
            .semantics {
                contentDescription = description
                stateDescription = state
            }
            .testTag(FoundryVariantTags.variant(lane))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val accent = blockAccent(lane % 3)
            MetaPill(option, fill = accent.copy(alpha = 0.14f), ink = accent)
            Text(
                label,
                style = CounterproofTypography.uiLabel,
                color = CounterproofColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TonalPillButton(visibility, onToggle, Modifier.testTag(FoundryVariantTags.toggle(lane)), height = 36.dp)
        }
        if (rationale.isNotBlank()) Text(rationale, style = CounterproofTypography.uiCaption, color = CounterproofColors.textSecondary)
        if (expanded) {
            Box(Modifier.fillMaxWidth()) {
                SyntaxCodeCard(lines = lines, contentDescription = stringResource(Res.string.code_source_description, option))
            }
        }
    }
}

@Preview
@Composable
private fun FoundryVariantCardPreview() {
    CounterproofPreviewTheme {
        Column(Modifier.background(CounterproofColors.bgSurface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FoundryVariantCard(0, "Sort + merge", "Sorts by start, then merges touching intervals.", "fun solve(xs: List<Interval>): List<Interval> {\n    return xs\n}", expanded = true, onToggle = {})
            FoundryVariantCard(1, "Strict overlap", "Merges only overlapping intervals.", "", expanded = false, onToggle = {})
        }
    }
}
