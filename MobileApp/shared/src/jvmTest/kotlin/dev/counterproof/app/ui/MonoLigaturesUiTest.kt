package dev.counterproof.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.sp
import dev.counterproof.app.presentation.theme.CounterproofFonts
import dev.counterproof.app.presentation.theme.CounterproofPreviewTheme
import dev.counterproof.app.presentation.theme.CounterproofTypography
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * JetBrains Mono must show `>=`, `==` and `!=` as the exact ASCII in every code style. Skia (Desktop) ignores the quoted
 * CSS form `"calt" 0`, so this renders the operators with [CounterproofFonts.NO_LIGATURES], with the font's defaults
 * (ligatures on) and with the quoted form, and checks the token's glyphs really differ from the ligated ones.
 */
@OptIn(ExperimentalTestApi::class)
class MonoLigaturesUiTest {
    @Test
    fun `code styles turn JetBrains Mono ligatures off on Skia`() = runComposeUiTest {
        val sample = ">= == != ->"
        setContent {
            CounterproofPreviewTheme {
                Column(Modifier.background(Color.Black)) {
                    val base = CounterproofTypography.codeBodyDesktop.copy(fontSize = 24.sp)
                    Text(sample, style = base, color = Color.White, modifier = Modifier.testTag("token"))
                    Text(sample, style = base.copy(fontFeatureSettings = null), color = Color.White, modifier = Modifier.testTag("default"))
                    Text(sample, style = base.copy(fontFeatureSettings = "\"calt\" 0, \"liga\" 0"), color = Color.White, modifier = Modifier.testTag("quoted"))
                }
            }
        }
        fun pixels(tag: String): List<Int> {
            val map = onNodeWithTag(tag).captureToImage().toPixelMap()
            return List(map.width * map.height) { i -> map[i % map.width, i / map.width].hashCode() }
        }
        val token = pixels("token")
        val default = pixels("default")
        assertFalse(token == default, "NO_LIGATURES must change the glyphs: the default draws ≥, ═ and ≠ ligatures")
        // The quoted CSS form is what Skia silently ignores: it renders exactly like the default.
        assertTrue(pixels("quoted") == default, "Skia still ignores the quoted form; keep NO_LIGATURES unquoted")
    }
}
