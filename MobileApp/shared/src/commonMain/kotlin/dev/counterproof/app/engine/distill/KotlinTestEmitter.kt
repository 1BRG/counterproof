package dev.counterproof.app.engine.distill

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeCodec.Tag
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.ResultValue
import dev.counterproof.app.engine.run.Canon
import dev.counterproof.app.engine.run.LaneRun
import dev.counterproof.app.engine.vm.TrapKind

/** What the accepted lane does on a probe: returns [result] or traps with [trap] (exactly one is set). */
data class ExpectedOutcome(val result: Canon?, val trap: TrapKind?) {
    init {
        require((result == null) != (trap == null)) { "exactly one of result and trap" }
    }

    companion object {
        fun of(run: LaneRun): ExpectedOutcome = run.trap?.let { ExpectedOutcome(null, it.kind) } ?: ExpectedOutcome(run.result, null)

        fun returns(bytes: ByteArray): ExpectedOutcome = ExpectedOutcome(Canon(bytes), null)

        fun throws(kind: TrapKind): ExpectedOutcome = ExpectedOutcome(null, kind)
    }
}

/** One emitted test: [name] is the ruling note or fault-family tag (null: `witnessNN`). */
data class EmittedTest(val name: String?, val probe: Probe, val expected: ExpectedOutcome)

/** A class ruled both acceptable: the representative and each block's outcome, emitted as a comment. */
data class OpenClauseNote(val probe: Probe, val outcomes: List<ExpectedOutcome>)

/** Everything one emitted file needs. [paramTypes] are the `solve` parameter types (they pick `IntArray` vs `List<Int>`). */
data class TestSuiteSpec(
    val caseId: String,
    val title: String,
    val paramTypes: List<KiteType>,
    val tests: List<EmittedTest>,
    val openClauses: List<OpenClauseNote> = emptyList(),
    val discriminatingProbes: Long,
    val seed: Long? = null,
    val function: String = "solve",
)

/**
 * Emits one `kotlin.test` source file per case (blueprint Section 4.5).
 *
 * | Element        | Rule                                                                                                |
 * | -------------- | --------------------------------------------------------------------------------------------------- |
 * | Class name     | PascalCase of the case title plus `DistilledTest`                                                   |
 * | Test name      | camelCase of the note; otherwise `witness01`, `witness02`, ...; made unique with a numeric suffix   |
 * | Arrays         | `intArrayOf(...)` (`longArrayOf`, `booleanArrayOf`) with `assertContentEquals`                      |
 * | Lists, records | `listOf(...)` (`emptyList<T>()`), `Interval(a, b)`, `Edge(u, v, w)`, with `assertEquals`             |
 * | Long, strings  | `L` suffix; escaped string and char literals                                                        |
 * | Traps          | `assertFailsWith<ArithmeticException>` (DivideByZero), `IndexOutOfBoundsException`, `IllegalStateException` (CheckFailed, ExplicitError), `IllegalArgumentException` (ContractViolation); cost traps become a comment |
 *
 * Classes ruled both acceptable follow as `// OPEN CLAUSE:` comments. Only the imports used are emitted.
 */
object KotlinTestEmitter {
    private const val INDENT = "    "

    fun emit(spec: TestSuiteSpec): String {
        val body = StringBuilder()
        val used = HashSet<String>() // emitted sorted
        val taken = HashSet<String>()
        var unnamed = 0
        var first = true
        fun separate() {
            if (!first) body.append('\n')
            first = false
        }
        for (test in spec.tests) {
            val name = testName(test.name, taken) { "witness" + (++unnamed).toString().padStart(2, '0') }
            val call = call(spec, test.probe)
            val trap = test.expected.trap
            separate()
            if (trap != null && exceptionOf(trap) == null) {
                body.append(INDENT).append("// ").append(name).append(": ").append(call).append(' ').append(costText(trap))
                    .append(" in the accepted lane; a cost is not asserted.\n")
                continue
            }
            used += "Test"
            body.append(INDENT).append("@Test\n")
            body.append(INDENT).append("fun ").append(name).append("() {\n")
            body.append(INDENT).append(INDENT)
            if (trap != null) {
                used += "assertFailsWith"
                body.append("assertFailsWith<").append(exceptionOf(trap)).append("> { ").append(call).append(" }")
            } else {
                val value = ResultValue.decode(test.expected.result!!.bytes)
                val assertion = if (value is ResultValue.ArrayR) "assertContentEquals" else "assertEquals"
                used += assertion
                body.append(assertion).append('(').append(literal(value)).append(", ").append(call).append(')')
            }
            body.append('\n').append(INDENT).append("}\n")
        }
        for (clause in spec.openClauses) {
            separate()
            body.append(INDENT).append("// OPEN CLAUSE: lanes disagree here and you ruled both acceptable.\n")
            body.append(INDENT).append("// ").append(call(spec, clause.probe)).append(" -> ")
                .append(clause.outcomes.joinToString("  or  ") { outcomeText(it) }).append('\n')
        }

        val out = StringBuilder()
        out.append("// Distilled by Counterproof from ").append(formatCount(spec.discriminatingProbes)).append(" discriminating probe")
            .append(if (spec.discriminatingProbes == 1L) "" else "s").append(". Case: ").append(spec.caseId).append('.')
        spec.seed?.let { out.append(" Seed: ").append(it).append('.') }
        out.append('\n')
        for (name in used.sorted()) out.append("import kotlin.test.").append(name).append('\n')
        out.append('\n')
        out.append("class ").append(className(spec.title)).append(" {\n")
        out.append(body)
        out.append("}\n")
        return out.toString()
    }

