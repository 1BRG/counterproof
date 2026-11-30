package dev.counterproof.app.presentation

import dev.counterproof.app.presentation.components.common.DesktopShortcut
import dev.counterproof.app.presentation.components.common.DesktopShortcuts
import dev.counterproof.app.presentation.components.guide.TourKind
import dev.counterproof.app.presentation.components.guide.TourScript
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Platform-native Desktop shortcut labels: `⌘` glyphs on macOS, `Ctrl+` words on Windows and Linux. */
class DesktopShortcutsTest {
    @Test
    fun `windows and linux spell the modifier out`() {
        val pc = DesktopShortcut.entries.associateWith { DesktopShortcuts.label(it, mac = false) }
        assertEquals("Ctrl+↵", pc[DesktopShortcut.Run])
        assertEquals("Ctrl+K", pc[DesktopShortcut.QuickActions])
        assertEquals("Ctrl+J", pc[DesktopShortcut.ToggleTrace])
        assertEquals("Ctrl+Z", pc[DesktopShortcut.Undo])
        assertEquals("Ctrl+Shift+Z", pc[DesktopShortcut.Redo])
        assertEquals("Ctrl+O", pc[DesktopShortcut.ImportProof])
        assertEquals("Shift", pc[DesktopShortcut.Shift])
        assertTrue(pc.values.none { it.any { c -> c in "⌘⇧⌥" } }, "no macOS glyph leaks onto Windows or Linux")
    }

    @Test
    fun `macos uses the command glyphs`() {
        val mac = DesktopShortcut.entries.associateWith { DesktopShortcuts.label(it, mac = true) }
        assertEquals("⌘↵", mac[DesktopShortcut.Run])
        assertEquals("⌘K", mac[DesktopShortcut.QuickActions])
        assertEquals("⌘J", mac[DesktopShortcut.ToggleTrace])
        assertEquals("⌘Z", mac[DesktopShortcut.Undo])
        assertEquals("⇧⌘Z", mac[DesktopShortcut.Redo])
        assertEquals("⌘O", mac[DesktopShortcut.ImportProof])
        assertEquals("⇧", mac[DesktopShortcut.Shift])
        assertTrue(mac.values.none { "Ctrl" in it }, "no Ctrl on a Mac")
    }

    @Test
    fun `tour hints that name a modified key carry it`() {
        assertEquals(
            listOf(null, null, null, DesktopShortcut.ToggleTrace, DesktopShortcut.QuickActions),
            TourScript.stepsFor(TourKind.Solve).map { it.desktopHintKey },
        )
        val steps = TourKind.entries.flatMap { TourScript.stepsFor(it) }
        assertTrue(steps.all { it.desktopHintKey == null || it.desktopHint != null }, "a key without a hint line never shows")
    }
}
