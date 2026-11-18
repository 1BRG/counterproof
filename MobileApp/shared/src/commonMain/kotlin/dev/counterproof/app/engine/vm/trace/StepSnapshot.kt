package dev.counterproof.app.engine.vm.trace

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.elementType
import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.kite.compile.LocalInfo
import dev.counterproof.app.engine.kite.compile.Op
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.slice.WatchRef
import dev.counterproof.app.engine.util.Bits
import dev.counterproof.app.engine.vm.HeapObject
import dev.counterproof.app.engine.vm.ResultEncoder
import dev.counterproof.app.engine.vm.TrapInfo
import dev.counterproof.app.engine.vm.VmState

/** A named local of the snapshot's frame. [written] is true when the statement of this step stored to it. */
data class LocalValue(
    val name: String,
    val slot: Int,
    val type: KiteType,
    val rawValue: Long,
    val formatted: String,
    val written: Boolean,
)

/** One location the step wrote: `mid`, `a[3]`, `counts[7]`, `return`; [formatted] is the value it wrote. */
data class WrittenValue(val label: String, val formatted: String)

/**
 * The state of a recorded run at the end of statement [step] (blueprint Section 3.2): every instruction of that
 * statement has run and the next statement has not started. Step 0 is the state before the first statement.
 *
 * [siteId], [line] and [functionName] describe statement [step]; [locals] and [depth] are its frame (a statement that
 * called a helper is shown before the helper's first statement: the helper's steps follow it). [writes] lists what the
 * statement wrote, with the stored values. [trap] is set when the run trapped during this step (the state is then the
 * state at the trap); [returnValue] when the step is a `return` about to hand its value back.
 *
 * A snapshot owns its copy of the state; [inspect] and [resolve] read it.
 */
