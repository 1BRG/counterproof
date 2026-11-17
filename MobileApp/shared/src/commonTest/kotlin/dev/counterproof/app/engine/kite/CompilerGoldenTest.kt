package dev.counterproof.app.engine.kite

import dev.counterproof.app.engine.KiteTestSupport
import dev.counterproof.app.engine.KiteTestSupport.LONGEST_RUN
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.forEachStmt
import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.kite.compile.CmpKind
import dev.counterproof.app.engine.kite.compile.Disassembler
import dev.counterproof.app.engine.kite.compile.Instr
import dev.counterproof.app.engine.kite.compile.Op
import dev.counterproof.app.engine.kite.sema.AtomKind
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CompilerGoldenTest {
    private val recursion = """
        fun fib(n: Int): Int {
            if (n < 2) return n
            return fib(n - 1) + fib(n - 2)
        }
        fun solve(n: Int): Int {
            return fib(n)
        }
    """

    private val loops = """
        fun solve(a: IntArray): Int {
            var s = 0
            for (i in 0..3) s += i
            for (i in 0 until a.size step 2) {
                if (i == 2) continue
                s += a[i]
            }
            for (i in 10 downTo 0 step 3) {
                if (i < 4) break
                s += i
            }
            for (x in a) s += x
            for (i in a.indices) s -= i
            return s
        }
    """

    private val whenStmt = """
        fun solve(x: Int, name: String): Int {
            var r = 0
            when (x) {
                1, 2 -> r = 10
                Int.MAX_VALUE -> r = 20
                else -> r = -1
            }
            when (name) {
                "a" -> r += 1
            }
            return r
        }
    """

    private val logic = """
        fun lo(): Int {
            return 1
        }
        fun hi(): Int {
            return 10
        }
        fun solve(a: Int, b: Int): Boolean {
            if (a > 0 && b > 0 || a == b) return true
            val flag = a in lo()..hi()
            return !flag || b !in 3..4
        }
    """

    private val target = """
        fun solve(a: IntArray): Int {
            //@target a.size > 3 && a[0] == 7
            return a.size
        }
    """

    private val all = listOf(LONGEST_RUN, recursion, loops, whenStmt, logic, target)

    @Test
    fun longestRunDisassemblyIsGolden() {
        assertEquals(LONGEST_RUN_GOLDEN.trim(), Disassembler.disassemble(KiteTestSupport.chunk(LONGEST_RUN)).trim())
    }

    @Test
    fun compilationIsDeterministic() {
        for (source in all) {
            val a = KiteTestSupport.chunk(source)
            val b = KiteTestSupport.chunk(source)
            assertEquals(Disassembler.disassemble(a), Disassembler.disassemble(b))
            assertContentEquals(a.code, b.code)
            assertContentEquals(a.constants, b.constants)
        }
    }

    @Test
    fun everyStatementGetsOneSiteInSourceOrder() {
        for (source in all) {
            val compiled = KiteTestSupport.compileOk(source)
            val statements = mutableListOf<Stmt>()
            compiled.checked.program.functions.forEach { f -> forEachStmt(f.body) { statements += it } }
            val chunk = compiled.chunk
            assertEquals(statements.size, chunk.sites.size)
            assertEquals(statements.map { it.span.line }, chunk.sites.map { it.line })
            chunk.sites.forEachIndexed { i, s -> assertEquals(i, s.siteId) }
            val stepped = chunk.instructions.filterIsInstance<Instr.Step>().map { it.siteId }.toSet()
            assertEquals(chunk.sites.indices.toSet(), stepped, "every site has a Step")
        }
    }

    @Test
    fun atomSitesAreRemappedToStatementSites() {
        for (source in all) {
            val compiled = KiteTestSupport.compileOk(source)
            val chunk = compiled.chunk
            assertEquals(compiled.checked.atoms.size, chunk.atoms.size)
            for (atom in chunk.atoms) {
                assertTrue(atom.siteId in chunk.sites.indices, "atom ${atom.atomId} site ${atom.siteId}")
            }
        }
        val logicChunk = KiteTestSupport.chunk(logic)
        // a > 0, b > 0, a == b belong to the `if`; the two `in` atoms to `val flag`; the `!in` atoms to `return`.
        val kinds = logicChunk.atoms.map { logicChunk.sites[it.siteId].kind }
        assertEquals(listOf("if", "if", "if", "vardecl", "vardecl", "return", "return", "return"), kinds)
    }

    @Test
    fun everyAtomIsDecidedByExactlyOneInstruction() {
        for (source in all) {
            val chunk = KiteTestSupport.chunk(source)
            val decided = chunk.instructions.mapNotNull {
                when (it) {
                    is Instr.Compare -> it.atomId.takeIf { id -> id >= 0 }
                    is Instr.BoolAtom -> it.atomId
                    else -> null
                }
            }
            assertEquals(chunk.atoms.indices.toList(), decided.sorted(), "atoms decided in $source")
        }
    }

    @Test
    fun forLoopsTestTheirRangeOnceWithTheLoopAtom() {
        val chunk = KiteTestSupport.chunk(loops)
        val forAtoms = chunk.atoms.filter { chunk.sites[it.siteId].kind == "for" }
        assertEquals(listOf(AtomKind.LE, AtomKind.LT, AtomKind.GE, AtomKind.GT, AtomKind.GT), forAtoms.map { it.kind })
        assertEquals(listOf("0 <= 3", "0 < a.size", "10 >= 0", "a.size > 0", "a.size > 0"), forAtoms.map { it.text })
        val cmpKinds = forAtoms.map { atom -> chunk.instructions.filterIsInstance<Instr.Compare>().single { it.atomId == atom.atomId }.kind }
        assertEquals(listOf(CmpKind.LE, CmpKind.LT, CmpKind.GE, CmpKind.GT, CmpKind.GT), cmpKinds)
    }

    @Test
    fun inRangeEvaluatesEachBoundOnce() {
        val chunk = KiteTestSupport.chunk(logic)
        val calls = chunk.instructions.filterIsInstance<Instr.Call>().map { chunk.functions[it.function].name }
        assertEquals(listOf("lo", "hi"), calls)
        val inAtoms = chunk.atoms.filter { it.text.startsWith("a >=") || it.text.startsWith("a <=") }
        assertEquals(listOf("a >= lo()", "a <= hi()"), inAtoms.map { it.text })
    }

    @Test
    fun whenConstantsCompareAgainstTheSubject() {
        val chunk = KiteTestSupport.chunk(whenStmt)
        val compares = chunk.instructions.filterIsInstance<Instr.Compare>().filter { it.atomId >= 0 }
        assertEquals(listOf(CmpKind.EQ, CmpKind.EQ, CmpKind.EQ, CmpKind.STR_EQ), compares.map { it.kind })
        assertEquals(listOf("x == 1", "x == 2", "x == Int.MAX_VALUE", "name == \"a\""), chunk.atoms.map { it.text })
        assertTrue(chunk.instructions.contains(Instr.Const(Int.MAX_VALUE.toLong())))
    }

    @Test
    fun targetGhostIsWrappedInGhostMode() {
        val chunk = KiteTestSupport.chunk(target)
        val enterAt = chunk.instructions.indexOfFirst { it is Instr.Ghost && it.enter }
        val exitAt = chunk.instructions.indexOfFirst { it is Instr.Ghost && !it.enter }
        assertTrue(enterAt in 0 until exitAt)
        assertEquals(exitAt + 1, assertIs<Instr.Ghost>(chunk.instructions[enterAt]).exit)
        assertIs<Instr.Step>(chunk.instructions[enterAt + 1])
        assertEquals(Instr.Pop, chunk.instructions[exitAt - 1])
        assertEquals("target", chunk.sites[0].kind)
        assertTrue(chunk.atoms.all { it.siteId == 0 })
    }

    @Test
    fun loweredCodeMirrorsInstructions() {
        for (source in all) {
            val chunk = KiteTestSupport.chunk(source)
            assertEquals(chunk.instructions.size * Op.WIDTH, chunk.code.size)
            chunk.instructions.forEachIndexed { i, ins ->
                val op = chunk.code[i * Op.WIDTH]
                when (ins) {
                    is Instr.Jump -> {
                        assertTrue(op == Op.JUMP || op == Op.JUMP_TRUE || op == Op.JUMP_FALSE)
                        assertEquals(ins.target * Op.WIDTH, chunk.code[i * Op.WIDTH + 1])
                        assertTrue(ins.target in 0..chunk.instructions.size)
                    }

                    is Instr.Step -> assertEquals(Op.STEP, op)

                    is Instr.Const -> assertEquals(ins.value, chunk.constants[chunk.code[i * Op.WIDTH + 1]])

                    else -> Unit
                }
            }
        }
    }

    @Test
    fun functionsRecordSignaturesAndLocals() {
        val chunk: Chunk = KiteTestSupport.chunk(LONGEST_RUN)
        val solve = chunk.function("solve")!!
        assertEquals(1, solve.paramCount)
        assertEquals(listOf("a", "best", "run", "i"), solve.locals.map { it.name })
        assertTrue(solve.localCount >= 4)
        for (l in solve.locals) assertTrue(l.startPc <= l.endPc)
    }

    private companion object {
        const val LONGEST_RUN_GOLDEN = """
; vm 1, 62 instructions, 8 sites, 2 atoms
fun solve(a: IntArray): Int  ; locals=7
  0000  step #0
  0001  const 1
  0002  store 1
  0003  step #1
  0004  const 1
  0005  store 2
  0006  step #2
  0007  const 1
  0008  store 3
  0009  load 0
  0010  bi size/1
  0011  store 4
  0012  const 1
  0013  store 5
  0014  load 3
  0015  load 4
  0016  load 5
  0017  bi range_last_until/3
  0018  store 6
  0019  load 3
  0020  load 4
  0021  cmp < @0
  0022  jumpf -> 0058
  0023  step #3
  0024  load 0
  0025  load 3
  0026  heap array_get
  0027  load 0
  0028  load 3
  0029  const 1
  0030  arith -
  0031  heap array_get
  0032  cmp >= @1
  0033  jumpf -> 0040
  0034  step #4
  0035  load 2
  0036  const 1
  0037  arith +
  0038  store 2
  0039  jump -> 0043
  0040  step #5
  0041  const 1
  0042  store 2
  0043  step #6
  0044  load 1
  0045  load 2
  0046  bi max_int/2
  0047  store 1
  0048  load 3
  0049  load 6
  0050  cmp ==
  0051  jumpt -> 0058
  0052  load 3
  0053  load 5
  0054  arith +
  0055  store 3
  0056  step #2
  0057  jump -> 0023
  0058  step #7
  0059  load 1
  0060  ret
  0061  trap ExplicitError "Function 'solve' ended without returning a value"
sites:
  #0 solve 2:5 vardecl var best = 1  fp=0280611957945107
  #1 solve 3:5 vardecl var run = 1  fp=e30eafb62b5dfeb2
  #2 solve 4:5 for for (i in 1 until a.size)  fp=c4e9f43338be599f
  #3 solve 5:9 if if (a[i] >= a[i - 1])  fp=ee68a9d7e15ae791
  #4 solve 6:13 incdec run++  fp=94201acc8db4826a
  #5 solve 8:13 assign run = 1  fp=423da838e3b66f79
  #6 solve 10:9 assign best = maxOf(best, run)  fp=dedf0a2343de3edc
  #7 solve 12:5 return return best  fp=4f1dfde417f6237b
atoms:
  @0 site=#2 LT 1 < a.size
  @1 site=#3 GE a[i] >= a[i - 1]
"""
    }
}
