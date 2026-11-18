package dev.counterproof.app.engine.vm.trace

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.compile.BuiltinId
import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.kite.compile.CmpKind
import dev.counterproof.app.engine.kite.compile.HeapOpKind
import dev.counterproof.app.engine.kite.compile.Op
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.slice.DependenceGraph
import dev.counterproof.app.engine.slice.InputRef
import dev.counterproof.app.engine.util.Bits
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.engine.vm.Heap
import dev.counterproof.app.engine.vm.HeapObject
import dev.counterproof.app.engine.vm.IntMapImpl
import dev.counterproof.app.engine.vm.ResultEncoder
import dev.counterproof.app.engine.vm.VmState

/**
 * What a forensic recording knows per statement step (index `k` = step `k + 1`), besides the [graph].
 *
 * Writes are *attributed* to the statement that performed them: a `for` loop's increment and exit test belong to
 * the loop's next step (or, when the loop exits, to its last one) rather than to the body statement that happened to
 * run last, and a statement that calls a helper owns the store of the helper's result. [writeHashAt] mixes, in
 * order, every named-local, heap and return write of a step as `(location, value)`, where a local is identified by
 * its name, a heap cell by its handle relative to the string constants, and a reference value by a hash of its
 * content (so handle numbering never makes two lanes differ). [eventHashAt] mixes the statement fingerprint into it.
 */
internal class ForensicTrace(
    val graph: DependenceGraph,
    val siteAt: IntArray,
    val depthAt: IntArray,
    val writeHashAt: LongArray,
    val eventHashAt: LongArray,
    private val writeStart: IntArray,
    private val writeLoc: LongArray,
    private val writeValue: LongArray,
    private val writePc: IntArray,
) {
    val steps: Int get() = siteAt.size

    /** The writes attributed to 1-based [step], in execution order. */
    fun writesOf(step: Int): List<RecordedWrite> {
        if (step < 1 || step > steps) return emptyList()
        return (writeStart[step] until writeStart[step + 1]).map { RecordedWrite(writeLoc[it], writeValue[it], writePc[it]) }
    }
}

/** One attributed write: a location word (see [DepRecorder.LOC_LOCAL] and friends), the value, and the store's pc. */
internal class RecordedWrite(val location: Long, val value: Long, val pc: Int) {
    val locationClass: Int get() = (location ushr 56).toInt()
    val slot: Int get() = (location and 0xFFFFFF).toInt()
    val handle: Int get() = ((location ushr 24) and 0xFFFFFFFFL).toInt()
    val index: Int get() = (location and 0xFFFFFF).toInt()
}

/**
 * The dependence recorder of blueprint Section 4.4, active at `RecordLevel.Forensic` while a run is scrubbable. It
 * observes every non-ghost instruction before it runs (it never writes to the VM) and keeps:
 *
 * - **Shadow memory.** For every stack slot and every heap cell, the step that last wrote it, or a negative input tag
 *   for values marshalled from the probe (`0` = a constant). Heap objects also carry a *size tag* (who last changed
 *   their length or key set) and a default tag for cells never written individually.
 * - **Data dependence.** Every location a step reads adds an edge from the step to that location's tag. Values only
 *   cross statements through locals and the heap, except at calls (parameter slots are tagged with the call step)
 *   and returns (the caller step depends on the returning step).
 * - **Control dependence.** Each frame keeps a stack of open decisions `(step, join)` where `join` is the conditional
 *   jump's immediate post-dominator ([ChunkFlow.joinOf]). A conditional jump pushes (replacing the top when it has the
 *   same join, so a loop's iterations chain instead of piling up); reaching the join or returning pops. A new step's
 *   control parent is the top decision of its frame, else the step that called the frame.
 */
internal class DepRecorder(private val chunk: Chunk, private val flow: ChunkFlow, private val frames: FrameSites, stackSize: Int, maxDepth: Int) {
    private val stringCount = chunk.strings.size
    private lateinit var heap: Heap

    // ---- steps, 1-based ----
    private var steps = 0
    private var stepSite = IntArray(INITIAL)
    private var stepDepth = IntArray(INITIAL)
    private var ctrl = IntArray(INITIAL)
    private var whash = LongArray(INITIAL)
    private var markStep = IntArray(INITIAL)

