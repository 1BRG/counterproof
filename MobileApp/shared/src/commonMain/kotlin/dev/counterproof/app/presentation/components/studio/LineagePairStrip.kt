package dev.counterproof.app.presentation.components.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.lineage_pair_state_active
import dev.counterproof.app.generated.resources.lineage_pair_state_found
import dev.counterproof.app.generated.resources.lineage_pair_state_open
import dev.counterproof.app.generated.resources.lineage_strip_description
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.stringResource

/** One revision pair of Version History: `v1→v2`, whether it is told apart, and whether it is the one being solved. */
@Immutable
data class LineagePairUi(
    val from: String,
    val to: String,
    val separated: Boolean,
    val active: Boolean = false,
)

/**
 * The compact borderless revision-pair strip of Version History: `v1→v2 ✓ · v2→v3 ●`. A told-apart pair sits on
 * `solvedTint` with a green check; the active pair on `bgHover` with a blue dot; the rest on `bgElevated`.
 */
@Composable
fun LineagePairStrip(
    pairs: List<LineagePairUi>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(Res.string.lineage_strip_description)
    val foundState = stringResource(Res.string.lineage_pair_state_found)
    val activeState = stringResource(Res.string.lineage_pair_state_active)
    val openState = stringResource(Res.string.lineage_pair_state_open)
    Row(
        modifier = modifier
            .semantics { contentDescription = description }
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        pairs.forEachIndexed { index, pair ->
            val fill = when {
                pair.active -> CounterproofColors.bgHover
                pair.separated -> CounterproofColors.solvedTint
                else -> CounterproofColors.bgElevated
            }
            val state = when {
                pair.separated -> foundState
                pair.active -> activeState
                else -> openState
            }
            Row(
                modifier = Modifier
                    .height(CounterproofTokens.PillHeightCompact)
                    .clip(CircleShape)
                    .background(fill)
                    .selectable(selected = pair.active, role = Role.Tab, onClick = { onSelect(index) })
                    .semantics { stateDescription = state }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "${pair.from}→${pair.to}", style = CounterproofTypography.uiLabel, color = CounterproofColors.textPrimary, maxLines = 1)
                if (pair.separated || pair.active) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (pair.separated) "✓" else "●",
                        style = CounterproofTypography.uiCaption,
                        color = if (pair.separated) CounterproofColors.solved else CounterproofColors.buggyAccent,
                    )
                }
            }
        }
    }
}

@Preview
@Composable
private fun LineagePairStripPreview() {
    StudioPreviewSurface {
        LineagePairStrip(
            pairs = listOf(
                LineagePairUi("v1", "v2", separated = true),
                LineagePairUi("v2", "v3", separated = false, active = true),
                LineagePairUi("v3", "v4", separated = false),
            ),
            onSelect = {},
        )
    }
}
