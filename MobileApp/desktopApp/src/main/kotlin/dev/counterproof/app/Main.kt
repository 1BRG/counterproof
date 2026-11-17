package dev.counterproof.app

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import dev.counterproof.app.root.App
import dev.counterproof.app.root.AppInitializer

fun main() {
    System.setProperty("java.util.logging.SimpleFormatter.format", $$"%5$s%6$s%n")

    application {
        AppInitializer.initialize {}
        Window(
            onCloseRequest = ::exitApplication,
            title = "Counterproof",
        ) {
            App()
        }
    }
}
