package dev.counterproof.app.fixtures

import java.io.File

/** Host tests run with the `shared` module as working directory and no Android context for `Res`. */
actual suspend fun readBundledBytes(path: String): ByteArray {
    val file = File("src/commonMain/composeResources", path)
    check(file.isFile) { "Bundled file not found: ${file.absolutePath}" }
    return file.readBytes()
}
