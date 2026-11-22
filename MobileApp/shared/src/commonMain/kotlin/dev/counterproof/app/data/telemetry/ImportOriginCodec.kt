package dev.counterproof.app.data.telemetry

/**
 * Where an imported telemetry row came from: the export [fileName] it was read from, the row's `seq` on its source
 * device ([sourceSeq]) and that device's [platform] (`android`, `desktop-jvm`). Both are null for a legacy value that
 * holds only a file name.
 */
data class ImportOrigin(val fileName: String, val sourceSeq: Long? = null, val platform: String? = null)

/**
 * Packs an [ImportOrigin] into the `telemetry_events.importedFrom` column without touching the Room schema
 * (`version` 1): `<fileName>␟<sourceSeq>␟<platform>`, joined by the ASCII unit separator (U+001F), which no file name or
 * platform name contains. A value without separators decodes as a plain file name, so the column stays readable and
 * any non-null value still marks the row as imported (never exported, never pending).
 *
 * The importer needs the source `seq` to deduplicate on `(participant, seq)` (the local `seq` is auto-generated) and the
 * source platform for the thesis `sessions.csv`; the payload JSON stays exactly as exported.
 */
object ImportOriginCodec {
    const val SEPARATOR = '\u001F'

    /** The fallback file name for an input with a blank name. */
    const val UNNAMED = "import.jsonl"

    fun encode(origin: ImportOrigin): String = buildString {
        append(cleanFileName(origin.fileName))
        if (origin.sourceSeq != null) {
            append(SEPARATOR).append(origin.sourceSeq)
            append(SEPARATOR).append(clean(origin.platform.orEmpty()))
        }
    }

    /** Decodes [value]; null stays null (an own row). */
    fun decode(value: String?): ImportOrigin? {
        if (value == null) return null
        val parts = value.split(SEPARATOR)
        if (parts.size != 3) return ImportOrigin(value)
        val seq = parts[1].toLongOrNull() ?: return ImportOrigin(value)
        return ImportOrigin(parts[0], seq, parts[2].ifEmpty { null })
    }

    /** The bare file name of [name]: no directories, no control characters, never blank. */
    fun cleanFileName(name: String): String = clean(name.substringAfterLast('/').substringAfterLast('\\')).trim().ifEmpty { UNNAMED }

    private fun clean(text: String): String = text.filter { it >= ' ' }
}