    // ---- frames, by depth ----
    private val frameStep = IntArray(maxDepth + 2)
    private val callStep = IntArray(maxDepth + 2)
    private val undoMark = IntArray(maxDepth + 2)
    private val lastStepOfSite = IntArray(chunk.sites.size)
    private var undo = IntArray(256)
    private var undoSize = 0

    // ---- open decisions ----
    private var decStep = IntArray(32)
    private var decJoin = IntArray(32)
    private var decDepth = IntArray(32)
    private var decSize = 0

    // ---- shadow memory ----
    private val localTag = IntArray(stackSize)
    private var sizeTag = IntArray(64)
    private var cellDefault = IntArray(64)
    private val cells = ArrayList<IntArray?>()
    private val mapCells = ArrayList<IntMapImpl?>()
    private val adjEdges = ArrayList<IntArray?>()

    // ---- data edges ----
    private var eFrom = IntArray(1024)
    private var eTo = IntArray(1024)
    private var eCount = 0

    // ---- attributed writes ----
    private var wStep = IntArray(256)
    private var wLoc = LongArray(256)
    private var wVal = LongArray(256)
    private var wPc = IntArray(256)
    private var wCount = 0

    // ---- probe inputs ----
    private val inputRefs = ArrayList<InputRef>()
    private var markInput = IntArray(0)

    // ---- effects of instructions between statements, waiting for the step they belong to ----
    private var pKind = IntArray(16)
    private var pOwner = IntArray(16)
    private var pA = IntArray(16)
    private var pSlot = IntArray(16)
    private var pPc = IntArray(16)
    private var pVal = LongArray(16)
    private var pKey = LongArray(16)
    private var pSem = LongArray(16)
    private var pSize = 0
    private var pDepth = 0

    private var returnStep = 0
    private var lastStep = 0

    fun started(st: VmState, function: Int, probe: Probe) {
        heap = st.heap
        for (h in 0 until heap.size) ensureHandle(h)
        val info = chunk.functions[function]
        val depth = st.depth
        val base = st.frameBase[depth]
        info.paramTypes.forEachIndexed { i, type ->
            val value = probe.values[i]
            val first = inputRefs.size
            inputRefs += InputRef(i, InputRef.WHOLE)
            val n = elementCount(value)
            for (j in 0 until n) inputRefs += InputRef(i, j)
            val whole = DependenceGraph.inputTag(first)
            when (type) {
                KiteType.Int, KiteType.Long, KiteType.Boolean, KiteType.Char -> localTag[base + i] = whole

                else -> {
                    localTag[base + i] = 0
                    val h = st.stack[base + i].toInt()
                    sizeTag[h] = whole
                    cellDefault[h] = whole
                    cells[h] = IntArray(n) { DependenceGraph.inputTag(first + 1 + it) }
                    val obj = heap[h]
                    if (obj is HeapObject.ListObj && value is ProbeValue.IntervalsV) {
                        for (j in 0 until obj.size) {
                            val e = obj.data[j].toInt()
                            sizeTag[e] = DependenceGraph.inputTag(first + 1 + j)
                            cellDefault[e] = DependenceGraph.inputTag(first + 1 + j)
                        }
                    }
                }
            }
        }
        markInput = IntArray(inputRefs.size)
        frameStep[depth] = 0
        callStep[depth] = 0
        undoMark[depth] = 0
    }

    fun instruction(st: VmState, pc: Int, op: Int, a: Int, b: Int) {
        val depth = st.depth
        if (decSize > 0) popJoins(pc, depth)
        when (op) {
            Op.STEP -> {
                onStep(a, depth)
                return
            }

            Op.RETURN -> {
                onReturn(st, a == 1, depth)
                return
            }

            Op.GHOST_ENTER -> return
        }
        val owner = flow.ownerOf(pc)
        val between = owner >= 0 && owner != frames.site[depth]
        if (between && (op == Op.LOAD || op == Op.STORE || op == Op.JUMP_TRUE || op == Op.JUMP_FALSE)) {
            defer(st, pc, op, a, owner, depth)
            return
        }
        val s = if (between) older(owner, depth) else frameStep[depth]
        lastStep = s
        when (op) {
            Op.LOAD -> read(s, localTag[st.frameBase[depth] + a])
            Op.STORE -> store(s, st, pc, a, depth)
            Op.JUMP_TRUE, Op.JUMP_FALSE -> joinOfTakenBranch(st, pc, op, a)?.let { decide(s, it, depth) }
            Op.CALL -> onCall(st, a, b, s, depth)
            Op.CMP -> compare(s, st, a)
            Op.HEAP -> heapOp(s, st, a)
            Op.BUILTIN -> builtin(s, st, a)
        }
    }

