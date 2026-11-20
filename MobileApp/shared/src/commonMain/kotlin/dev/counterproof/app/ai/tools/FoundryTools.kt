package dev.counterproof.app.ai.tools

import ai.koog.agents.core.tools.ToolRegistry
import dev.counterproof.app.ai.workspace.AgentWorkspace
import dev.counterproof.app.ai.workspace.Deidentifier
import dev.counterproof.app.engine.casefile.CaseCompiler
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.LaneManifest
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.kite.CompileResult
import dev.counterproof.app.engine.kite.ast.FunDecl
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.sema.Diagnostic
import dev.counterproof.app.engine.kite.sema.Purity

/**
 * The Foundry's five tools over one workspace (blueprint Section 6.2), in the order the prompt introduces them:
 * `read_case`, `compile_kite`, `check_contract`, `run_probe`, `submit_variant`.
 */
fun foundryTools(ws: AgentWorkspace): ToolRegistry = ToolRegistry {
    tool(ReadCaseTool(ws))
    tool(CompileKiteTool(ws))
    tool(CheckContractTool(ws))
    tool(RunProbeTool(ws))
    tool(SubmitVariantTool(ws))
}

/** A Foundry candidate checked by [FoundrySupport.candidate]: its `solve`, or an `ERROR:` message for the model. */
internal sealed interface FoundryCandidate {
    data class Ok(val source: String, val solve: FunDecl, val signature: String) : FoundryCandidate {
        val returnType: KiteType get() = solve.returnType
    }

    data class Error(val message: String) : FoundryCandidate
}

/** What `compile_kite` and `submit_variant` share: compiling a candidate, the signature rules and the draft cases. */
internal object FoundrySupport {
    const val MAX_DIAGNOSTICS = 10

    /**
     * Compiles [source] through the engine facade and checks its `solve` against the case: it exists, takes the
     * contract's parameter types in order, returns a value, and returns the type every variant shares (the requested
     * one, else the first accepted variant's). Diagnostics are `line:col message`, at most [MAX_DIAGNOSTICS].
     */
    fun candidate(ws: AgentWorkspace, source: String): FoundryCandidate {
        val checked = when (val result = ws.engine.compileKite(source)) {
            is CompileResult.Failure -> return FoundryCandidate.Error(diagnostics(result.diagnostics))
            is CompileResult.Success -> result.checked
        }
        val expectedSignature = ToolJson.expectedSignature(ws)
        val solve = checked.program.functions.firstOrNull { it.name == CaseCompiler.SOLVE }
            ?: return FoundryCandidate.Error("${AgentWorkspace.ERROR_PREFIX}1:1 define $expectedSignature")
        val at = "${solve.span.line}:${solve.span.column}"
        val params = solve.params.map { it.type }
        val contractParams = ws.case.contract.function(Purity.CONTRACT)?.paramTypes.orEmpty()
        if (params != contractParams) {
            return FoundryCandidate.Error(
                "${AgentWorkspace.ERROR_PREFIX}$at fun ${CaseCompiler.SOLVE} takes (${params.joinToString()}) but the contract takes " +
                    "(${contractParams.joinToString()}); expected $expectedSignature",
            )
        }
        if (solve.returnType == KiteType.Unit) {
            return FoundryCandidate.Error("${AgentWorkspace.ERROR_PREFIX}$at fun ${CaseCompiler.SOLVE} must return a value; expected $expectedSignature")
        }
        val expected = expectedReturnType(ws)
        if (expected != null && solve.returnType != expected) {
            return FoundryCandidate.Error(
                "${AgentWorkspace.ERROR_PREFIX}$at fun ${CaseCompiler.SOLVE} returns ${solve.returnType} but every variant must return $expected",
            )
        }
        return FoundryCandidate.Ok(source, solve, signature(solve))
    }

    /** The return type variants must share: requested up front, else the first submitted lane's; null while open. */
    fun expectedReturnType(ws: AgentWorkspace): KiteType? = ws.expectedReturnType ?: ws.case.lanes.firstOrNull()?.chunk?.function(CaseCompiler.SOLVE)?.returnType

    /** `fun solve(intervals: List<Interval>): List<Interval>`. */
    fun signature(solve: FunDecl): String = "fun ${solve.name}(${solve.params.joinToString(", ") { "${it.name}: ${it.type}" }}): ${solve.returnType}"

    /** `ERROR: compile failed with N diagnostic(s)` and up to [MAX_DIAGNOSTICS] `line:col message` lines. */
    fun diagnostics(diagnostics: List<Diagnostic>): String = buildString {
        append("${AgentWorkspace.ERROR_PREFIX}compile failed with ${diagnostics.size} diagnostic(s)")
        for (d in diagnostics.take(MAX_DIAGNOSTICS)) append("\n${d.span.line}:${d.span.column} ${d.message}")
        if (diagnostics.size > MAX_DIAGNOSTICS) append("\n… and ${diagnostics.size - MAX_DIAGNOSTICS} more")
    }

    /** The workspace case's spec with one more `VARIANT` lane ([label], [source]) appended. */
    fun specWith(ws: AgentWorkspace, label: String, source: String): CaseSpec {
        val spec = ws.case.spec
        val lane = LaneManifest(file = "lane_${spec.manifest.lanes.size}.kite", label = label, role = LaneRole.VARIANT, sealed = false)
        return spec.copy(manifest = spec.manifest.copy(lanes = spec.manifest.lanes + lane), laneSources = spec.laneSources + source)
    }

    /** The draft of every submitted lane plus ([label], [source]); null when no lane is left or it does not compile. */
    fun draftWith(ws: AgentWorkspace, label: String, source: String): CompiledCase? {
        if (ws.case.lanes.size >= CaseCompiler.MAX_LANES) return null
        return (ws.engine.compileFoundryDraft(specWith(ws, label, source)) as? CompileOutcome.Success)?.case
    }

    /** [source] with every helper, parameter and local renamed in order of appearance: equal for pure renames. */
    fun normalized(source: String): String = Deidentifier.forSources(listOf(source)).deidentify(source)
}
