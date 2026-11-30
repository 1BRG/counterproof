package dev.counterproof.app.presentation

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import dev.counterproof.app.presentation.components.agent.AgentProseCodeStyle
import dev.counterproof.app.presentation.components.agent.formatAgentProse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The dependency-free Markdown subset of agent prose: inline code, bold, heading prefixes and literal fallbacks. */
class AgentProseTest {
    private val strong = SpanStyle(fontWeight = FontWeight.SemiBold)

    /** Each styled range as (covered text, style). */
    private fun AnnotatedString.styled(): List<Pair<String, SpanStyle>> = spanStyles.map { text.substring(it.start, it.end) to it.item }

    @Test
    fun `paired backticks become monospace code spans kept verbatim`() {
        val out = formatAgentProse("Compare `a[i] >= a[i - 1]` with `prev`.")

        assertEquals("Compare a[i] >= a[i - 1] with prev.", out.text)
        assertEquals(listOf("a[i] >= a[i - 1]" to AgentProseCodeStyle, "prev" to AgentProseCodeStyle), out.styled())
    }

    @Test
    fun `bold spans are semibold and may hold code`() {
        val out = formatAgentProse("**Root cause:** the loop uses **`<=`** here")

        assertEquals("Root cause: the loop uses <= here", out.text)
        assertEquals(listOf("Root cause:" to strong, "<=" to strong, "<=" to AgentProseCodeStyle), out.styled())
    }

    @Test
    fun `heading prefixes are stripped and the line is semibold`() {
        val out = formatAgentProse("### Root Cause Analysis\nThe guard is off by one.\n## Fix")

        assertEquals("Root Cause Analysis\nThe guard is off by one.\nFix", out.text)
        assertEquals(listOf("Root Cause Analysis" to strong, "Fix" to strong), out.styled())
    }

    @Test
    fun `unmatched delimiters fall back to literal text`() {
        assertEquals("a `b c", formatAgentProse("a `b c").text)
        assertTrue(formatAgentProse("a `b c").spanStyles.isEmpty())
        assertEquals("x ** y", formatAgentProse("x ** y").text)
        assertEquals("``", formatAgentProse("``").text)
        // A backtick opened on one line is not closed by one on the next.
        val split = formatAgentProse("open `here\nthere` closed")
        assertEquals("open `here\nthere` closed", split.text)
        assertTrue(split.spanStyles.isEmpty())
    }

    @Test
    fun `plain runs still lose LaTeX while code keeps it`() {
        val out = formatAgentProse("so \$i \\le n\$ but `\$x\$` stays")

        assertEquals("so i ≤ n but \$x\$ stays", out.text)
    }

    @Test
    fun `empty input is empty`() {
        assertEquals("", formatAgentProse("").text)
        assertEquals("", formatAgentProse("   \n ").text)
        assertTrue(formatAgentProse("").spanStyles.isEmpty())
    }
}