    /** Assembles the recording; for a [trapped] run the default slice criterion is the trapping step. */
    fun build(trapped: Boolean): ForensicTrace {
        if (pSize > 0) flush(0, -1, pDepth)
        val n = steps
        val start = IntArray(n + 2)
        for (e in 0 until eCount) start[eFrom[e] + 1]++
        for (s in 0..n) start[s + 1] += start[s]
        val raw = IntArray(eCount)
        val pos = start.copyOf()
        for (e in 0 until eCount) raw[pos[eFrom[e]]++] = eTo[e]
        val dataStart = IntArray(n + 2)
        val deps = IntArray(eCount)
        var w = 0
        for (s in 0..n) {
            dataStart[s] = w
            val seg = raw.copyOfRange(start[s], start[s + 1])
            seg.sort()
            for (i in seg.indices) if (i == 0 || seg[i] != seg[i - 1]) deps[w++] = seg[i]
        }
        dataStart[n + 1] = w
        val criterion = if (trapped) lastStep.takeIf { it > 0 } ?: n else returnStep.takeIf { it > 0 } ?: n
        val graph = DependenceGraph(n, dataStart, deps.copyOf(w), ctrl.copyOf(n + 1).also { it[0] = 0 }, inputRefs.toList(), criterion.coerceAtMost(n))

        val ws = IntArray(n + 2)
        for (i in 0 until wCount) ws[wStep[i] + 1]++
        for (s in 0..n) ws[s + 1] += ws[s]
        val wp = ws.copyOf()
        val loc = LongArray(wCount)
        val value = LongArray(wCount)
        val wpc = IntArray(wCount)
        for (i in 0 until wCount) {
            val k = wp[wStep[i]]++
            loc[k] = wLoc[i]
            value[k] = wVal[i]
            wpc[k] = wPc[i]
        }
        val siteAt = IntArray(n) { stepSite[it + 1] }
        val writeHash = LongArray(n) { whash[it + 1] }
        val eventHash = LongArray(n) { mix(chunk.sites[siteAt[it]].fingerprint, writeHash[it]) }
        return ForensicTrace(graph, siteAt, IntArray(n) { stepDepth[it + 1] }, writeHash, eventHash, ws, loc, value, wpc)
    }

    // ------------------------------------------------------------------ statements, calls, returns

    private fun onStep(site: Int, depth: Int) {
        val parent = currentCtrl(depth)
        val n = ++steps
        if (n >= stepSite.size) growSteps()
        stepSite[n] = site
        stepDepth[n] = depth
        ctrl[n] = parent
        whash[n] = 0
        markStep[n] = 0
        frameStep[depth] = n
        if (undoSize + 2 > undo.size) undo = undo.copyOf(undo.size * 2)
        undo[undoSize++] = site
        undo[undoSize++] = lastStepOfSite[site]
        lastStepOfSite[site] = n
        if (pSize > 0) flush(n, site, depth)
        lastStep = n
    }

    private fun onCall(st: VmState, fn: Int, argc: Int, s: Int, depth: Int) {
        val nd = depth + 1
        if (nd >= frameStep.size) return // the call traps with StackOverflow
        val base = st.sp - argc
        val top = base + chunk.functions[fn].localCount
        if (base < 0 || top > localTag.size) return
        for (j in base until base + argc) localTag[j] = s
        for (j in base + argc until top) localTag[j] = 0
        frameStep[nd] = s
        callStep[nd] = s
        undoMark[nd] = undoSize
    }

    private fun onReturn(st: VmState, hasValue: Boolean, depth: Int) {
        if (pSize > 0) flush(0, -1, depth)
        val s = frameStep[depth]
        lastStep = s
        if (hasValue) {
            val v = st.stack[st.sp - 1]
            val type = chunk.functions[st.frameFunction[depth]].returnType
            addWrite(s, LOC_RETURN, v, -1)
            mixWrite(s, RETURN_KEY, semantic(type, v))
        }
        while (decSize > 0 && decDepth[decSize - 1] >= depth) decSize--
        while (undoSize > undoMark[depth]) {
            undoSize -= 2
            lastStepOfSite[undo[undoSize]] = undo[undoSize + 1]
        }
        if (depth == 1) {
            returnStep = s
        } else if (hasValue) {
            read(callStep[depth], s)
        }
    }

