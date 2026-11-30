package dev.counterproof.app.presentation.components.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography

/**
 * The one warm-white CTA: the next step in the progressive morph (`Run` → `Shrink` → `Save Proof`). Full pill, no
 * border, no shadow. [shortcut] (`⌘↵`) sits right-aligned in a quieter ink. Use at most one per screen.
 */
@Composable
fun PrimaryPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shortcut: String? = null,
    height: Dp = 44.dp,
) {
    val fill = if (enabled) CounterproofColors.ctaPrimaryFill else CounterproofColors.bgElevated
    val ink = if (enabled) CounterproofColors.ctaPrimaryInk else CounterproofColors.textSecondary
    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 72.dp)
            .height(height)
            .clip(CircleShape)
            .background(fill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { primaryCta = true }
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(text = text, style = CounterproofTypography.uiLabel, color = ink, maxLines = 1)
        if (shortcut != null) {
            Spacer(Modifier.width(10.dp))
            Text(text = shortcut, style = CounterproofTypography.uiCaption, color = ink.copy(alpha = 0.6f), maxLines = 1)
        }
    }
}

/**
 * Tier 3 secondary action: a full pill with `bgElevated` fill, primary text and a crisp 1 dp `borderSubtle` hairline
 * so it stands off `bgSurface` cards. [selected] lifts it to `bgHover`; [selectionRing] swaps the hairline for the
 * 2 dp solid `buggyAccent` ring of a keyboard- or mode-selected state.
 */
@Composable
fun TonalPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    selectionRing: Boolean = false,
    leadingIcon: Painter? = null,
    height: Dp = 44.dp,
    horizontalPadding: Dp = if (text.isEmpty()) 12.dp else 18.dp,
) {
    Row(
        modifier = modifier
            .height(height)
            .clip(CircleShape)
            .background(if (selected) CounterproofColors.bgHover else CounterproofColors.bgElevated)
            .border(
                if (selectionRing) CounterproofTokens.SelectionRing else 1.dp,
                if (selectionRing) CounterproofColors.buggyAccent else CounterproofColors.borderSubtle,
                CircleShape,
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            Icon(painter = leadingIcon, contentDescription = null, tint = CounterproofColors.textPrimary, modifier = Modifier.size(18.dp))
            if (text.isNotEmpty()) Spacer(Modifier.width(8.dp))
        }
        if (text.isNotEmpty()) {
            Text(
                text = text,
                style = CounterproofTypography.uiBody,
                color = if (enabled) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Preview
@Composable
private fun PillButtonsPreview() {
    StudioPreviewSurface {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryPillButton(text = "Run", onClick = {})
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TonalPillButton(text = "Trace", onClick = {})
                PrimaryPillButton(text = "Shrink", onClick = {})
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TonalPillButton(text = "Results", onClick = {})
                PrimaryPillButton(text = "Save Proof", onClick = {}, shortcut = "⌘↵")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TonalPillButton(text = "Tries · 2", onClick = {}, selected = true)
                TonalPillButton(text = "Selected", onClick = {}, selected = true, selectionRing = true)
                PrimaryPillButton(text = "Run", onClick = {}, enabled = false)
            }
        }
    }
}

/**
 * Marks a [PrimaryPillButton] in the semantics tree, so headless tests can assert a viewport holds exactly one
 * warm-white CTA (`onAllNodes(SemanticsMatcher.keyIsDefined(PrimaryCtaKey))`).
 */
val PrimaryCtaKey = SemanticsPropertyKey<Boolean>("PrimaryCta")

/** See [PrimaryCtaKey]. */
var SemanticsPropertyReceiver.primaryCta by PrimaryCtaKey
