package dev.counterproof.app.engine.vm

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.compile.ArithOp
import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.kite.compile.CmpKind
import dev.counterproof.app.engine.kite.compile.Op
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.proximity.AtomStats
import dev.counterproof.app.engine.proximity.BranchDistance
import dev.counterproof.app.engine.vm.trace.StepLogRecorder
import dev.counterproof.app.engine.vm.trace.TraceHasher

/**
 * The metered Kite VM. [run] is an ordinary function bounded by fuel; callers that need cancellation check between
 * runs. Pass the same [VmState] (and, when atoms are tracked, the same [AtomStats]) to successive runs to avoid
 * reallocating; both are reset at the start of every run. Supplying [atoms] changes nothing but where the atom
 * distances are written: fuel, steps, results and trace hashes are identical.
 */
class Vm(val chunk: Chunk) {
    fun run(
        probe: Probe,
        config: RunConfig = RunConfig.Standard,
        function: String = "solve",
        state: VmState = VmState(),
        atoms: AtomStats? = null,
    ): RunResult {
        val fn = chunk.functionIndex(function)
        require(fn >= 0) { "No function '$function' in chunk" }
        require(atoms == null || atoms.atomCount == chunk.atoms.size) { "AtomStats sized ${atoms?.atomCount} for a chunk with ${chunk.atoms.size} atoms" }
        return Machine(chunk, state, config, atoms).execute(fn, probe)
    }

    /**
     * [run] with a forensic [observer] (see [VmObserver]). The observer only reads, so the result is identical to
     * [run]'s for the same arguments.
     */
    internal fun runObserved(probe: Probe, config: RunConfig, observer: VmObserver, function: String = "solve", state: VmState = VmState()): RunResult {
        val fn = chunk.functionIndex(function)
        require(fn >= 0) { "No function '$function' in chunk" }
        return Machine(chunk, state, config, observer = observer).execute(fn, probe)
    }

    /**
     * Continues a run from [state], restored from a keyframe of a run of [function] in this chunk, until it ends or
     * [observer] throws [SeekStop] (which propagates to the caller with [state] paused before the instruction the
     * observer was shown). Fuel and steps continue from the restored values; [config] supplies the fuel limit and
     * what is recorded from here on (a [RecordLevel.Steps] log covers only the steps run after the restore).
     */
    internal fun resume(state: VmState, config: RunConfig, observer: VmObserver?, function: String = "solve"): RunResult {
        val fn = chunk.functionIndex(function)
        require(fn >= 0) { "No function '$function' in chunk" }
        return Machine(chunk, state, config, observer = observer).resume(fn)
    }
}

/** One run's interpreter. Internal state lives in [st]; built-ins reach it through the helpers below. */
internal class Machine(val chunk: Chunk, val st: VmState, config: RunConfig, atoms: AtomStats? = null, private val observer: VmObserver? = null) {
    private val code = chunk.code
    private val constants = chunk.constants
    private val fuelLimit = config.fuelLimit
    private val stats: AtomStats? = if (config.trackAtoms) atoms ?: AtomStats(chunk.atoms.size) else null
    private val hasher: TraceHasher? = if (config.hash) TraceHasher() else null
    private val log: StepLogRecorder? = if (config.record != RecordLevel.None) StepLogRecorder() else null
    private val fingerprints = LongArray(chunk.sites.size) { chunk.sites[it].fingerprint }
    private val stringHandles = IntArray(chunk.strings.size)
    private val entryPc = IntArray(chunk.functions.size) { chunk.functions[it].entryPc }
    private val localCount = IntArray(chunk.functions.size) { chunk.functions[it].localCount }
    val heap: Heap get() = st.heap
    private var result = 0L

    fun execute(fn: Int, probe: Probe): RunResult {
        st.reset()
        stats?.reset()
        hasher?.word(chunk.vmVersion.toLong())
        hasher?.bytes(ProbeCodec.encode(probe))
        var trap: TrapInfo? = null
        try {
            for (i in stringHandles.indices) stringHandles[i] = heap.alloc(HeapObject.Str(chunk.strings[i]), chunk.strings[i].length)
            marshal(fn, probe)
            call(fn, chunk.functions[fn].paramCount)
        } catch (t: VmTrap) {
            trap = TrapInfo(t.kind, -1, t.message)
        }
        if (trap == null) {
            observer?.started(st, fn, probe)
            trap = loop()
        }
        return finish(fn, trap)
    }