    // ------------------------------------------------------------------ decisions

    /** The join of a conditional jump about to run, or null when it jumps straight to its join (opens nothing). */
    private fun joinOfTakenBranch(st: VmState, pc: Int, op: Int, target: Int): Int? {
        val join = flow.joinOf(pc)
        val cond = st.stack[st.sp - 1] != 0L
        val taken = if (op == Op.JUMP_TRUE) cond else !cond
        val next = if (taken) target else pc + Op.WIDTH
        return if (next == join) null else join
    }

    private fun decide(step: Int, join: Int, depth: Int) {
        if (step <= 0) return
        if (decSize > 0 && decDepth[decSize - 1] == depth && decJoin[decSize - 1] == join) {
            decStep[decSize - 1] = step
            return
        }
        if (decSize == decStep.size) {
            decStep = decStep.copyOf(decSize * 2)
            decJoin = decJoin.copyOf(decSize * 2)
            decDepth = decDepth.copyOf(decSize * 2)
        }
        decStep[decSize] = step
        decJoin[decSize] = join
        decDepth[decSize] = depth
        decSize++
    }

    private fun popJoins(pc: Int, depth: Int) {
        while (decSize > 0 && decDepth[decSize - 1] == depth && decJoin[decSize - 1] == pc) decSize--
    }

    private fun currentCtrl(depth: Int): Int = if (decSize > 0 && decDepth[decSize - 1] == depth) decStep[decSize - 1] else callStep[depth]

    /** The latest step of [owner] in the current frame (where effects of a loop that has exited belong). */
    private fun older(owner: Int, depth: Int): Int = lastStepOfSite[owner].takeIf { it > 0 } ?: frameStep[depth]

    // ------------------------------------------------------------------ deferred effects

    private fun defer(st: VmState, pc: Int, op: Int, a: Int, owner: Int, depth: Int) {
        if (pSize == pKind.size) growPending()
        val i = pSize
        pOwner[i] = owner
        pDepth = depth
        when (op) {
            Op.LOAD -> {
                pKind[i] = P_READ
                pA[i] = localTag[st.frameBase[depth] + a]
            }

            Op.STORE -> {
                pKind[i] = P_WRITE
                pA[i] = st.frameBase[depth] + a
                pSlot[i] = a
                val v = st.stack[st.sp - 1]
                pVal[i] = v
                val local = flow.localStoredAt(st.frameFunction[depth], a, pc)
                if (local != null) {
                    pPc[i] = pc
                    pKey[i] = StableHash.fnv64(local.name)
                    pSem[i] = semantic(local.type, v)
                } else {
                    pPc[i] = -1
                }
            }

            else -> {
                val join = joinOfTakenBranch(st, pc, op, a) ?: return
                pKind[i] = P_DECIDE
                pA[i] = join
            }
        }
        pSize++
    }

    /** Applies deferred effects: those owned by [newSite] belong to [newStep]; the rest to their loop's last step. */
    private fun flush(newStep: Int, newSite: Int, depth: Int) {
        for (i in 0 until pSize) {
            val owner = pOwner[i]
            val toNew = newStep > 0 && owner == newSite
            val s = if (toNew) newStep else older(owner, depth)
            when (pKind[i]) {
                P_READ -> read(s, pA[i])
                P_WRITE -> writeLocal(s, pA[i], pSlot[i], pVal[i], pPc[i], pKey[i], pSem[i])
                P_DECIDE -> if (toNew) decide(s, pA[i], depth)
            }
        }
        pSize = 0
    }

    // ------------------------------------------------------------------ locals and heap

    private fun store(s: Int, st: VmState, pc: Int, slot: Int, depth: Int) {
        val v = st.stack[st.sp - 1]
        val local = flow.localStoredAt(st.frameFunction[depth], slot, pc)
        if (local == null) {
            writeLocal(s, st.frameBase[depth] + slot, slot, v, -1, 0, 0)
        } else {
            writeLocal(s, st.frameBase[depth] + slot, slot, v, pc, StableHash.fnv64(local.name), semantic(local.type, v))
        }
    }

