package dev.counterproof.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.data.repository.CaseRepository
import dev.counterproof.app.root.App
import dev.counterproof.app.root.AppGlobalUiState
import dev.counterproof.app.root.AppInitializer
import dev.counterproof.app.util.IncomingCapsuleBus
import dev.counterproof.app.util.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import org.koin.mp.KoinPlatform
import java.awt.Dimension
import java.awt.FileDialog
import java.io.File
import java.io.IOException

private const val APP_TITLE = "Counterproof"
private const val APP_ICON_RESOURCE = "counterproof_icon.png"

/** A capsule file is small; anything larger is refused unread. */
private const val MAX_CAPSULE_BYTES = 512L * 1024

fun main() {
    System.setProperty("java.util.logging.SimpleFormatter.format", $$"%5$s%6$s%n")

    // Once, outside composition: startKoin is not idempotent, and the window title recomposes this application.
    AppInitializer.initialize {}

    val appIcon = loadAppIcon()

    application {
        // Blueprint Section 1.3: default 1440 by 900, minimum 1024 by 700, the title shows the open case.
        // Frameless (no white native title bar, no white Swing menu bar): the dark 34 dp DesktopChrome replaces both.
        // Opens maximized to the monitor's work area; restoring gives the 1440 × 900 frame (never below 1024 × 700);
        // F11 or the title bar button toggles edge-to-edge fullscreen.
        val windowState = rememberWindowState(placement = WindowPlacement.Maximized, size = DpSize(1440.dp, 900.dp))
        val controller = remember(windowState) { DesktopWindowController(windowState) }
        val title by remember { windowTitle() }.collectAsState(APP_TITLE)
        Window(
            onCloseRequest = ::exitApplication,
            title = title,
            state = windowState,
            icon = appIcon,
            undecorated = true,
            onPreviewKeyEvent = { event ->
                val isF11 = event.key == Key.F11
                if (isF11 && event.type == KeyEventType.KeyDown) controller.toggleFullscreen()
                isF11
            },
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(1024, 700)
                controller.attach(window)
            }
            val scope = rememberCoroutineScope()
            val fileActions = remember { listOf(FileMenuAction("Import capsule…") { importCapsule(scope) }) }
            DesktopChrome(controller = controller, title = title, fileActions = fileActions, onClose = ::exitApplication) {
                App(showLaunchAnimation = true, enableSound = true)
            }
        }
    }
}

/**
 * The Obsidian & Gold · Mismatch Slice window and taskbar icon (512 px, rendered from the Figma master with the mark
 * centred on the tile). Null, so
 * the platform default shows, if the resource is missing or unreadable.
 */
private fun loadAppIcon(): Painter? = try {
    Thread.currentThread().contextClassLoader?.getResourceAsStream(APP_ICON_RESOURCE)
        ?.use { BitmapPainter(Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()) }
} catch (e: IOException) {
    null
} catch (e: IllegalArgumentException) {
    null
}

/** "Counterproof — <case title>" while a case is open on the Bench, "Counterproof" otherwise. */
@OptIn(ExperimentalCoroutinesApi::class)
private fun windowTitle(): Flow<String> {
    val koin = KoinPlatform.getKoin()
    val holder = koin.get<BenchSessionHolder>()
    val cases = koin.get<CaseRepository>()
    return holder.openCaseId
        .flatMapLatest { id -> if (id == null) flowOf(null) else cases.observeCase(id) }
        .map { case -> case?.title?.let { "$APP_TITLE — $it" } ?: APP_TITLE }
}

/** File → Import capsule…: a `.cproof` file read as UTF-8 (at most 512 KB) goes to the shared [IncomingCapsuleBus]. */
private fun FrameWindowScope.importCapsule(scope: CoroutineScope) {
    val dialog = FileDialog(window, "Import capsule", FileDialog.LOAD).apply {
        file = "*.cproof" // the Windows dialog's filter; FilenameFilter covers macOS and Linux
        setFilenameFilter { _, name -> name.endsWith(".cproof", ignoreCase = true) || name.endsWith(".txt", ignoreCase = true) }
        isVisible = true // modal: returns once a file is chosen or the dialog is cancelled
    }
    val name = dialog.file ?: return
    val file = File(dialog.directory, name)
    scope.launch {
        val text = withContext(Dispatchers.IO) { readCapsuleFile(file) }
        text.fold(
            onSuccess = { IncomingCapsuleBus.offer(it) },
            onFailure = { AppGlobalUiState.showUiMessage(UiMessage.Message(it.message ?: "Could not read ${file.name}.")) },
        )
    }
}

private fun readCapsuleFile(file: File): Result<String> = try {
    when {
        !file.isFile -> Result.failure(IOException("${file.name} is not a file."))
        file.length() > MAX_CAPSULE_BYTES -> Result.failure(IOException("${file.name} is larger than 512 KB, so it is not a capsule."))
        else -> Result.success(file.readText(Charsets.UTF_8))
    }
} catch (e: IOException) {
    Result.failure(IOException("Could not read ${file.name}: ${e.message}", e))
} catch (e: SecurityException) {
    Result.failure(IOException("No permission to read ${file.name}.", e))
}