    /** Continues from the current [st] (a restored keyframe): string constants occupy handles `0 until strings.size`. */
    fun resume(fn: Int): RunResult {
        for (i in stringHandles.indices) stringHandles[i] = i
        stats?.reset()
        return finish(fn, loop())
    }

    private fun finish(fn: Int, trap: TrapInfo?): RunResult {
        val bytes = if (trap == null) ResultEncoder.encode(chunk.functions[fn].returnType, result, heap) else null
        hasher?.let { h ->
            if (bytes != null) h.bytes(bytes) else h.word(-(trap!!.kind.ordinal + 1L))
            h.word(st.fuel)
            h.word(st.steps)
        }
        return RunResult(bytes, trap, st.fuel, st.steps, stats, hasher?.finish(st.steps, st.fuel), log?.build())
    }

    private fun loop(): TrapInfo? {
        while (true) {
            try {
                interpret()
                return null
            } catch (t: VmTrap) {
                if (st.ghostDepth > 0) {
                    abandonGhost()
                } else {
                    return TrapInfo(t.kind, st.currentSite, t.message)
                }
            }
        }
    }

    // ------------------------------------------------------------------ the loop

    private fun interpret() {
        val code = code
        val st = st
        val stack = st.stack
        val observer = observer
        while (true) {
            val pc = st.pc
            val op = code[pc]
            val a = code[pc + 1]
            val b = code[pc + 2]
            if (observer != null && st.ghostDepth == 0) observer.instruction(st, pc, op, a, b)
            st.pc = pc + Op.WIDTH
            if (st.ghostDepth == 0) {
                if (op != Op.STEP && op != Op.GHOST_ENTER && ++st.fuel > fuelLimit) throw VmTrap(TrapKind.OutOfFuel, "Out of fuel ($fuelLimit)")
            } else if (++st.ghostFuel > GHOST_FUEL_LIMIT) {
                throw VmTrap(TrapKind.OutOfFuel, "//@target evaluation exceeded $GHOST_FUEL_LIMIT steps")
            }
            when (op) {
                Op.CONST -> push(constants[a])

                Op.STR -> push(stringHandles[a].toLong())

                Op.LOAD -> push(stack[st.frameBase[st.depth] + a])

                Op.STORE -> {
                    val v = stack[--st.sp]
                    stack[st.frameBase[st.depth] + a] = v
                    write(LOC_LOCAL or a.toLong(), v)
                }

                Op.ARITH -> arith(a, b == 1)

                Op.CONV -> {
                    charge(1)
                    if (a == 0) stack[st.sp - 1] = stack[st.sp - 1].toInt().toLong()
                }

                Op.CMP -> compare(a, b)

                Op.BATOM -> stats?.let { s ->
                    val v = stack[st.sp - 1] != 0L
                    s.record(a, BranchDistance.boolTrue(v), BranchDistance.boolFalse(v))
                }

                Op.JUMP -> st.pc = a

                Op.JUMP_TRUE -> if (stack[--st.sp] != 0L) st.pc = a

                Op.JUMP_FALSE -> if (stack[--st.sp] == 0L) st.pc = a

                Op.CALL -> call(a, b)

                Op.BUILTIN -> BuiltinDispatch.invoke(this, a, b)

                Op.HEAP -> BuiltinDispatch.heapOp(this, a)

                Op.STEP -> step(a)

                Op.RETURN -> if (ret(a == 1)) return

                Op.TRAP -> throw VmTrap(TRAP_KINDS[a], if (b >= 0) chunk.strings[b] else null)

                Op.NOT -> stack[st.sp - 1] = 1L - stack[st.sp - 1]

                Op.POP -> st.sp--

                Op.DUP -> push(stack[st.sp - 1])

                Op.GHOST_ENTER -> ghostEnter(a)

                Op.GHOST_EXIT -> ghostExit()

                else -> error("Bad opcode $op at $pc")
            }
        }
    }

    // ------------------------------------------------------------------ helpers used by built-ins

    fun push(v: Long) {
        if (st.sp >= st.stack.size) throw VmTrap(TrapKind.StackOverflow, "Operand stack overflow")
        st.stack[st.sp++] = v
    }

