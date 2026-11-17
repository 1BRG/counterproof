package dev.counterproof.app.util

// Leave one core for the UI thread; cap at 4 to bound heat and battery drain on phones.
internal actual fun platformEngineParallelism(): Int = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4)
