package dev.counterproof.app.engine.kite.sema

import dev.counterproof.app.engine.kite.ast.SourceSpan
import kotlinx.serialization.Serializable

/** A compile-time error located at [span]. Every stage of the Kite front end reports problems this way. */
@Serializable
data class Diagnostic(val span: SourceSpan, val message: String)
