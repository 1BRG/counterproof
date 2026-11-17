package dev.counterproof.app.engine.kite.ast

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A function parameter. Parameters are read-only. */
@Serializable
@SerialName("param")
data class Param(val name: String, val type: KiteType, override val id: Int, override val span: SourceSpan) : Node

/** A top-level function. [returnType] is [KiteType.Unit] when the source declares none. */
@Serializable
@SerialName("fun")
data class FunDecl(
    val name: String,
    val params: List<Param>,
    val returnType: KiteType,
    val body: List<Stmt>,
    override val id: Int,
    override val span: SourceSpan,
) : Node

/** A whole Kite file: top-level functions only. */
@Serializable
data class Program(val functions: List<FunDecl>)
