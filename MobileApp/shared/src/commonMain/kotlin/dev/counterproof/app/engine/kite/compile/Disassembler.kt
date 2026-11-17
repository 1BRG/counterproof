package dev.counterproof.app.engine.kite.compile

import dev.counterproof.app.engine.util.StableHash

/** A deterministic text dump of a [Chunk]: functions with numbered instructions, then sites and atoms. */
object Disassembler {
    fun disassemble(chunk: Chunk): String = buildString {
        append("; vm ").append(chunk.vmVersion).append(", ").append(chunk.instructions.size).append(" instructions, ")
            .append(chunk.sites.size).append(" sites, ").append(chunk.atoms.size).append(" atoms\n")
        chunk.functions.forEachIndexed { fi, f ->
            val params = f.paramTypes.withIndex().joinToString(", ") { (i, t) ->
                "${f.locals.firstOrNull { it.slot == i }?.name ?: "p$i"}: $t"
            }
            append("fun ").append(f.name).append('(').append(params).append("): ").append(f.returnType)
                .append("  ; locals=").append(f.localCount).append('\n')
            val start = f.entryPc / Op.WIDTH
            val end = chunk.functions.getOrNull(fi + 1)?.let { it.entryPc / Op.WIDTH } ?: chunk.instructions.size
            for (i in start until end) {
                append("  ").append(i.toString().padStart(4, '0')).append("  ").append(format(chunk.instructions[i], chunk)).append('\n')
            }
        }
        append("sites:\n")
        for (s in chunk.sites) {
            append("  #").append(s.siteId).append(' ').append(chunk.functions[s.function].name).append(' ')
                .append(s.line).append(':').append(s.column).append(' ').append(s.kind).append(' ').append(s.text)
                .append("  fp=").append(StableHash.hex(s.fingerprint)).append('\n')
        }
        append("atoms:\n")
        for (a in chunk.atoms) {
            append("  @").append(a.atomId).append(" site=#").append(a.siteId).append(' ').append(a.kind).append(' ')
                .append(a.text).append('\n')
        }
    }

    fun format(ins: Instr, chunk: Chunk): String = when (ins) {
        is Instr.Const -> "const ${ins.value}"

        is Instr.LoadString -> "str \"${chunk.strings[ins.index]}\""

        is Instr.Load -> "load ${ins.slot}"

        is Instr.Store -> "store ${ins.slot}"

        is Instr.Arith -> "arith ${ins.op.symbol}${if (ins.wide) " L" else ""}"

        is Instr.Convert -> if (ins.toLong) "conv toLong" else "conv toInt"

        is Instr.Compare -> "cmp ${ins.kind.symbol}${if (ins.atomId >= 0) " @${ins.atomId}" else ""}"

        is Instr.BoolAtom -> "batom @${ins.atomId}"

        is Instr.Jump -> when (ins.whenValue) {
            null -> "jump ${target(ins.target)}"
            true -> "jumpt ${target(ins.target)}"
            false -> "jumpf ${target(ins.target)}"
        }

        is Instr.Call -> "call ${chunk.functions[ins.function].name}/${ins.argc}"

        is Instr.Builtin -> "bi ${ins.id.name.lowercase()}/${ins.argc}"

        is Instr.HeapOp -> "heap ${ins.op.name.lowercase()}"

        is Instr.Step -> "step #${ins.siteId}"

        is Instr.Return -> if (ins.hasValue) "ret" else "ret unit"

        is Instr.Trap -> "trap ${ins.kind}${if (ins.message >= 0) " \"${chunk.strings[ins.message]}\"" else ""}"

        Instr.Not -> "not"

        Instr.Pop -> "pop"

        Instr.Dup -> "dup"

        is Instr.Ghost -> if (ins.enter) "ghost.enter ${target(ins.exit)}" else "ghost.exit"
    }

    private fun target(i: Int) = "-> " + i.toString().padStart(4, '0')
}