    /** `MergeIntervalsDistilledTest` for "Merge intervals"; a title starting with a digit gets a `Case` prefix. */
    fun className(title: String): String {
        val words = words(title)
        var base = words.joinToString("") { w -> w.replaceFirstChar { it.uppercaseChar() } }
        if (base.isEmpty() || base[0].isDigit()) base = "Case$base"
        return base + "DistilledTest"
    }

    /** camelCase of [note] (`touchingIntervalsMerge`), or [fallback]; unique among [taken] and never a keyword. */
    fun testName(note: String?, taken: MutableSet<String>, fallback: () -> String): String {
        val words = note?.let { words(it) }.orEmpty()
        var base = if (words.isEmpty()) {
            fallback()
        } else {
            words.mapIndexed { i, w -> if (i == 0) w.lowercase() else w.lowercase().replaceFirstChar { it.uppercaseChar() } }.joinToString("")
        }
        if (base[0].isDigit()) base = "test$base"
        if (base in KEYWORDS) base += "Case"
        var name = base
        var k = 2
        while (!taken.add(name)) name = base + k++
        return name
    }

    /** `4,112` */
    fun formatCount(n: Long): String {
        val digits = if (n < 0) (-n).toString() else n.toString()
        val sb = StringBuilder()
        for (i in digits.indices) {
            if (i > 0 && (digits.length - i) % 3 == 0) sb.append(',')
            sb.append(digits[i])
        }
        return if (n < 0) "-$sb" else sb.toString()
    }

    /** The Kotlin literal of probe value [value] passed as a parameter of Kite type [type]. */
    fun literal(value: ProbeValue, type: KiteType?): String = when (value) {
        is ProbeValue.IntV -> if (type == KiteType.Long) longLiteral(value.value.toLong()) else intLiteral(value.value)
        is ProbeValue.LongV -> longLiteral(value.value)
        is ProbeValue.BoolV -> value.value.toString()
        is ProbeValue.StrV -> stringLiteral(value.value)
        is ProbeValue.IntArrV -> if (type is KiteType.ListOf) list("Int", value.values.map(::intLiteral)) else call("intArrayOf", value.values.map(::intLiteral))
        is ProbeValue.LongArrV -> if (type is KiteType.ListOf) list("Long", value.values.map(::longLiteral)) else call("longArrayOf", value.values.map(::longLiteral))
        is ProbeValue.BoolArrV -> if (type is KiteType.ListOf) list("Boolean", value.values.map { it.toString() }) else call("booleanArrayOf", value.values.map { it.toString() })
        is ProbeValue.IntervalsV -> list("Interval", value.items.map { "Interval(${intLiteral(it.start)}, ${intLiteral(it.end)})" })
        is ProbeValue.TreeV -> call("intArrayOf", value.parent.map(::intLiteral))
        is ProbeValue.GraphV -> "Graph(${value.n}, directed = ${value.directed}, ${list("Edge", value.edges.map { "Edge(${intLiteral(it.u)}, ${intLiteral(it.v)}, ${intLiteral(it.w)})" })})"
    }

