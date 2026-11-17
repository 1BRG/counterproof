package dev.counterproof.app.engine.kite.compile

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.sema.AtomInfo
import kotlinx.serialization.Serializable

/** A named local slot live over code offsets `[startPc, endPc)` (for the watch pane and agent tools). */
@Serializable
data class LocalInfo(val name: String, val slot: Int, val startPc: Int, val endPc: Int)

/**
 * One compiled function. [entryPc] is a code offset; slots `0 until paramCount` hold the parameters and
 * `paramCount until localCount` the locals and compiler temporaries.
 */
@Serializable
data class FunctionInfo(
    val name: String,
    val entryPc: Int,
    val paramCount: Int,
    val localCount: Int,
    val paramTypes: List<KiteType>,
    val returnType: KiteType,
    val locals: List<LocalInfo>,
)

/**
 * One statement where a `Step` is emitted. [siteId] is its index in `Chunk.sites`; [fingerprint] is the FNV-1a
 * hash of `kind|text`, independent of position, so equal statements in two lanes share a fingerprint.
 */
@Serializable
data class SiteInfo(
    val siteId: Int,
    val function: Int,
    val line: Int,
    val column: Int,
    val kind: String,
    val text: String,
    val fingerprint: Long,
)

/**
 * A compiled Kite program. [code] is the lowered bytecode the interpreter reads ([Op.WIDTH] ints per instruction);
 * [instructions] is the same program in inspectable form. `atoms[i].siteId` indexes [sites].
 */
@Serializable
class Chunk(
    val vmVersion: Int,
    val functions: List<FunctionInfo>,
    val code: IntArray,
    val constants: LongArray,
    val strings: List<String>,
    val sites: List<SiteInfo>,
    val atoms: List<AtomInfo>,
    val instructions: List<Instr>,
) {
    fun functionIndex(name: String): Int = functions.indexOfFirst { it.name == name }

    fun function(name: String): FunctionInfo? = functions.firstOrNull { it.name == name }
}
