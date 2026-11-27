package dev.counterproof.app.presentation.components.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.CounterproofColors
import dev.counterproof.app.presentation.theme.CounterproofTypography

/**
 * The North Star text field: a borderless filled field (`bgElevated` on a card, [fill] to override; `errorTint` when
 * [isError]) with a warm-white cursor, an optional [label] overline above it and a [placeholder] in `textSecondary`
 * (AA on the elevated fill). [mono] switches to JetBrains Mono with ligatures off. [fieldModifier] reaches the
 * editable node itself (test tags, `Modifier.textEntry()`); [modifier] the whole column.
 */
@Composable
fun StudioTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    mono: Boolean = false,
    enabled: Boolean = true,
    isError: Boolean = false,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minHeight: Dp = 44.dp,
    fill: Color = CounterproofColors.bgElevated,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val style = (if (mono) CounterproofTypography.codeBodyDesktop else CounterproofTypography.uiBody).copy(
        color = if (enabled) CounterproofColors.textPrimary else CounterproofColors.textSecondary,
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label != null) Overline(label)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = fieldModifier.fillMaxWidth(),
            enabled = enabled,
            textStyle = style,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            cursorBrush = SolidColor(CounterproofColors.textPrimary),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            decorationBox = { inner ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = minHeight)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isError) CounterproofColors.errorTint else fill)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(placeholder, style = style.copy(color = CounterproofColors.textSecondary), maxLines = maxLines)
                    }
                    inner()
                }
            },
        )
    }
}

@Preview
@Composable
private fun StudioTextFieldPreview() {
    StudioPreviewSurface {
        StudioTextField(value = "", onValueChange = {}, label = "Proof card token", placeholder = "cp1.…", mono = true)
        StudioTextField(value = "Merge intervals", onValueChange = {}, label = "Title")
        StudioTextField(value = "cp1.bad", onValueChange = {}, isError = true, mono = true)
    }
}
