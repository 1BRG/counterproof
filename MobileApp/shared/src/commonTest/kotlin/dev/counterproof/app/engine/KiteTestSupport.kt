package dev.counterproof.app.engine

import dev.counterproof.app.engine.kite.CompileResult
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.RunResult
import dev.counterproof.app.engine.vm.Vm
import kotlin.test.fail

/** Shared helpers for compiler and VM tests. */
object KiteTestSupport {
    fun compileOk(source: String): CompileResult.Success = when (val r = Kite.compile(source.trimIndent())) {
        is CompileResult.Success -> r
        is CompileResult.Failure -> fail("Expected the program to compile, got: ${r.diagnostics.joinToString { "${it.span.line}:${it.span.column} ${it.message}" }}")
    }

    fun chunk(source: String): Chunk = compileOk(source).chunk

    fun run(source: String, vararg values: ProbeValue, config: RunConfig = RunConfig.Standard, function: String = "solve"): RunResult = Vm(chunk(source)).run(Probe(values.toList()), config, function)

    /** The rendered result (`3`, `[1, 2]`, `"ab"`, ...) or `trap <Kind>`. */
    fun eval(source: String, vararg values: ProbeValue): String = run(source, *values).valueText

    fun int(v: Int) = ProbeValue.IntV(v)

    fun long(v: Long) = ProbeValue.LongV(v)

    fun bool(v: Boolean) = ProbeValue.BoolV(v)

    fun str(v: String) = ProbeValue.StrV(v)

    fun ints(vararg v: Int) = ProbeValue.IntArrV(v.toList())

    fun longs(vararg v: Long) = ProbeValue.LongArrV(v.toList())

    fun intervals(vararg v: Pair<Int, Int>) = ProbeValue.IntervalsV(v.map { IntervalV(it.first, it.second) })

    fun graph(n: Int, directed: Boolean, vararg edges: Triple<Int, Int, Int>) = ProbeValue.GraphV(n, edges.map { EdgeV(it.first, it.second, it.third) }, directed)

    /** The blueprint's `longest-run` Suspect lane (Section 3.1). */
    val LONGEST_RUN = """
        fun solve(a: IntArray): Int {
            var best = 1
            var run = 1
            for (i in 1 until a.size) {
                if (a[i] >= a[i - 1]) {
                    run++
                } else {
                    run = 1
                }
                best = maxOf(best, run)
            }
            return best
        }
    """.trimIndent()
}
