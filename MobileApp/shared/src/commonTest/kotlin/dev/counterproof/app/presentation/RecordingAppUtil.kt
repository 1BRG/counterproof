package dev.counterproof.app.presentation

import dev.counterproof.app.util.AppUtil

/** Records [shareText] calls (the share sheet on Android, the clipboard on desktop). */
class RecordingAppUtil : AppUtil {
    val shared = mutableListOf<Pair<String, String>>()
    override fun getAppName() = "Counterproof"
    override fun shareApp() = Unit
    override fun openFeedbackMail() = Unit
    override fun getAppVersionInfo() = "1.0.0"
    override fun shareText(title: String, text: String) {
        shared += title to text
    }
}