    fun pop(): Long = st.stack[--st.sp]

    fun popInt(): Int = st.stack[--st.sp].toInt()

    fun popHandle(): Int = st.stack[--st.sp].toInt()

    /** Adds built-in fuel on top of the instruction's 1. */
    fun charge(n: Long) {
        if (st.ghostDepth > 0) {
            st.ghostFuel += n
            if (st.ghostFuel > GHOST_FUEL_LIMIT) throw VmTrap(TrapKind.OutOfFuel, "//@target evaluation exceeded $GHOST_FUEL_LIMIT steps")
        } else {
            st.fuel += n
            if (st.fuel > fuelLimit) throw VmTrap(TrapKind.OutOfFuel, "Out of fuel ($fuelLimit)")
        }
    }

    fun charge(n: Int) = charge(n.toLong())

    fun alloc(obj: HeapObject, cells: Int): Long = heap.alloc(obj, cells).toLong()

    fun str(handle: Long): String = (heap[handle.toInt()] as HeapObject.Str).value

    /** Feeds a write to the trace and the step log (skipped in ghost mode). */
    fun write(location: Long, value: Long) {
        if (st.ghostDepth > 0) return
        hasher?.let {
            it.word(location)
            it.word(value)
        }
        log?.write(location, value)
    }

    /** A heap write: class in the top byte, then the handle and the low 24 bits of the index. */
    fun heapWrite(locationClass: Long, handle: Int, index: Int, value: Long) = write((locationClass shl 56) or (handle.toLong() shl 24) or (index.toLong() and 0xFFFFFF), value)

    // ------------------------------------------------------------------ instructions

    private fun arith(opOrdinal: Int, wide: Boolean) {
        val stack = st.stack
        val op = ARITH_OPS[opOrdinal]
        if (op == ArithOp.NEG) {
            val x = stack[st.sp - 1]
            stack[st.sp - 1] = if (wide) -x else (-x.toInt()).toLong()
            return
        }
        val y = stack[--st.sp]
        val x = stack[st.sp - 1]
        val r: Long = if (wide) {
            when (op) {
                ArithOp.ADD -> x + y

                ArithOp.SUB -> x - y

                ArithOp.MUL -> x * y

                ArithOp.DIV -> if (y == 0L) {
                    throw divideByZero()
                } else if (y == -1L) {
                    -x
                } else {
                    x / y
                }

                ArithOp.REM -> if (y == 0L) {
                    throw divideByZero()
                } else if (y == -1L) {
                    0L
                } else {
                    x % y
                }

                ArithOp.SHL -> x shl y.toInt()

                ArithOp.SHR -> x shr y.toInt()

                ArithOp.USHR -> x ushr y.toInt()

                ArithOp.AND -> x and y

                ArithOp.OR -> x or y

                ArithOp.XOR -> x xor y

                ArithOp.NEG -> -x
            }
        } else {
            val xi = x.toInt()
            val yi = y.toInt()
            when (op) {
                ArithOp.ADD -> (xi + yi).toLong()

                ArithOp.SUB -> (xi - yi).toLong()

                ArithOp.MUL -> (xi * yi).toLong()

                ArithOp.DIV -> if (yi == 0) {
                    throw divideByZero()
                } else if (yi == -1) {
                    (-xi).toLong()
                } else {
                    (xi / yi).toLong()
                }

                ArithOp.REM -> if (yi == 0) {
                    throw divideByZero()
                } else if (yi == -1) {
                    0L
                } else {
                    (xi % yi).toLong()
                }

                ArithOp.SHL -> (xi shl yi).toLong()

                ArithOp.SHR -> (xi shr yi).toLong()

                ArithOp.USHR -> (xi ushr yi).toLong()

                ArithOp.AND -> (xi and yi).toLong()

                ArithOp.OR -> (xi or yi).toLong()

                ArithOp.XOR -> (xi xor yi).toLong()

                ArithOp.NEG -> (-xi).toLong()
            }
        }
        stack[st.sp - 1] = r
    }

    private fun divideByZero() = VmTrap(TrapKind.DivideByZero, "Division by zero")

