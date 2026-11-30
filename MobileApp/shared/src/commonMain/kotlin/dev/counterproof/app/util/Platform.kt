package dev.counterproof.app.util

import kotlinx.coroutines.CoroutineDispatcher
import org.koin.core.module.Module

/** The platform the app is currently running on. Counterproof ships Android and JVM desktop only. */
sealed interface Platform {
    data object Android : Platform
    data object Desktop : Platform
}

expect fun getPlatform(): Platform

// Per-platform hooks resolved via expect/actual: the platform's Koin module, app-start side
// effects, environment flags, and the default background dispatcher.
internal expect val platformModule: Module
internal expect fun onApplicationStartPlatformSpecific()
internal expect val isAndroid: Boolean
internal expect val isDebug: Boolean

/** True on a macOS desktop (shortcut labels use ⌘ glyphs there, `Ctrl+` elsewhere); always false on Android. */
internal expect val isMacOs: Boolean

expect val defaultAsyncDispatcher: CoroutineDispatcher
