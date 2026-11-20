package dev.counterproof.app.engine.casefile

import dev.counterproof.app.engine.kite.CompileResult
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.kite.ast.FunDecl
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.SourceSpan
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.forEachStmt
import dev.counterproof.app.engine.kite.sema.Diagnostic
import dev.counterproof.app.engine.kite.sema.Purity
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.proximity.GateChain
import dev.counterproof.app.engine.proximity.GateChains
import dev.counterproof.app.engine.proximity.Target

/**
 * Compiles a [CaseSpec] into a [CompiledCase], collecting every problem rather than stopping at the first.
 *
 * Besides compiling each source, it enforces the case-level rules:
 * - the manifest is coherent: an id, one to seven lanes with a source each, unique schema parameter names, guards and
 *   budget naming real parameters, and lane roles that fit the claim (Refute: one Suspect and one Reference; Arbitrate:
 *   two or more Variants; Stress: one to three lanes and a budget; Lineage: two or more Revisions);
 * - `fun contract` exists, returns `Unit`, and takes exactly the schema's parameters, in order, by name, with types
 *   the schema can marshal (`IntP` -> `Int`/`Long`, `IntArrP` -> `IntArray`/`List<Int>`, `TreeP` -> `IntArray`, ...);
 * - every lane defines `fun solve` with the contract's parameter types and the same non-`Unit` return type.
 */
object CaseCompiler {
    const val MANIFEST_FILE = "case.json"
    const val SOLVE = "solve"
    const val MAX_LANES = 7

    fun compile(spec: CaseSpec): CompileOutcome = compile(spec, draft = false)

    /**
     * Compiles a Foundry draft: an Arbitrate case with `0..`[MAX_LANES] `VARIANT` lanes while variants are still being
     * written. Every other rule of [compile] holds (the contract against the schema, each present lane's `solve` against
     * the contract and one shared non-`Unit` return type). Only [compile] admits a case into the Docket, so a draft with
     * fewer than two lanes is never persisted.
     */
    fun compileDraft(spec: CaseSpec): CompileOutcome {
        if (spec.manifest.claim != ClaimKind.ARBITRATE) {
            return CompileOutcome.Failure(listOf(CaseDiagnostic(MANIFEST_FILE, Diagnostic(NO_SPAN, "A Foundry draft is an Arbitrate case"))))
        }
        return compile(spec, draft = true)
    }

    private fun compile(spec: CaseSpec, draft: Boolean): CompileOutcome {
        val errors = ArrayList<CaseDiagnostic>()
        val manifest = spec.manifest
        fun manifestError(message: String) {
            errors += CaseDiagnostic(MANIFEST_FILE, Diagnostic(NO_SPAN, message))
        }

        checkManifest(spec, draft, ::manifestError)
        val claim = resolveClaim(manifest, draft, ::manifestError)

        // Contract
        val contract = Kite.compile(spec.contractSource)
        var contractParams: List<KiteType>? = null
        when (contract) {
            is CompileResult.Failure -> contract.diagnostics.forEach { errors += CaseDiagnostic(CaseSpec.CONTRACT_FILE, it) }
            is CompileResult.Success -> contractParams = checkContract(contract, manifest, errors)
        }

        // Lanes
        val laneResults = ArrayList<CompileResult.Success?>()
        var returnType: KiteType? = null
        manifest.lanes.forEachIndexed { i, lane ->
            val file = lane.file
            val source = spec.laneSources.getOrNull(i)
            if (source == null) {
                laneResults += null
                return@forEachIndexed
            }
            when (val r = Kite.compile(source)) {
                is CompileResult.Failure -> {
                    r.diagnostics.forEach { errors += CaseDiagnostic(file, it) }
                    laneResults += null
                }

                is CompileResult.Success -> {
                    laneResults += r
                    val solve = r.checked.program.functions.firstOrNull { it.name == SOLVE }
                    if (solve == null) {
                        errors += CaseDiagnostic(file, Diagnostic(NO_SPAN, "Lane '${lane.label}' must define fun $SOLVE"))
                    } else {
                        val params = solve.params.map { it.type }
                        if (contractParams != null && params != contractParams) {
                            errors += CaseDiagnostic(
                                file,
                                Diagnostic(solve.span, "fun $SOLVE takes (${params.joinToString()}) but the contract takes (${contractParams.joinToString()})"),
                            )
                        }
                        if (solve.returnType == KiteType.Unit) {
                            errors += CaseDiagnostic(file, Diagnostic(solve.span, "fun $SOLVE must return a value"))
                        }
                        val expected = returnType
                        if (expected == null) {
                            returnType = solve.returnType
                        } else if (expected != solve.returnType) {
                            errors += CaseDiagnostic(
                                file,
                                Diagnostic(solve.span, "fun $SOLVE returns ${solve.returnType} but lane '${manifest.lanes[0].label}' returns $expected"),
                            )
                        }
                    }
                }
            }
        }

        if (errors.isNotEmpty() || claim == null || contract !is CompileResult.Success) return CompileOutcome.Failure(errors)

        val lanes = manifest.lanes.mapIndexed { i, lane ->
            val r = laneResults[i]!!
            CompiledLane(i, lane.label, lane.role, lane.sealed, r.chunk, authoredTarget(i, r), r.checked.chains)
        }
        val case = CompiledCase(
            spec = spec,
            contract = contract.chunk,
            contractChains = contract.checked.chains.satisfyBySite(contract.checked, contract.chunk),
            schema = manifest.schema,
            claim = claim,
            guards = manifest.guards,
            lanes = lanes,
        )
        return CompileOutcome.Success(case)
    }

