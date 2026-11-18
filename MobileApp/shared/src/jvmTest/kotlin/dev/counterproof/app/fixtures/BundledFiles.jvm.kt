package dev.counterproof.app.fixtures

import dev.counterproof.app.generated.resources.Res

actual suspend fun readBundledBytes(path: String): ByteArray = Res.readBytes(path)