    private fun writeLocal(s: Int, abs: Int, slot: Int, value: Long, pc: Int, key: Long, sem: Long) {
        localTag[abs] = s
        if (pc < 0) return // a compiler temporary: shadowed, but not a visible write
        addWrite(s, LOC_LOCAL or slot.toLong(), value, pc)
        mixWrite(s, key, sem)
    }

    private fun compare(s: Int, st: VmState, kind: Int) {
        val k = CMP_KINDS[kind]
        if (k != CmpKind.STR_EQ && k != CmpKind.STR_NE && k != CmpKind.REC_EQ && k != CmpKind.REC_NE) return
        val y = arg(st, 1).toInt()
        val x = arg(st, 2).toInt()
        readSize(s, x)
        readAll(s, x)
        readSize(s, y)
        readAll(s, y)
    }

    private fun heapOp(s: Int, st: VmState, kind: Int) {
        when (HEAP_OPS[kind]) {
            HeapOpKind.ARRAY_GET, HeapOpKind.STR_GET, HeapOpKind.LIST_GET -> {
                val h = arg(st, 2).toInt()
                val i = arg(st, 1).toInt()
                if (inBounds(h, i)) read(s, cellTag(h, i)) else readSize(s, h)
            }

            HeapOpKind.ARRAY_SET, HeapOpKind.LIST_SET -> {
                val h = arg(st, 3).toInt()
                val i = arg(st, 2).toInt()
                val v = arg(st, 1)
                if (inBounds(h, i)) {
                    writeCell(s, h, i)
                    heapWrite(s, if (HEAP_OPS[kind] == HeapOpKind.LIST_SET) LOC_LIST else LOC_ARRAY, h, i, v)
                } else {
                    readSize(s, h)
                }
            }
        }
    }

