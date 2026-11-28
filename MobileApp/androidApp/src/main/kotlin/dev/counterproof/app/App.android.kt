package dev.counterproof.app

import android.app.Application
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import dev.counterproof.app.root.App
import dev.counterproof.app.root.AppInitializer
import dev.counterproof.app.util.IncomingCapsuleBus
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.init
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidContext
import java.io.ByteArrayOutputStream
import java.io.IOException

class AndroidApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppInitializer.initialize {
            androidContext(this@AndroidApp)
        }
    }
}

/**
 * The single activity (`singleTop`). Proof capsules arrive through two intent filters (blueprint Section 2.2): a
 * shared text (`ACTION_SEND`, `text/plain`, or a shared `.cproof` stream) and an opened `.cproof` file (`ACTION_VIEW`).
 * Both are read here, off the main thread, and handed to the shared [IncomingCapsuleBus], which verifies and shows them.
 */
class AppActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Must be called before super.onCreate(); shows the system splash (Theme.App.Starting).
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(showLaunchAnimation = true, enableSound = true) }
        FileKit.init(this)
        // A recreated activity (rotation, process restore) must not import the launch intent's capsule again.
        if (savedInstanceState == null) forwardCapsule(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        forwardCapsule(intent)
    }

    private fun forwardCapsule(intent: Intent?) {
        if (intent == null) return
        val resolver = contentResolver
        lifecycleScope.launch {
            val raw = withContext(Dispatchers.IO) { CapsuleIntents.read(intent, resolver) }
            if (!raw.isNullOrBlank()) IncomingCapsuleBus.offer(raw)
        }
    }
}

/** Extracts capsule text from a share or view intent. Never throws; null when there is nothing usable. */
internal object CapsuleIntents {
    /** A capsule file is small; anything larger is refused unread. */
    const val MAX_BYTES: Int = 512 * 1024

    private const val TAG = "CapsuleIntents"

    fun read(intent: Intent, resolver: ContentResolver): String? = when (intent.action) {
        Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.length <= MAX_BYTES }
            ?: streamOf(intent)?.let { readCapped(resolver, it) }

        Intent.ACTION_VIEW -> intent.data?.let { readCapped(resolver, it) }

        else -> null
    }

    private fun streamOf(intent: Intent): Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    } else {
        @Suppress("DEPRECATION")
        intent.getParcelableExtra(Intent.EXTRA_STREAM)
    }

    /** Reads [uri] as UTF-8, or null when it cannot be opened or is larger than [MAX_BYTES]. */
    fun readCapped(resolver: ContentResolver, uri: Uri): String? = try {
        resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                total += n
                if (total > MAX_BYTES) return null
                out.write(chunk, 0, n)
            }
            out.toByteArray().toString(Charsets.UTF_8)
        }
    } catch (e: IOException) {
        Log.w(TAG, "Could not read an incoming capsule", e)
        null
    } catch (e: SecurityException) {
        Log.w(TAG, "No permission to read an incoming capsule", e)
        null
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "Unreadable capsule URI", e)
        null
    }
}

@Preview
@Composable
fun AppPreview() {
    App()
}
