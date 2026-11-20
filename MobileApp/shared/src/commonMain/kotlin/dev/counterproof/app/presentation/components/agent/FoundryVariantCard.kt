package dev.counterproof.app.presentation.components.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.counterproof.app.generated.resources.Res
import dev.counterproof.app.generated.resources.foundry_variant_hide_source
import dev.counterproof.app.generated.resources.foundry_variant_lane
import dev.counterproof.app.generated.resources.foundry_variant_show_source
import dev.counterproof.app.presentation.components.common.MonoText
import dev.counterproof.app.presentation.theme.BenchTokens
import dev.counterproof.app.presentation.theme.LaneColors
import dev.counterproof.app.presentation.theme.MonoType
import org.jetbrains.compose.resources.stringResource

/** Test tags of Foundry variant cards (shared by the Foundry and agent run screens). */
object FoundryVariantTags {
    fun variant(lane: Int): String = "foundry_variant_$lane"

    fun toggle(lane: Int): String = "foundry_variant_toggle_$lane"
}

/**
 * One Foundry variant: its lane, label and rationale, and its Kite source when [expanded] (the toggle row calls
 * [onToggle]). Semantics: "Variant <label>", state "Lane n · source shown|hidden".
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
    val shape = RoundedCornerShape(10.dp)
    val laneText = stringResource(Res.string.foundry_variant_lane, lane)
    val toggleText = stringResource(if (expanded) Res.string.foundry_variant_hide_source else Res.string.foundry_variant_show_source)
    Column(
        modifier
            .fillMaxWidth()
            .border(1.dp, LaneColors.of(lane).copy(alpha = 0.6f), shape)
            .background(BenchTokens.SurfaceRaised, shape)
            .semantics {
                contentDescription = "Variant $label"
                stateDescription = "$laneText · " + if (expanded) "source shown" else "source hidden"
            }
            .testTag(FoundryVariantTags.variant(lane))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MonoText(laneText, style = MonoType.caption.copy(color = LaneColors.of(lane)), maxLines = 1)
            Text(label, style = MonoType.value.copy(color = BenchTokens.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (rationale.isNotBlank()) MonoText(rationale, style = MonoType.caption)
        MonoText(
            toggleText,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = BenchTokens.MinTouch)
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClick = onToggle)
                .testTag(FoundryVariantTags.toggle(lane))
                .padding(vertical = 12.dp),
            style = MonoType.caption.copy(color = LaneColors.of(0)),
            maxLines = 1,
        )
        if (expanded) {
            MonoText(
                source.trimEnd(),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BenchTokens.Surface, RoundedCornerShape(6.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(8.dp),
                style = MonoType.caption.copy(color = BenchTokens.TextPrimary),
            )
        }
    }
}
