package dev.counterproof.app.util

// Leave one core for the UI thread; desktops are uncapped.
internal actual fun platformEngineParallelism(): Int = (Runtime.getRuntime().availableProcessors() - 1).coerceAtLeast(1)
