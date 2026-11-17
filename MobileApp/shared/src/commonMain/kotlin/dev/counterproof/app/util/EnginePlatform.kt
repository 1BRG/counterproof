package dev.counterproof.app.util

/** Worker count for fuzzing and size sweeps on this device. Always at least 1. */
internal expect fun platformEngineParallelism(): Int