class StepSnapshot internal constructor(
    val step: Long,
    val siteId: Int,
    val line: Int,
    val functionName: String,
    val depth: Int,
    val locals: List<LocalValue>,
    val writes: List<WrittenValue>,
    val callStack: List<String>,
    val trap: TrapInfo?,
    val returnValue: String?,
    private val state: VmState,
    private val chunk: Chunk,
    private val frameLocals: List<LocalInfo>,
) {
    fun local(name: String): LocalValue? = locals.firstOrNull { it.name == name }

    /**
     * Formats a watch expression over this state: a local (`best`), an index (`a[3]`, `a[i]`, `counts[k]` on an
     * `IntMap`, `s[0]`), a member (`a.size`, `s.length`, `iv.start`, `e.w`, `g.n`, `xs.lastIndex`), or a chain of
     * them (`xs[i].start`). Null when the expression does not name a value here (unknown name, index out of bounds).
     */
    fun inspect(expression: String): String? = evaluate(expression)?.let { ValueFormat.format(it.type, it.raw, state) }

    /** The writable location an expression names (a local or an array / list / map cell), for what-if forks. */
    fun resolve(expression: String): WatchRef? {
        val path = WatchPath.parse(expression) ?: return null
        val local = frameLocals.firstOrNull { it.name == path.root } ?: return null
        if (path.steps.isEmpty()) return WatchRef.Local(local.slot, local.name)
        val parent = evaluatePath(WatchPath(path.root, path.steps.dropLast(1))) ?: return null
        val last = path.steps.last() as? WatchPath.Step.Index ?: return null
        val index = indexValue(last) ?: return null
        val h = parent.raw.toInt()
        if (h < 0 || h >= state.heap.size) return null
        return when (state.heap[h]) {
            is HeapObject.Ints, is HeapObject.Longs, is HeapObject.Bools, is HeapObject.ListObj ->
                if (index in 0 until cellCount(h)) WatchRef.HeapCell(h, index.toInt(), expression.trim()) else null

            is HeapObject.IntMapObj -> WatchRef.HeapCell(h, index.toInt(), expression.trim())

            else -> null
        }
    }

    private fun evaluate(expression: String): Typed? = WatchPath.parse(expression)?.let { evaluatePath(it) }

    private fun evaluatePath(path: WatchPath): Typed? {
        val root = locals.firstOrNull { it.name == path.root } ?: return null
        var cur = Typed(root.type, root.rawValue)
        for (step in path.steps) cur = apply(cur, step) ?: return null
        return cur
    }

    private fun apply(v: Typed, step: WatchPath.Step): Typed? {
        val type = v.type
        val h = v.raw.toInt()
        if (type in PRIMITIVES || h < 0 || h >= state.heap.size) return null
        val obj = state.heap[h]
        return when (step) {
            is WatchPath.Step.Index -> {
                val i = indexValue(step) ?: return null
                when (obj) {
                    is HeapObject.Ints -> obj.a.getOrNull(i.toInt())?.let { Typed(KiteType.Int, it.toLong()) }
                    is HeapObject.Longs -> obj.a.getOrNull(i.toInt())?.let { Typed(KiteType.Long, it) }
                    is HeapObject.Bools -> obj.a.getOrNull(i.toInt())?.let { Typed(KiteType.Boolean, if (it) 1L else 0L) }
                    is HeapObject.Str -> obj.value.getOrNull(i.toInt())?.let { Typed(KiteType.Char, it.code.toLong()) }
                    is HeapObject.ListObj -> if (i in 0 until obj.size) Typed(type.elementType() ?: KiteType.Long, obj.data[i.toInt()]) else null
                    is HeapObject.IntMapObj -> if (obj.map.containsKey(i.toInt())) Typed(KiteType.Int, obj.map.get(i.toInt(), 0).toLong()) else null
                    else -> null
                }
            }

            is WatchPath.Step.Member -> {
                val r: Int? = when (step.name) {
                    "size" -> DepRecorder.sizeOf(obj).takeIf { obj !is HeapObject.Str && obj !is HeapObject.GraphObj }
                    "length" -> (obj as? HeapObject.Str)?.value?.length
                    "lastIndex" -> (DepRecorder.sizeOf(obj) - 1).takeIf { obj !is HeapObject.Str }
                    "start" -> (obj as? HeapObject.IntervalObj)?.start
                    "end" -> (obj as? HeapObject.IntervalObj)?.end
                    "u" -> (obj as? HeapObject.EdgeObj)?.u
                    "v" -> (obj as? HeapObject.EdgeObj)?.v
                    "w" -> (obj as? HeapObject.EdgeObj)?.w
                    "n" -> (obj as? HeapObject.GraphObj)?.n
                    "m" -> (obj as? HeapObject.GraphObj)?.m
                    else -> null
                }
                r?.let { Typed(KiteType.Int, it.toLong()) }
            }
        }
    }

    private fun indexValue(step: WatchPath.Step.Index): Long? = step.literal ?: step.name?.let { n -> locals.firstOrNull { it.name == n }?.rawValue }

    private fun cellCount(h: Int): Long = DepRecorder.sizeOf(state.heap[h]).toLong()

    private class Typed(val type: KiteType, val raw: Long)

    override fun toString(): String = "StepSnapshot(step=$step, line=$line, $functionName, ${locals.joinToString { "${it.name}=${it.formatted}" }})"

    internal companion object {
        val PRIMITIVES = setOf(KiteType.Int, KiteType.Long, KiteType.Boolean, KiteType.Char, KiteType.Unit)

        /** Builds the snapshot of [step] from a paused (or trapped) [state]. */
        fun of(
            step: Long,
            chunk: Chunk,
            flow: ChunkFlow,
            state: VmState,
            trace: ForensicTrace,
            trap: TrapInfo?,
            pausedPc: Int,
        ): StepSnapshot {
            val k = step.toInt()
            val siteId = if (k >= 1) trace.siteAt[k - 1] else -1
            val site = chunk.sites.getOrNull(siteId)
            val wantDepth = if (k >= 1) trace.depthAt[k - 1] else 1
            val d = wantDepth.coerceAtMost(state.depth)
            if (d < 1) {
                return StepSnapshot(step, siteId, site?.line ?: 0, site?.let { chunk.functions[it.function].name } ?: "", 0, emptyList(), emptyList(), emptyList(), trap, null, state, chunk, emptyList())
            }
            val fn = state.frameFunction[d]
            val framePc = if (d == state.depth) pausedPc else state.frameReturnPc[d + 1] - Op.WIDTH
            val base = state.frameBase[d]
            val writes = trace.writesOf(k)
            val writtenSlots = writes.filter { it.locationClass == (DepRecorder.LOC_LOCAL ushr 56).toInt() }.map { it.slot }.toSet()
            val infos = flow.localsAt(fn, framePc)
            val locals = infos.map { info ->
                val type = info.type ?: KiteType.Long
                val raw = state.stack[base + info.slot]
                LocalValue(info.name, info.slot, type, raw, ValueFormat.format(type, raw, state), info.slot in writtenSlots)
            }
            val labels = WriteLabeler(chunk, flow, state, locals, fn)
            val written = writes.map { labels.describe(it) }
            val returnValue = if (d == state.depth && trap == null && chunk.code[pausedPc] == Op.RETURN && chunk.code[pausedPc + 1] == 1 && state.sp > 0) {
                ValueFormat.format(chunk.functions[fn].returnType, state.stack[state.sp - 1], state)
            } else {
                null
            }
            val callStack = (1..state.depth).map { chunk.functions[state.frameFunction[it]].name }
            return StepSnapshot(step, siteId, site?.line ?: 0, chunk.functions[fn].name, d, locals, written, callStack, trap, returnValue, state, chunk, infos)
        }
    }
}