    /** Whether a probe value of [this] schema type marshals into a Kite parameter of [type]. */
    fun ParamType.accepts(type: KiteType): Boolean = when (this) {
        is ParamType.IntP -> type == KiteType.Int || type == KiteType.Long
        is ParamType.LongP -> type == KiteType.Long
        ParamType.BoolP -> type == KiteType.Boolean
        is ParamType.StrP -> type == KiteType.String
        is ParamType.IntArrP -> type == KiteType.IntArray || (type is KiteType.ListOf && type.element == KiteType.Int)
        is ParamType.LongArrP -> type == KiteType.LongArray || (type is KiteType.ListOf && type.element == KiteType.Long)
        is ParamType.IntervalsP -> type is KiteType.ListOf && type.element == KiteType.Interval
        is ParamType.TreeP -> type == KiteType.IntArray
        is ParamType.GraphP -> type == KiteType.Graph
    }

    private fun checkManifest(spec: CaseSpec, draft: Boolean, error: (String) -> Unit) {
        val m = spec.manifest
        if (m.id.isBlank()) error("Case id must not be blank")
        val minLanes = if (draft) 0 else 1
        if (m.lanes.size < minLanes || m.lanes.size > MAX_LANES) error("A case has $minLanes to $MAX_LANES lanes, found ${m.lanes.size}")
        if (spec.laneSources.size != m.lanes.size) error("${m.lanes.size} lanes declared but ${spec.laneSources.size} sources given")
        val files = m.lanes.map { it.file }
        if (files.toSet().size != files.size) error("Lane files must be distinct")
        if (m.schema.params.isEmpty()) error("The schema declares no parameters")
        val names = m.schema.params.map { it.name }
        if (names.toSet().size != names.size) error("Schema parameter names must be distinct")
        if (m.schema.magnitude < 1) error("Schema magnitude must be positive")
        for (guard in m.guards) {
            val p = guard.paramName
            if (p != null && p !in names) error("Guard $guard names unknown parameter '$p'")
        }
        m.budget?.let { if (it.sizeParam !in names) error("Budget names unknown size parameter '${it.sizeParam}'") }
        m.sizeParam?.let { if (it !in names) error("sizeParam '$it' is not a schema parameter") }
        if (m.parProbes < 1) error("parProbes must be at least 1")
    }