    private fun builtin(s: Int, st: VmState, id: Int) {
        when (BUILTINS[id]) {
            BuiltinId.NEW_INT_ARRAY, BuiltinId.NEW_LONG_ARRAY, BuiltinId.NEW_BOOL_ARRAY, BuiltinId.INT_ARRAY_OF,
            BuiltinId.LONG_ARRAY_OF, BuiltinId.BOOL_ARRAY_OF, BuiltinId.NEW_LIST, BuiltinId.LIST_OF,
            BuiltinId.NEW_INTERVAL, BuiltinId.NEW_EDGE, BuiltinId.NEW_INT_MAP,
            -> alloc(s)

            BuiltinId.SIZE, BuiltinId.LAST_INDEX, BuiltinId.STR_LENGTH, BuiltinId.LIST_IS_EMPTY, BuiltinId.LIST_IS_NOT_EMPTY,
            BuiltinId.GRAPH_N, BuiltinId.GRAPH_M, BuiltinId.MAP_SIZE,
            -> readSize(s, arg(st, 1).toInt())

            BuiltinId.COPY_OF, BuiltinId.STR_REVERSED -> {
                val h = arg(st, 1).toInt()
                readSize(s, h)
                readAll(s, h)
                alloc(s)
            }

            BuiltinId.SUM_INT, BuiltinId.SUM_LONG -> {
                val h = arg(st, 1).toInt()
                readSize(s, h)
                readAll(s, h)
            }

            BuiltinId.FILL -> {
                val h = arg(st, 2).toInt()
                writeAll(s, h)
                heapWrite(s, LOC_BULK, h, BULK_FILL, arg(st, 1))
            }

            BuiltinId.REVERSE, BuiltinId.SORT -> {
                val h = arg(st, 1).toInt()
                readAll(s, h)
                writeAll(s, h)
                heapWrite(s, LOC_BULK, h, if (BUILTINS[id] == BuiltinId.SORT) BULK_SORT else BULK_REVERSE, 0)
            }

            BuiltinId.SORTED_BY_START, BuiltinId.SORTED_BY_END -> {
                val h = arg(st, 1).toInt()
                readSize(s, h)
                readAll(s, h)
                val list = heap[h] as? HeapObject.ListObj
                if (list != null) {
                    for (j in 0 until list.size) {
                        val e = list.data[j].toInt()
                        read(s, cellTag(e, 0))
                        read(s, cellTag(e, 1))
                    }
                }
                alloc(s)
            }

            BuiltinId.STR_SUBSTRING -> {
                val str = arg(st, 3).toInt()
                val start = arg(st, 2).toInt()
                val end = arg(st, 1).toInt()
                val len = sizeOf(str)
                if (start in 0..end && end <= len) {
                    for (i in start until end) read(s, cellTag(str, i))
                } else {
                    readSize(s, str)
                }
                alloc(s)
            }

            BuiltinId.STR_CONCAT -> {
                val t = arg(st, 1).toInt()
                val u = arg(st, 2).toInt()
                readSize(s, u)
                readAll(s, u)
                readSize(s, t)
                readAll(s, t)
                alloc(s)
            }

            BuiltinId.LIST_ADD -> {
                val h = arg(st, 2).toInt()
                val idx = sizeOf(h)
                readSize(s, h)
                writeCell(s, h, idx)
                sizeTag[h] = s
                heapWrite(s, LOC_LIST, h, idx, arg(st, 1))
            }

            BuiltinId.LIST_REMOVE_LAST -> {
                val h = arg(st, 1).toInt()
                val size = sizeOf(h)
                readSize(s, h)
                if (size > 0) {
                    read(s, cellTag(h, size - 1))
                    sizeTag[h] = s
                    heapWrite(s, LOC_BULK, h, BULK_REMOVE_LAST, size - 1L)
                }
            }

            BuiltinId.LIST_LAST -> {
                val h = arg(st, 1).toInt()
                val size = sizeOf(h)
                readSize(s, h)
                if (size > 0) read(s, cellTag(h, size - 1))
            }

            BuiltinId.LIST_CLEAR -> {
                val h = arg(st, 1).toInt()
                sizeTag[h] = s
                heapWrite(s, LOC_BULK, h, BULK_CLEAR, 0)
            }

            BuiltinId.INTERVAL_START, BuiltinId.EDGE_U -> read(s, cellTag(arg(st, 1).toInt(), 0))

            BuiltinId.INTERVAL_END, BuiltinId.EDGE_V -> read(s, cellTag(arg(st, 1).toInt(), 1))

            BuiltinId.EDGE_W -> read(s, cellTag(arg(st, 1).toInt(), 2))

            BuiltinId.GRAPH_DEGREE -> {
                val g = arg(st, 2).toInt()
                val u = arg(st, 1).toInt()
                val obj = heap[g] as? HeapObject.GraphObj
                if (obj != null && u in 0 until obj.n) {
                    val adj = adjacencyEdges(g, obj)
                    for (p in obj.adjStart[u] until obj.adjStart[u + 1]) read(s, cellTag(g, adj[p]))
                } else {
                    readSize(s, g)
                }
            }

            BuiltinId.GRAPH_NEIGHBOR, BuiltinId.GRAPH_WEIGHT -> {
                val g = arg(st, 3).toInt()
                val u = arg(st, 2).toInt()
                val k = arg(st, 1).toInt()
                val obj = heap[g] as? HeapObject.GraphObj
                if (obj != null && u in 0 until obj.n && k in 0 until obj.degree(u)) {
                    read(s, cellTag(g, adjacencyEdges(g, obj)[obj.adjStart[u] + k]))
                } else {
                    readSize(s, g)
                }
            }

            BuiltinId.GRAPH_EDGE -> {
                val g = arg(st, 2).toInt()
                val i = arg(st, 1).toInt()
                if (inBounds(g, i)) read(s, cellTag(g, i)) else readSize(s, g)
                alloc(s)
            }

            BuiltinId.MAP_GET -> mapRead(s, arg(st, 3).toInt(), arg(st, 2).toInt())

            BuiltinId.MAP_CONTAINS -> mapRead(s, arg(st, 2).toInt(), arg(st, 1).toInt())

            BuiltinId.MAP_PUT -> {
                val m = arg(st, 3).toInt()
                val key = arg(st, 2).toInt()
                val value = arg(st, 1).toInt()
                val map = (heap[m] as? HeapObject.IntMapObj)?.map ?: return
                if (!map.containsKey(key)) {
                    readSize(s, m)
                    sizeTag[m] = s
                }
                val shadow = mapCells[m] ?: IntMapImpl().also { mapCells[m] = it }
                shadow.put(key, s)
                heapWrite(s, LOC_MAP, m, key, Bits.pack(key, value))
            }

            BuiltinId.SWAP -> {
                val h = arg(st, 3).toInt()
                val i = arg(st, 2).toInt()
                val j = arg(st, 1).toInt()
                if (inBounds(h, i) && inBounds(h, j)) {
                    read(s, cellTag(h, i))
                    read(s, cellTag(h, j))
                    writeCell(s, h, i)
                    writeCell(s, h, j)
                    heapWrite(s, LOC_ARRAY, h, i, elementAt(h, j))
                    heapWrite(s, LOC_ARRAY, h, j, elementAt(h, i))
                } else {
                    readSize(s, h)
                }
            }

            else -> Unit // scalar built-ins, guards, range intrinsics: their operands were read by the step's loads
        }
    }

