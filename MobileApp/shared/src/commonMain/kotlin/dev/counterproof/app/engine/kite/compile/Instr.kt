package dev.counterproof.app.engine.kite.compile

import dev.counterproof.app.engine.vm.TrapKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The inspectable form of the bytecode, used by the [Disassembler], golden tests and agent tools. The interpreter
 * only reads the lowered `Chunk.code`. Jump targets here are instruction indices.
 */
@Serializable
sealed interface Instr {
    @Serializable
    @SerialName("const")
    data class Const(val value: Long) : Instr

    /** Pushes the handle of the interned string `Chunk.strings[index]`. */
    @Serializable
    @SerialName("str")
    data class LoadString(val index: Int) : Instr

    @Serializable
    @SerialName("load")
    data class Load(val slot: Int) : Instr

    @Serializable
    @SerialName("store")
    data class Store(val slot: Int) : Instr

    @Serializable
    @SerialName("arith")
    data class Arith(val op: ArithOp, val wide: Boolean) : Instr

    /** `.toLong()` ([toLong]) or `.toInt()`; 1 fuel on top of the instruction. */
    @Serializable
    @SerialName("conv")
    data class Convert(val toLong: Boolean) : Instr

    /** Pops two values, pushes the Boolean result and records branch distance for [atomId] (`-1` = no atom). */
    @Serializable
    @SerialName("cmp")
    data class Compare(val kind: CmpKind, val atomId: Int) : Instr

    /** Records the Boolean on top of the stack (left in place) as atom [atomId]. */
    @Serializable
    @SerialName("batom")
    data class BoolAtom(val atomId: Int) : Instr

    /** Unconditional when [whenValue] is null; otherwise pops a Boolean and jumps when it equals [whenValue]. */
    @Serializable
    @SerialName("jump")
    data class Jump(val target: Int, val whenValue: Boolean?) : Instr

    @Serializable
    @SerialName("call")
    data class Call(val function: Int, val argc: Int) : Instr

    @Serializable
    @SerialName("bi")
    data class Builtin(val id: BuiltinId, val argc: Int) : Instr

    @Serializable
    @SerialName("heap")
    data class HeapOp(val op: HeapOpKind) : Instr

    /** Start of a statement: 0 fuel, counts one step, feeds the trace. */
    @Serializable
    @SerialName("step")
    data class Step(val siteId: Int) : Instr

    @Serializable
    @SerialName("ret")
    data class Return(val hasValue: Boolean) : Instr

    /** Raises [kind] with the message `Chunk.strings[message]` (`-1` = no message). */
    @Serializable
    @SerialName("trap")
    data class Trap(val kind: TrapKind, val message: Int = -1) : Instr

    @Serializable
    @SerialName("not")
    data object Not : Instr

    @Serializable
    @SerialName("pop")
    data object Pop : Instr

    @Serializable
    @SerialName("dup")
    data object Dup : Instr

    /**
     * Ghost mode for `//@target`. While ghost mode is on, instructions cost 0 fuel and nothing reaches the step log
     * or the trace hash; atoms are still recorded. [enter] = true carries [exit], the instruction index just after
     * the matching exit, where the VM resumes (with the stack, frames and heap restored) if the ghost condition traps.
     */
    @Serializable
    @SerialName("ghost")
    data class Ghost(val enter: Boolean, val exit: Int = -1) : Instr
}