    private fun resolveClaim(m: CaseManifest, draft: Boolean, error: (String) -> Unit): Claim? {
        fun lanesWith(role: LaneRole) = m.lanes.indices.filter { m.lanes[it].role == role }
        fun onlyRoles(vararg roles: LaneRole): Boolean {
            val bad = m.lanes.filter { it.role !in roles }
            bad.forEach { error("Lane '${it.label}' has role ${it.role}, not allowed in a ${m.claim} case") }
            return bad.isEmpty()
        }
        return when (m.claim) {
            ClaimKind.REFUTE -> {
                val suspects = lanesWith(LaneRole.SUSPECT)
                val references = lanesWith(LaneRole.REFERENCE)
                val ok = onlyRoles(LaneRole.SUSPECT, LaneRole.REFERENCE)
                if (suspects.size != 1 || references.size != 1) {
                    error("A Refute case has exactly one SUSPECT and one REFERENCE lane")
                    null
                } else if (!ok) {
                    null
                } else {
                    Claim.Refute(suspects[0], references[0])
                }
            }

            ClaimKind.ARBITRATE -> {
                val ok = onlyRoles(LaneRole.VARIANT)
                val minLanes = if (draft) 0 else 2
                if (m.lanes.size < minLanes) error("An Arbitrate case needs at least two VARIANT lanes")
                if (ok && m.lanes.size >= minLanes) Claim.Arbitrate(m.lanes.indices.toList()) else null
            }

            ClaimKind.STRESS -> {
                val budget = m.budget
                val sizeName = m.sizeParam ?: budget?.sizeParam
                val sizeIndex = sizeName?.let { n -> m.schema.params.indexOfFirst { it.name == n } } ?: -1
                if (budget == null) error("A Stress case needs a budget")
                if (m.lanes.size > 3) error("A Stress case has one to three lanes")
                if (sizeIndex < 0) error("A Stress case needs a size parameter in the schema")
                if (budget != null && sizeIndex >= 0 && m.lanes.size in 1..3) Claim.Stress(m.lanes.indices.toList(), budget, sizeIndex) else null
            }

            ClaimKind.LINEAGE -> {
                val ok = onlyRoles(LaneRole.REVISION)
                if (m.lanes.size < 2) error("A Lineage case needs at least two REVISION lanes")
                if (ok && m.lanes.size >= 2) Claim.Lineage(m.lanes.indices.toList()) else null
            }
        }
    }

    /** Checks `fun contract` against the schema; returns its parameter types when it exists. */
    private fun checkContract(contract: CompileResult.Success, m: CaseManifest, errors: MutableList<CaseDiagnostic>): List<KiteType>? {
        val file = CaseSpec.CONTRACT_FILE
        val fn: FunDecl? = contract.checked.program.functions.firstOrNull { it.name == Purity.CONTRACT }
        if (fn == null) {
            errors += CaseDiagnostic(file, Diagnostic(NO_SPAN, "The contract must define fun ${Purity.CONTRACT}"))
            return null
        }
        if (fn.returnType != KiteType.Unit) errors += CaseDiagnostic(file, Diagnostic(fn.span, "fun ${Purity.CONTRACT} must not return a value"))
        val params = m.schema.params
        if (fn.params.size != params.size) {
            errors += CaseDiagnostic(file, Diagnostic(fn.span, "fun ${Purity.CONTRACT} takes ${fn.params.size} parameter(s) but the schema declares ${params.size}"))
        } else {
            for ((i, p) in fn.params.withIndex()) {
                val spec = params[i]
                if (p.name != spec.name) {
                    errors += CaseDiagnostic(file, Diagnostic(p.span, "Parameter ${i + 1} is '${p.name}' but the schema calls it '${spec.name}'"))
                }
                if (!spec.type.accepts(p.type)) {
                    errors += CaseDiagnostic(file, Diagnostic(p.span, "Parameter '${p.name}: ${p.type}' cannot receive schema type ${spec.type}"))
                }
            }
        }
        return fn.params.map { it.type }
    }

    /** The lane's `//@target` lines, as one [Target.Authored] whose chains are the union of the lines' chains. */
    private fun authoredTarget(lane: Int, r: CompileResult.Success): Target.Authored? {
        val ghosts = ArrayList<Int>()
        for (f in r.checked.program.functions) forEachStmt(f.body) { if (it is Stmt.TargetGhost) ghosts += it.id }
        if (ghosts.isEmpty()) return null
        val all = ArrayList<GateChain>()
        for (id in ghosts) r.checked.chains.satisfy[id]?.let { all += it }
        val sites = r.chunk.sites.filter { it.kind == "target" }.map { it.siteId }
        return Target.Authored(lane, GateChains.normalize(all), sites)
    }

    private val NO_SPAN = SourceSpan(1, 1, 0)
}
