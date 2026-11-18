package dev.counterproof.app.engine.kite.compile

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.sema.AtomInfo
import kotlinx.serialization.Serializable

/**
 * A named local slot live over code offsets `[startPc, endPc)` (for the watch pane and agent tools). [startPc] is the
 * offset just after the store that declares it (a parameter: the function entry; a range `for` variable: its first
 * store). [type] is the declared or inferred static type (null only in chunks built by hand).
 */
@Serializable
data class LocalInfo(val name: String, val slot: Int, val startPc: Int, val endPc: Int, val type: KiteType? = null)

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
 *
 * [instructionSites] is forensic metadata that the interpreter never reads: for each instruction index, the site of the
 * innermost statement whose compilation emitted it (`-1` for a function's closing `Return` / `Trap`). A `for` loop's
 * increment and exit test belong to the `for` site although they run after its body's last statement.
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
    val instructionSites: IntArray = IntArray(0),
) {
    fun functionIndex(name: String): Int = functions.indexOfFirst { it.name == name }

    fun function(name: String): FunctionInfo? = functions.firstOrNull { it.name == name }

    /** The site owning the instruction at code offset [pc] (see [instructionSites]); `-1` when unknown. */
    fun siteOfPc(pc: Int): Int = instructionSites.getOrElse(pc / Op.WIDTH) { -1 }
}