/** Names what a recorded write touched, using the locals of the snapshot's frame. */
internal class WriteLabeler(private val chunk: Chunk, private val flow: ChunkFlow, private val state: VmState, private val locals: List<LocalValue>, private val fn: Int) {
    fun describe(w: RecordedWrite): WrittenValue {
        val cls = w.locationClass.toLong()
        return when {
            w.location == DepRecorder.LOC_RETURN -> WrittenValue("return", ValueFormat.format(chunk.functions[fn].returnType, w.value, state))

            cls == (DepRecorder.LOC_LOCAL ushr 56) -> {
                val info = if (w.pc >= 0) flow.localStoredAt(flow.functionOf(w.pc), w.slot, w.pc) else null
                WrittenValue(info?.name ?: "slot ${w.slot}", ValueFormat.format(info?.type, w.value, state))
            }

            else -> {
                val h = w.handle
                val owner = locals.firstOrNull { it.type !in StepSnapshot.PRIMITIVES && it.rawValue == h.toLong() }
                val name = owner?.name ?: "heap#${h - chunk.strings.size}"
                when (cls) {
                    DepRecorder.LOC_MAP -> WrittenValue("$name[${Bits.hi(w.value)}]", Bits.lo(w.value).toString())

                    DepRecorder.LOC_BULK -> WrittenValue(name, ValueFormat.format(owner?.type, h.toLong(), state))

                    else -> {
                        val element = owner?.type?.elementType() ?: when (state.heap.getOrNull(h)) {
                            is HeapObject.Bools -> KiteType.Boolean
                            is HeapObject.Longs -> KiteType.Long
                            else -> KiteType.Int
                        }
                        WrittenValue("$name[${w.index}]", ValueFormat.format(element, w.value, state))
                    }
                }
            }
        }
    }
}

private fun dev.counterproof.app.engine.vm.Heap.getOrNull(h: Int): HeapObject? = if (h in 0 until size) this[h] else null

/** Formats slot values by static type: `3`, `true`, `'c'`, `"ab"`, `[1, 2]`, `Interval(1, 3)`, `{1=2}`. */
internal object ValueFormat {
    fun format(type: KiteType?, raw: Long, state: VmState): String = when (type) {
        null, KiteType.Int, KiteType.Long -> raw.toString()

        KiteType.Boolean -> (raw != 0L).toString()

        KiteType.Char -> "'${raw.toInt().toChar()}'"

        KiteType.Unit -> "Unit"

        else -> try {
            ProbeCodec.render(ResultEncoder.encode(type, raw, state.heap))
        } catch (e: RuntimeException) {
            "#$raw"
        }
    }
}

/** A parsed watch expression: a root name followed by `[index]` and `.member` steps. */
internal class WatchPath(val root: String, val steps: List<Step>) {
    sealed interface Step {
        class Index(val literal: Long?, val name: String?) : Step

        class Member(val name: String) : Step
    }

    companion object {
        fun parse(text: String): WatchPath? {
            val s = text.trim()
            var i = 0
            fun ident(): String? {
                val start = i
                if (i < s.length && (s[i].isAsciiLetter() || s[i] == '_')) i++ else return null
                while (i < s.length && (s[i].isAsciiLetter() || s[i].isAsciiDigit() || s[i] == '_')) i++
                return s.substring(start, i)
            }
            fun skipSpaces() {
                while (i < s.length && s[i] == ' ') i++
            }
            val root = ident() ?: return null
            val steps = ArrayList<Step>()
            while (true) {
                skipSpaces()
                if (i >= s.length) break
                when (s[i]) {
                    '[' -> {
                        i++
                        skipSpaces()
                        val step = if (i < s.length && (s[i] == '-' || s[i].isAsciiDigit())) {
                            val start = i
                            if (s[i] == '-') i++
                            while (i < s.length && s[i].isAsciiDigit()) i++
                            Step.Index(s.substring(start, i).toLongOrNull() ?: return null, null)
                        } else {
                            Step.Index(null, ident() ?: return null)
                        }
                        skipSpaces()
                        if (i >= s.length || s[i] != ']') return null
                        i++
                        steps += step
                    }

                    '.' -> {
                        i++
                        steps += Step.Member(ident() ?: return null)
                    }

                    else -> return null
                }
            }
            return WatchPath(root, steps)
        }

        private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

        private fun Char.isAsciiDigit() = this in '0'..'9'
    }
}
