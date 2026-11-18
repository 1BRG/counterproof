package dev.counterproof.app.fixtures

/**
 * Reads a bundled Compose resource by its path under `composeResources/` (for example `files/corpus/index.json`).
 * JVM tests go through `Res.readBytes`, which also proves the file is packaged; Android host tests run without an
 * instrumentation context, so they read the same file from the module's source tree.
 */
expect suspend fun readBundledBytes(path: String): ByteArray