    private fun mapRead(s: Int, m: Int, key: Int) {
        val t = mapCells.getOrNull(m)?.get(key, 0) ?: 0
        if (t != 0) read(s, t) else readSize(s, m)
    }

    private fun arg(st: VmState, k: Int): Long = st.stack[st.sp - k]

    private fun alloc(s: Int) {
        val h = heap.size
        ensureHandle(h)
        sizeTag[h] = s
        cellDefault[h] = s
        cells[h] = null
        mapCells[h] = null
        adjEdges[h] = null
    }

    private fun ensureHandle(h: Int) {
        if (h >= sizeTag.size) {
            val n = maxOf(h + 1, sizeTag.size * 2)
            sizeTag = sizeTag.copyOf(n)
            cellDefault = cellDefault.copyOf(n)
        }
        while (cells.size <= h) {
            cells.add(null)
            mapCells.add(null)
            adjEdges.add(null)
        }
    }

    private fun valid(h: Int): Boolean = h >= 0 && h < heap.size && h < cells.size

    private fun sizeOf(h: Int): Int = if (h >= 0 && h < heap.size) sizeOf(heap[h]) else 0

    private fun inBounds(h: Int, i: Int): Boolean = valid(h) && i >= 0 && i < sizeOf(heap[h])

    private fun cellTag(h: Int, i: Int): Int {
        if (!valid(h)) return 0
        val arr = cells[h]
        return if (arr != null && i >= 0 && i < arr.size) arr[i] else cellDefault[h]
    }

    private fun readSize(s: Int, h: Int) {
        if (valid(h)) read(s, sizeTag[h])
    }

    private fun readAll(s: Int, h: Int) {
        if (!valid(h)) return
        val n = sizeOf(heap[h])
        val arr = cells[h]
        if (arr == null) {
            read(s, cellDefault[h])
            return
        }
        for (i in 0 until minOf(n, arr.size)) read(s, arr[i])
        if (n > arr.size) read(s, cellDefault[h])
    }

    private fun writeCell(s: Int, h: Int, i: Int) {
        if (!valid(h) || i < 0) return
        var arr = cells[h]
        val need = maxOf(sizeOf(heap[h]), i + 1)
        if (arr == null || arr.size < need) {
            val grown = IntArray(maxOf(need, (arr?.size ?: 0) * 2))
            grown.fill(cellDefault[h])
            arr?.copyInto(grown)
            arr = grown
            cells[h] = grown
        }
        arr[i] = s
    }

    private fun writeAll(s: Int, h: Int) {
        if (!valid(h)) return
        cells[h] = null
        cellDefault[h] = s
    }

    private fun heapWrite(s: Int, cls: Long, h: Int, index: Int, value: Long) {
        addWrite(s, (cls shl 56) or (h.toLong() shl 24) or (index.toLong() and 0xFFFFFF), value, -1)
        mixWrite(s, mix(mix(cls, (h - stringCount).toLong()), index.toLong()), value)
    }

    private fun elementAt(h: Int, i: Int): Long = when (val obj = heap[h]) {
        is HeapObject.Ints -> obj.a[i].toLong()
        is HeapObject.Longs -> obj.a[i]
        is HeapObject.Bools -> if (obj.a[i]) 1L else 0L
        else -> 0L
    }

    private fun adjacencyEdges(h: Int, g: HeapObject.GraphObj): IntArray {
        adjEdges[h]?.let { return it }
        val out = IntArray(g.adjTo.size)
        val fill = g.adjStart.copyOf(g.n)
        for (i in 0 until g.m) {
            out[fill[g.eu[i]]++] = i
            if (!g.directed) out[fill[g.ev[i]]++] = i
        }
        adjEdges[h] = out
        return out
    }

    // ------------------------------------------------------------------ edges, writes, hashes

