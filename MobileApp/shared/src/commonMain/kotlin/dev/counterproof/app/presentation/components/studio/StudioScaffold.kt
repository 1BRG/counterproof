package dev.counterproof.app.presentation.components.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.counterproof.app.designsystem.generated.resources.UiRes
import dev.counterproof.app.designsystem.generated.resources.ic_back
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.presentation.components.guide.GuidePage
import dev.counterproof.app.presentation.components.guide.PageGuideButton
import dev.counterproof.app.presentation.navigation.AppWindowClass
import dev.counterproof.app.presentation.theme.CounterproofTokens
import dev.counterproof.app.presentation.theme.CounterproofTypography
import org.jetbrains.compose.resources.painterResource

/**
 * The North Star chrome of a pushed screen (Compare & Vote, Export Tests, Stress Test, Version History): the warm
 * charcoal canvas inside the safe-drawing insets, a [StudioTopBar] and the [content] below it. A non-null [guidePage]
 * ends the bar's [trailing] actions with that page's `?` ([PageGuideButton]); the title still ellipsizes first.
 */
@Composable
fun StudioPushedScaffold(
    title: String,
    onBack: () -> Unit,
    backLabel: String,
    windowClass: AppWindowClass,
    modifier: Modifier = Modifier,
    badge: String? = null,
    guidePage: GuidePage? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxSize()
            .background(CounterproofColors.bgCanvas)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        StudioTopBar(
            title = title,
            onBack = onBack,
            backLabel = backLabel,
            compact = windowClass == AppWindowClass.Compact,
            badge = badge,
            trailing = {
                trailing()
                if (guidePage != null) PageGuideButton(guidePage)
            },
        )
        content()
    }
}

/**
 * `←` · serif title · optional tonal [badge] · [trailing] actions. Compact uses the phone title size on a 52 dp bar;
 * wider layouts the desktop title over a 1 dp `borderDivider`.
 */
@Composable
fun StudioTopBar(
    title: String,
    onBack: (() -> Unit)?,
    backLabel: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    badge: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(if (compact) 52.dp else 56.dp)
            .then(if (compact) Modifier else Modifier.dividerBottom())
            .padding(start = if (compact) 4.dp else 16.dp, end = if (compact) 12.dp else 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
    ) {
        if (onBack != null) StudioBackButton(backLabel, onBack)
        Text(
            title,
            style = if (compact) CounterproofTypography.titlePhone else CounterproofTypography.titleDesktop,
            color = CounterproofColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (badge != null) MetaPill(badge)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/** The 44 dp borderless `←` of every pushed screen. */
@Composable
fun StudioBackButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(UiRes.drawable.ic_back), contentDescription = null, tint = CounterproofColors.textPrimary, modifier = Modifier.size(20.dp))
    }
}

/** A small-caps section label in `textMuted` (only ever on `bgCanvas`, `bgSurface` or `bgRail`). */
@Composable
fun Overline(text: String, modifier: Modifier = Modifier, color: Color = CounterproofColors.textMuted) {
    Text(text.uppercase(), style = CounterproofTypography.microOverline, color = color, maxLines = 1, modifier = modifier)
}

/**
 * Tier 1 of the control system: a read-only status or metadata badge (`Difficulty 1350`, `Par 8 tries`, `Solved`).
 * A tight 6 dp rounded rectangle with a tight medium caption, so it never reads as a clickable pill. [fill] defaults
 * to `bgElevated` with `textSecondary` ink, which keeps AA contrast. [dot] adds a leading status dot.
 */
@Composable
fun MetaPill(
    text: String,
    modifier: Modifier = Modifier,
    fill: Color = CounterproofColors.bgElevated,
    ink: Color = CounterproofColors.textSecondary,
    dot: Color? = null,
    height: Dp = 24.dp,
) {
    Row(
        modifier.height(height).clip(MetaBadgeShape).background(fill).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            StatusDot(dot, size = 6.dp)
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text,
            style = CounterproofTypography.uiCaption.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.02.em),
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The tier-1 badge shape: a tight 6 dp rounded rectangle (tier 2 toggles are 10 dp, tier 3 actions full pills). */
val MetaBadgeShape = RoundedCornerShape(6.dp)

/** A 7 dp solid status dot. */
@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 7.dp) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

/**
 * A matte card with an optional cleanly inset 3 dp rounded [accent] bar on its left edge (the [SpecCard] pattern).
 * A 1 dp [border] hairline (`borderSubtle` by default; pass a mode tint for hero cards, or `null`) separates it from
 * the canvas. [wash] paints a soft radial tint from the top-left corner (a hero card's ~10% mode wash) clipped inside
 * the card. No shadow: [fill] carries the elevation.
 */
@Composable
fun AccentCard(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    fill: Color = CounterproofColors.bgSurface,
    radius: Dp = 16.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    border: Color? = CounterproofColors.borderSubtle,
    wash: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .then(if (wash != null) Modifier.cornerWash(wash) else Modifier)
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .height(IntrinsicSize.Min),
    ) {
        if (accent != null) {
            Box(
                Modifier
                    .padding(start = CounterproofTokens.SpecAccentInset, top = 14.dp, bottom = 14.dp)
                    .width(CounterproofTokens.SpecAccentWidth)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(accent),
            )
        }
        Column(Modifier.weight(1f).padding(contentPadding), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

/** A soft radial [color] → transparent wash from the top-left corner, drawn behind the content (zero-alloc per frame). */
fun Modifier.cornerWash(color: Color): Modifier = drawWithCache {
    val brush = Brush.radialGradient(
        colors = listOf(color, Color.Transparent),
        center = Offset.Zero,
        radius = maxOf(size.width * 0.75f, 1f),
    )
    onDrawBehind { drawRect(brush) }
}

/** A soft vertical [color] → transparent wash over the top [depth] of the element (a header's mode tint). */
fun Modifier.topWash(color: Color, depth: Dp = 96.dp): Modifier = drawWithCache {
    val brush = Brush.verticalGradient(colors = listOf(color, Color.Transparent), startY = 0f, endY = depth.toPx())
    onDrawBehind { drawRect(brush) }
}

/** A 1 dp `borderDivider` along the bottom edge (header splits). */
fun Modifier.dividerBottom(): Modifier = drawBehind {
    val y = size.height - 0.5.dp.toPx()
    drawLine(CounterproofColors.borderDivider, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
}

/** A 1 dp `borderDivider` along the top edge (section splits). */
fun Modifier.dividerTop(): Modifier = drawBehind {
    drawLine(CounterproofColors.borderDivider, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
}

/** A vertical 1 dp `borderDivider` between two columns. */
@Composable
fun ColumnDivider(modifier: Modifier = Modifier) {
    Box(modifier.width(CounterproofTokens.DividerWidth).fillMaxHeight().background(CounterproofColors.borderDivider))
}

@Preview
@Composable
private fun StudioScaffoldPreview() {
    StudioPreviewSurface {
        StudioTopBar(title = "Merge intervals", onBack = {}, backLabel = "Back", badge = "Compare & Vote")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetaPill("Difficulty 1350")
            MetaPill("Running", dot = CounterproofColors.solved)
        }
        AccentCard(accent = CounterproofColors.solved) {
            Overline("Verdict")
            Text("Exceeded budget at n = 128", style = CounterproofTypography.titleCard)
        }
    }
}