    private fun compare(kindOrdinal: Int, atom: Int) {
        val y = pop()
        val x = pop()
        val kind = CMP_KINDS[kindOrdinal]
        val s = if (atom >= 0) stats else null
        val r: Boolean = when (kind) {
            CmpKind.EQ -> x == y
            CmpKind.NE -> x != y
            CmpKind.LT -> x < y
            CmpKind.LE -> x <= y
            CmpKind.GT -> x > y
            CmpKind.GE -> x >= y
            CmpKind.STR_EQ, CmpKind.STR_NE -> return compareStrings(kind == CmpKind.STR_EQ, str(x), str(y), s, atom)
            CmpKind.REC_EQ, CmpKind.REC_NE -> return compareRecords(kind == CmpKind.REC_EQ, heap[x.toInt()], heap[y.toInt()], s, atom)
        }
        s?.record(atom, BranchDistance.distTrue(kind, x, y), BranchDistance.distFalse(kind, x, y))
        push(if (r) 1L else 0L)
    }

    private fun compareStrings(eq: Boolean, a: String, b: String, s: AtomStats?, atom: Int) {
        var touched = 0
        if (a.length == b.length) {
            while (touched < a.length && a[touched] == b[touched]) touched++
            if (touched < a.length) touched++
        }
        charge(maxOf(1, touched))
        val equal = a == b
        if (s != null) {
            val toEqual = BranchDistance.stringDistance(a, b)
            val toUnequal = if (equal) 1L else 0L
            if (eq) s.record(atom, toEqual, toUnequal) else s.record(atom, toUnequal, toEqual)
        }
        push(if (equal == eq) 1L else 0L)
    }

    private fun compareRecords(eq: Boolean, a: HeapObject, b: HeapObject, s: AtomStats?, atom: Int) {
        val d = when {
            a is HeapObject.IntervalObj && b is HeapObject.IntervalObj -> BranchDistance.recordDistance(a.start, a.end, 0, b.start, b.end, 0)
            a is HeapObject.EdgeObj && b is HeapObject.EdgeObj -> BranchDistance.recordDistance(a.u, a.v, a.w, b.u, b.v, b.w)
            else -> error("Record comparison on ${a::class.simpleName} and ${b::class.simpleName}")
        }
        val equal = d == 0L
        if (s != null) {
            val toUnequal = if (equal) 1L else 0L
            if (eq) s.record(atom, d, toUnequal) else s.record(atom, toUnequal, d)
        }
        push(if (equal == eq) 1L else 0L)
    }

    private fun call(fn: Int, argc: Int) {
        val d = st.depth + 1
        if (d > st.maxDepth) throw VmTrap(TrapKind.StackOverflow, "Call depth exceeds ${st.maxDepth}")
        val base = st.sp - argc
        val top = base + localCount[fn]
        if (top > st.stack.size) throw VmTrap(TrapKind.StackOverflow, "Stack overflow")
        st.stack.fill(0L, st.sp, top)
        st.sp = top
        st.depth = d
        st.frameReturnPc[d] = st.pc
        st.frameBase[d] = base
        st.frameFunction[d] = fn
        st.pc = entryPc[fn]
    }

    /** Returns true when the outermost frame returned (the run is over). */
    private fun ret(hasValue: Boolean): Boolean {
        val v = if (hasValue) pop() else 0L
        val d = st.depth
        st.sp = st.frameBase[d]
        st.depth = d - 1
        if (st.depth == 0) {
            result = v
            return true
        }
        if (hasValue) push(v)
        st.pc = st.frameReturnPc[d]
        return false
    }

    private fun step(site: Int) {
        if (st.ghostDepth > 0) return
        st.steps++
        st.currentSite = site
        hasher?.let {
            it.word(site.toLong())
            it.word(st.depth.toLong())
        }
        log?.step(site, fingerprints[site])
    }

    private fun ghostEnter(exitPc: Int) {
        if (st.ghostDepth == 0) {
            st.ghostSp = st.sp
            st.ghostFrameDepth = st.depth
            st.ghostExitPc = exitPc
            st.ghostHeapSize = heap.size
            st.ghostCells = heap.cells
            st.ghostSite = st.currentSite
            st.ghostFuel = 0
        }
        st.ghostDepth++
    }

    private fun ghostExit() {
        st.ghostDepth--
        if (st.ghostDepth == 0) {
            heap.truncate(st.ghostHeapSize, st.ghostCells)
            st.currentSite = st.ghostSite
        }
    }

