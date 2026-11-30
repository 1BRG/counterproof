package dev.counterproof.app.presentation.components.common

import dev.counterproof.app.util.isMacOs

/** The modified Desktop shortcuts whose key labels the UI prints. [BenchKeyMap] accepts Ctrl and Cmd alike. */
enum class DesktopShortcut {
    /** Run the probe: Ctrl / Cmd + Enter. */
    Run,

    /** The quick-actions menu: Ctrl / Cmd + K. */
    QuickActions,

    /** Show or hide the Desktop Trace drawer: Ctrl / Cmd + J. */
    ToggleTrace,

    /** Ctrl / Cmd + Z. */
    Undo,

    /** Shift + Ctrl / Cmd + Z. */
    Redo,

    /** Import a proof card: Ctrl / Cmd + O. */
    ImportProof,

    /** The bare Shift modifier (Shift + arrow steps 10 on the replay timeline). */
    Shift,
}

/**
 * Platform-native key labels: macOS glyphs (`⌘K`, `⇧⌘Z`) on a Mac, `Ctrl+K` / `Ctrl+Shift+Z` on Windows and Linux.
 * Labels are Desktop's only: callers show them behind a Desktop check, so Android (tablets included) never prints one.
 */
object DesktopShortcuts {
    /** [shortcut]'s label for this machine, or for a Mac when [mac] is true. */
    fun label(shortcut: DesktopShortcut, mac: Boolean = isMacOs): String = if (mac) macLabel(shortcut) else pcLabel(shortcut)

    private fun macLabel(shortcut: DesktopShortcut): String = when (shortcut) {
        DesktopShortcut.Run -> "⌘↵"
        DesktopShortcut.QuickActions -> "⌘K"
        DesktopShortcut.ToggleTrace -> "⌘J"
        DesktopShortcut.Undo -> "⌘Z"
        DesktopShortcut.Redo -> "⇧⌘Z"
        DesktopShortcut.ImportProof -> "⌘O"
        DesktopShortcut.Shift -> "⇧"
    }

    private fun pcLabel(shortcut: DesktopShortcut): String = when (shortcut) {
        DesktopShortcut.Run -> "Ctrl+↵"
        DesktopShortcut.QuickActions -> "Ctrl+K"
        DesktopShortcut.ToggleTrace -> "Ctrl+J"
        DesktopShortcut.Undo -> "Ctrl+Z"
        DesktopShortcut.Redo -> "Ctrl+Shift+Z"
        DesktopShortcut.ImportProof -> "Ctrl+O"
        DesktopShortcut.Shift -> "Shift"
    }
}