    /** The Kotlin literal of a result. */
    fun literal(value: ResultValue): String = when (value) {
        is ResultValue.IntR -> intLiteral(value.value)

        is ResultValue.LongR -> longLiteral(value.value)

        is ResultValue.BoolR -> value.value.toString()

        is ResultValue.CharR -> charLiteral(value.code)

        is ResultValue.StrR -> stringLiteral(value.value)

        ResultValue.UnitR -> "Unit"

        is ResultValue.IntervalR -> "Interval(${intLiteral(value.start)}, ${intLiteral(value.end)})"

        is ResultValue.EdgeR -> "Edge(${intLiteral(value.u)}, ${intLiteral(value.v)}, ${intLiteral(value.w)})"

        is ResultValue.ArrayR -> when (value.tag) {
            Tag.LONGS -> call("longArrayOf", value.items.map(::literal))
            Tag.BOOLS -> call("booleanArrayOf", value.items.map(::literal))
            Tag.INTERVALS -> list("Interval", value.items.map(::literal))
            else -> call("intArrayOf", value.items.map(::literal))
        }

        is ResultValue.ListR -> list(elementName(value.elementTag), value.items.map(::literal))

        is ResultValue.MapR -> if (value.entries.isEmpty()) "emptyMap<Int, Int>()" else call("mapOf", value.entries.map { "${intLiteral(it.first)} to ${intLiteral(it.second)}" })

        is ResultValue.GraphR -> "Graph(${value.n}, directed = ${value.directed}, ${list("Edge", value.edges.map(::literal))})"
    }

    /** A Kotlin string literal: quotes, backslashes, `$` and control characters escaped. */
    fun stringLiteral(s: String): String {
        val sb = StringBuilder(s.length + 2).append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '$' -> sb.append("\\$")
                else -> escapeCommon(c, sb)
            }
        }
        return sb.append('"').toString()
    }

    private fun charLiteral(code: Int): String {
        val sb = StringBuilder("'")
        when (val c = code.toChar()) {
            '\'' -> sb.append("\\'")
            '\\' -> sb.append("\\\\")
            else -> escapeCommon(c, sb)
        }
        return sb.append('\'').toString()
    }

    private fun escapeCommon(c: Char, sb: StringBuilder) {
        when {
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c == '\b' -> sb.append("\\b")
            c.code < 0x20 || c.code in 0x7F..0x9F || c.isSurrogate() -> sb.append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> sb.append(c)
        }
    }

    private fun intLiteral(v: Int): String = if (v == Int.MIN_VALUE) "Int.MIN_VALUE" else v.toString()

    private fun longLiteral(v: Long): String = if (v == Long.MIN_VALUE) "Long.MIN_VALUE" else "${v}L"

    private fun call(fn: String, args: List<String>): String = args.joinToString(", ", "$fn(", ")")

    private fun list(element: String, items: List<String>): String = if (items.isEmpty()) "emptyList<$element>()" else call("listOf", items)

    private fun elementName(tag: Int): String = when (tag) {
        Tag.LONG -> "Long"
        Tag.BOOL -> "Boolean"
        Tag.STR -> "String"
        Tag.INTERVAL -> "Interval"
        Tag.EDGE -> "Edge"
        else -> "Int"
    }

    private fun call(spec: TestSuiteSpec, probe: Probe): String = probe.values.mapIndexed { i, v -> literal(v, spec.paramTypes.getOrNull(i)) }.joinToString(", ", "${spec.function}(", ")")

    /** The exception a trap becomes in Kotlin, or null for a cost trap (out of fuel, stack or heap). */
    fun exceptionOf(kind: TrapKind): String? = when (kind) {
        TrapKind.DivideByZero -> "ArithmeticException"
        TrapKind.IndexOutOfBounds -> "IndexOutOfBoundsException"
        TrapKind.CheckFailed, TrapKind.ExplicitError -> "IllegalStateException"
        TrapKind.ContractViolation -> "IllegalArgumentException"
        TrapKind.OutOfFuel, TrapKind.StackOverflow, TrapKind.HeapLimit -> null
    }

    private fun costText(kind: TrapKind): String = when (kind) {
        TrapKind.OutOfFuel -> "runs out of fuel (OutOfFuel)"
        TrapKind.StackOverflow -> "overflows the stack (StackOverflow)"
        else -> "exceeds the heap limit (${kind.name})"
    }

    private fun outcomeText(outcome: ExpectedOutcome): String {
        val trap = outcome.trap ?: return literal(ResultValue.decode(outcome.result!!.bytes))
        return exceptionOf(trap)?.let { "throws $it" } ?: costText(trap)
    }

    private fun words(text: String): List<String> = text.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotEmpty() }

    private val KEYWORDS = setOf(
        "as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in", "interface", "is", "null", "object",
        "package", "return", "super", "this", "throw", "true", "try", "typealias", "typeof", "val", "var", "when", "while",
    )
}
