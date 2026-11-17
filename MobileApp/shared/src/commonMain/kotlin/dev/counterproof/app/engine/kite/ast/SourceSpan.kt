package dev.counterproof.app.engine.kite.ast

import kotlinx.serialization.Serializable

/**
 * A range of Kite source text.
 *
 * [line] and [column] are 1-based and point at the first character; [length] counts UTF-16 code units
 * from that character to the end of the range (it may run across line breaks for multi-line nodes).
 */
@Serializable
data class SourceSpan(val line: Int, val column: Int, val length: Int)
