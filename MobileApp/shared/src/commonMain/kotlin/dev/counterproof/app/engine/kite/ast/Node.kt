package dev.counterproof.app.engine.kite.ast

import kotlinx.serialization.Serializable

/**
 * Every AST node. [id] is assigned by the parser in pre-order (0, 1, 2, ... across the whole program) and is
 * the key of every side table (expression types, bindings, atoms).
 */
@Serializable
sealed interface Node {
    val id: Int
    val span: SourceSpan
}
