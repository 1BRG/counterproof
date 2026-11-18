package dev.counterproof.app.data.source.local.entity

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Helpers for the JSON and enum-name columns. Room stores structured fields as JSON strings written with
 * `kotlinx.serialization` (no type converters), and enums by name.
 */
internal object Columns {
    private val json = Json { ignoreUnknownKeys = true }
    private val stringList = ListSerializer(String.serializer())

    fun encodeStrings(values: List<String>): String = json.encodeToString(stringList, values)

    /** A malformed column decodes to an empty list rather than failing the whole query. */
    fun decodeStrings(text: String): List<String> = runCatching { json.decodeFromString(stringList, text) }.getOrDefault(emptyList())

    /** The enum constant named [name], or [default] for an unknown or missing name (a row written by a newer build). */
    inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E = if (name == null) default else enumValues<E>().firstOrNull { it.name == name } ?: default

    inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? = if (name == null) null else enumValues<E>().firstOrNull { it.name == name }
}