    /** A ghost condition trapped (or ran too long): restore the state at ghost entry and resume after it. */
    private fun abandonGhost() {
        st.sp = st.ghostSp
        st.depth = st.ghostFrameDepth
        st.pc = st.ghostExitPc
        heap.truncate(st.ghostHeapSize, st.ghostCells)
        st.currentSite = st.ghostSite
        st.ghostDepth = 0
    }

    // ------------------------------------------------------------------ probe marshalling

    private fun marshal(fn: Int, probe: Probe) {
        val info = chunk.functions[fn]
        require(probe.values.size == info.paramCount) {
            "'${info.name}' takes ${info.paramCount} argument(s) but the probe has ${probe.values.size}"
        }
        info.paramTypes.forEachIndexed { i, type -> push(marshalValue(type, probe.values[i], i)) }
    }

    private fun marshalValue(type: KiteType, v: ProbeValue, index: Int): Long {
        fun mismatch(): Nothing = throw IllegalArgumentException("Probe value #$index (${v::class.simpleName}) does not fit parameter type $type")
        return when (type) {
            KiteType.Int -> (v as? ProbeValue.IntV ?: mismatch()).value.toLong()

            KiteType.Long -> when (v) {
                is ProbeValue.LongV -> v.value
                is ProbeValue.IntV -> v.value.toLong()
                else -> mismatch()
            }

            KiteType.Boolean -> if ((v as? ProbeValue.BoolV ?: mismatch()).value) 1L else 0L

            KiteType.String -> (v as? ProbeValue.StrV ?: mismatch()).value.let { alloc(HeapObject.Str(it), it.length) }

            KiteType.IntArray -> when (v) {
                is ProbeValue.IntArrV -> alloc(HeapObject.Ints(v.values.toIntArray()), v.values.size)
                is ProbeValue.TreeV -> alloc(HeapObject.Ints(v.parent.toIntArray()), v.parent.size)
                else -> mismatch()
            }

            KiteType.LongArray -> (v as? ProbeValue.LongArrV ?: mismatch()).values.let { alloc(HeapObject.Longs(it.toLongArray()), it.size) }

            KiteType.BooleanArray -> (v as? ProbeValue.BoolArrV ?: mismatch()).values.let { alloc(HeapObject.Bools(it.toBooleanArray()), it.size) }

            KiteType.Graph -> {
                val g = v as? ProbeValue.GraphV ?: mismatch()
                require(g.n >= 0 && g.edges.all { it.u in 0 until g.n && it.v in 0 until g.n }) { "Graph edge endpoint out of 0 until ${g.n}" }
                val obj = HeapObject.GraphObj(
                    g.n,
                    g.directed,
                    IntArray(g.edges.size) { g.edges[it].u },
                    IntArray(g.edges.size) { g.edges[it].v },
                    IntArray(g.edges.size) { g.edges[it].w },
                )
                alloc(obj, g.n + 3 * g.edges.size)
            }

            is KiteType.ListOf -> {
                val data: LongArray = when {
                    type.element == KiteType.Interval && v is ProbeValue.IntervalsV ->
                        LongArray(v.items.size) { alloc(HeapObject.IntervalObj(v.items[it].start, v.items[it].end), 2) }

                    type.element == KiteType.Int && v is ProbeValue.IntArrV -> LongArray(v.values.size) { v.values[it].toLong() }

                    type.element == KiteType.Long && v is ProbeValue.LongArrV -> v.values.toLongArray()

                    type.element == KiteType.Boolean && v is ProbeValue.BoolArrV -> LongArray(v.values.size) { if (v.values[it]) 1L else 0L }

                    else -> mismatch()
                }
                alloc(HeapObject.ListObj(data, data.size), data.size)
            }

            else -> mismatch()
        }
    }

    companion object {
        const val GHOST_FUEL_LIMIT = 100_000L

        const val LOC_LOCAL = 1L shl 56
        const val LOC_ARRAY = 2L
        const val LOC_LIST = 3L
        const val LOC_MAP = 4L
        const val LOC_BULK = 5L

        private val ARITH_OPS = ArithOp.entries
        private val CMP_KINDS = CmpKind.entries
        private val TRAP_KINDS = TrapKind.entries
    }
}
