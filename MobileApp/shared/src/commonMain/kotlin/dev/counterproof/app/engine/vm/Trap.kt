package dev.counterproof.app.engine.vm

import kotlinx.serialization.Serializable

/** Why a run ended abnormally. Two lanes agree on a trapping probe only when both trap with the same kind. */
@Serializable
enum class TrapKind { DivideByZero, IndexOutOfBounds, StackOverflow, OutOfFuel, HeapLimit, CheckFailed, ExplicitError, ContractViolation }

/** A trap with the index into `Chunk.sites` of the statement that raised it (`-1` before the first statement). */
@Serializable
data class TrapInfo(val kind: TrapKind, val siteId: Int, val message: String? = null)

/** Raised inside the interpreter and caught by the run loop; never escapes [Vm.run]. */
internal class VmTrap(val kind: TrapKind, override val message: String? = null) : RuntimeException(message)
