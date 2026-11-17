package dev.counterproof.app.engine.kite.parse

import dev.counterproof.app.engine.kite.sema.Diagnostic

/** Thrown inside the parser at the first syntax error; [Parser] turns it into a [Diagnostic] result. */
class ParseError(val diagnostic: Diagnostic) : Exception(diagnostic.message)
