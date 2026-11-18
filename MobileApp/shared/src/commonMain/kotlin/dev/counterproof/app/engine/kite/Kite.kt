package dev.counterproof.app.engine.kite

import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.Program
import dev.counterproof.app.engine.kite.compile.Chunk
import dev.counterproof.app.engine.kite.compile.Compiler
import dev.counterproof.app.engine.kite.lex.Lexer
import dev.counterproof.app.engine.kite.parse.Parser
import dev.counterproof.app.engine.kite.sema.AtomInfo
import dev.counterproof.app.engine.kite.sema.Diagnostic
import dev.counterproof.app.engine.kite.sema.GateAnalyzer
import dev.counterproof.app.engine.kite.sema.Purity
import dev.counterproof.app.engine.kite.sema.Resolver
import dev.counterproof.app.engine.kite.sema.TypeChecker
import dev.counterproof.app.engine.proximity.ChainTable

/**
 * The output of the Kite front end, ready for the Epic 2 bytecode compiler.
 *
 * - [exprTypes]: node id of every expression to its type (see `TypeCheckResult` for the two exceptions).
 * - [atoms] / [nodeAtoms]: the numbered atomic conditions and the node ids that evaluate them.
 * - [bindings]: node id of every variable reference to its declaration id ([dev.counterproof.app.engine.kite.ast.Param],
 *   `Stmt.VarDecl` or `Stmt.For`), and of every user-function call to that function's id.
 * - [chains]: the compile-time gate chains (blueprint Section 4.1), keyed by AST node ids.
 */
data class CheckedProgram(
    val program: Program,
    val exprTypes: Map<Int, KiteType>,
    val atoms: List<AtomInfo>,
    val nodeAtoms: Map<Int, List<Int>>,
    val bindings: Map<Int, Int> = emptyMap(),
    val chains: ChainTable = ChainTable.Empty,
)

sealed interface CheckResult {
    data class Success(val checked: CheckedProgram) : CheckResult

    /** Non-empty diagnostics of the first failing stage (lex, parse, resolve, type check, write effects: [Purity]). */
    data class Failure(val diagnostics: List<Diagnostic>) : CheckResult
}

sealed interface CompileResult {
    data class Success(val chunk: Chunk, val checked: CheckedProgram) : CompileResult

    /** The front-end diagnostics; a checked program always compiles. */
    data class Failure(val diagnostics: List<Diagnostic>) : CompileResult
}

object Kite {
    /** Bump on any change to VM semantics or instruction costs (then re-run GoldenHashWriter and re-seal capsules). */
    const val VM_VERSION: Int = 1

    /** Lexes, parses, resolves, type-checks, effect-checks (contract and `//@target` purity) and gate-analyzes [source]. */
    fun check(source: String): CheckResult {
        val lexed = Lexer(source).tokenize()
        if (lexed.diagnostics.isNotEmpty()) return CheckResult.Failure(lexed.diagnostics)
        val parsed = Parser.parseTokens(lexed.tokens)
        val program = parsed.program ?: return CheckResult.Failure(parsed.diagnostics)
        val resolved = Resolver(program).resolve()
        if (resolved.diagnostics.isNotEmpty()) return CheckResult.Failure(resolved.diagnostics)
        val typed = TypeChecker(program, resolved.resolution).check()
        if (typed.diagnostics.isNotEmpty()) return CheckResult.Failure(typed.diagnostics)
        val purity = Purity(program, resolved.resolution).check()
        if (purity.isNotEmpty()) return CheckResult.Failure(purity)
        val gates = GateAnalyzer.analyze(program, typed.exprTypes, resolved.resolution.bindings)
        return CheckResult.Success(
            CheckedProgram(program, typed.exprTypes, gates.atoms, gates.nodeAtoms, resolved.resolution.bindings, gates.chains),
        )
    }

    /** [check]s [source], then compiles it to a [Chunk]. */
    fun compile(source: String): CompileResult = when (val checked = check(source)) {
        is CheckResult.Success -> CompileResult.Success(Compiler.compile(checked.checked), checked.checked)
        is CheckResult.Failure -> CompileResult.Failure(checked.diagnostics)
    }
}