    private fun read(s: Int, tag: Int) {
        if (s <= 0 || tag == 0 || tag == s) return
        if (tag > 0) {
            if (markStep[tag] == s) return
            markStep[tag] = s
        } else {
            val id = -tag - 1
            if (markInput[id] == s) return
            markInput[id] = s
        }
        if (eCount == eFrom.size) {
            eFrom = eFrom.copyOf(eCount * 2)
            eTo = eTo.copyOf(eCount * 2)
        }
        eFrom[eCount] = s
        eTo[eCount] = tag
        eCount++
    }

    private fun addWrite(s: Int, loc: Long, value: Long, pc: Int) {
        if (s <= 0) return
        if (wCount == wStep.size) {
            val n = wCount * 2
            wStep = wStep.copyOf(n)
            wLoc = wLoc.copyOf(n)
            wVal = wVal.copyOf(n)
            wPc = wPc.copyOf(n)
        }
        wStep[wCount] = s
        wLoc[wCount] = loc
        wVal[wCount] = value
        wPc[wCount] = pc
        wCount++
    }

    private fun mixWrite(s: Int, key: Long, value: Long) {
        if (s > 0) whash[s] = mix(mix(whash[s], key), value)
    }

    /** A lane-independent value: primitives as they are, references by a hash of their canonical content. */
    private fun semantic(type: KiteType?, v: Long): Long = when (type) {
        null, KiteType.Int, KiteType.Long, KiteType.Boolean, KiteType.Char -> v

        KiteType.Unit -> 0L

        else -> try {
            StableHash.fnv64(ResultEncoder.encode(type, v, heap))
        } catch (e: RuntimeException) {
            v
        }
    }

    private fun growSteps() {
        val n = stepSite.size * 2
        stepSite = stepSite.copyOf(n)
        stepDepth = stepDepth.copyOf(n)
        ctrl = ctrl.copyOf(n)
        whash = whash.copyOf(n)
        markStep = markStep.copyOf(n)
    }

    private fun growPending() {
        val n = pKind.size * 2
        pKind = pKind.copyOf(n)
        pOwner = pOwner.copyOf(n)
        pA = pA.copyOf(n)
        pSlot = pSlot.copyOf(n)
        pPc = pPc.copyOf(n)
        pVal = pVal.copyOf(n)
        pKey = pKey.copyOf(n)
        pSem = pSem.copyOf(n)
    }

    companion object {
        /** Location classes of [RecordedWrite.location] (the top byte): as in the trace hash, plus [LOC_RETURN]. */
        const val LOC_LOCAL = 1L shl 56
        const val LOC_ARRAY = 2L
        const val LOC_LIST = 3L
        const val LOC_MAP = 4L
        const val LOC_BULK = 5L
        const val LOC_RETURN = 6L shl 56

        const val BULK_FILL = 1
        const val BULK_REVERSE = 2
        const val BULK_SORT = 3
        const val BULK_REMOVE_LAST = 4
        const val BULK_CLEAR = 5

        private const val INITIAL = 1024
        private const val P_READ = 0
        private const val P_WRITE = 1
        private const val P_DECIDE = 2
        private val RETURN_KEY = StableHash.fnv64("return")
        private val CMP_KINDS = CmpKind.entries
        private val HEAP_OPS = HeapOpKind.entries
        private val BUILTINS = BuiltinId.entries

        fun mix(h: Long, x: Long): Long {
            val z = (h xor x) * StableHash.PRIME
            return z xor (z ushr 29)
        }

        fun sizeOf(obj: HeapObject): Int = when (obj) {
            is HeapObject.Ints -> obj.a.size
            is HeapObject.Longs -> obj.a.size
            is HeapObject.Bools -> obj.a.size
            is HeapObject.ListObj -> obj.size
            is HeapObject.Str -> obj.value.length
            is HeapObject.IntMapObj -> obj.map.size
            is HeapObject.GraphObj -> obj.m
            is HeapObject.IntervalObj -> 2
            is HeapObject.EdgeObj -> 3
        }

        fun elementCount(value: ProbeValue): Int = when (value) {
            is ProbeValue.IntV, is ProbeValue.LongV, is ProbeValue.BoolV -> 0
            is ProbeValue.StrV -> value.value.length
            is ProbeValue.IntArrV -> value.values.size
            is ProbeValue.LongArrV -> value.values.size
            is ProbeValue.BoolArrV -> value.values.size
            is ProbeValue.IntervalsV -> value.items.size
            is ProbeValue.TreeV -> value.parent.size
            is ProbeValue.GraphV -> value.edges.size
        }
    }
}
