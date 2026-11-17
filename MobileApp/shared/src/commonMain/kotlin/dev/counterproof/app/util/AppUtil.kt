package dev.counterproof.app.util

// Platform-specific app utilities (name, version, share sheet, feedback email). actual per target.
interface AppUtil {
    fun getAppName(): String
    fun shareApp()
    fun openFeedbackMail()
    fun getAppVersionInfo(): String

    /**
     * Shares [text] (e.g. a proof-capsule token). Android opens the system share chooser titled
     * [title]; desktop copies [text] to the system clipboard, so the caller should show "Copied".
     */
    fun shareText(title: String, text: String)
}
