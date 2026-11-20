package dev.counterproof.app.presentation.components.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import dev.counterproof.app.designsystem.components.ScreenWithToolbar
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.presentation.theme.MonoType

/** A titled screen with a centred heading, description and optional mono status line; used by not-yet-built places. */
@Composable
fun PlaceholderPane(
    title: String,
    heading: String,
    description: String,
    modifier: Modifier = Modifier,
    status: String? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    ScreenWithToolbar(modifier = modifier, title = title) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = AppTheme.spacing.outerSpacing),
            verticalArrangement = Arrangement.spacedBy(AppTheme.spacing.groupedVerticalElementSpacing, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = heading, style = AppTheme.typography.h5, color = AppTheme.colors.text.primary, textAlign = TextAlign.Center)
            Text(text = description, style = AppTheme.typography.bodyMedium, color = AppTheme.colors.text.secondary, textAlign = TextAlign.Center)
            if (status != null) Text(text = status, style = MonoType.value)
            actions?.invoke()
        }
    }
}
