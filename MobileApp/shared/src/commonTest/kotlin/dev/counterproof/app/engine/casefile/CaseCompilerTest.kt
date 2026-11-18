package dev.counterproof.app.engine.casefile

import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamSpec
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.fixtures.CaseFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Case-level rules: `solve` and `contract` signatures against each other and the schema, and claim roles. */
class CaseCompilerTest {
    private val ok = "fun solve(a: IntArray): Int {\n    return a.size\n}"

    private fun failures(spec: CaseSpec): List<CaseDiagnostic> = assertIs<CompileOutcome.Failure>(CaseCompiler.compile(spec)).diagnostics

    private fun assertFails(spec: CaseSpec, file: String, fragment: String) {
        val d = failures(spec)
        assertTrue(d.any { it.file == file && fragment in it.diagnostic.message }, "expected '$fragment' in $file, got $d")
    }

    @Test
    fun aWellFormedCaseCompiles() {
        val case = CaseFixtures.compile(CaseFixtures.refute("ok", ok, ok))
        assertEquals(Claim.Refute(0, 1), case.claim)
        assertEquals(2, case.lanes.size)
        assertTrue(case.contractChains.isNotEmpty())
    }

    @Test
    fun everyLaneMustDefineSolveWithTheContractSignature() {
        assertFails(CaseFixtures.refute("no-solve", ok, "fun other(a: IntArray): Int {\n    return 0\n}"), "lane_1.kite", "must define fun solve")
        assertFails(CaseFixtures.refute("params", ok, "fun solve(a: IntArray, k: Int): Int {\n    return k\n}"), "lane_1.kite", "but the contract takes (IntArray)")
        assertFails(CaseFixtures.refute("returns", ok, "fun solve(a: IntArray): Long {\n    return 0L\n}"), "lane_1.kite", "returns Long but lane 'Suspect' returns Int")
        assertFails(CaseFixtures.refute("unit", "fun solve(a: IntArray) {\n}", "fun solve(a: IntArray) {\n}"), "lane_0.kite", "must return a value")
    }

    @Test
    fun theContractMustMatchTheSchema() {
        assertFails(CaseFixtures.refute("no-contract", ok, ok, contract = "fun validate(a: IntArray) {\n}"), "contract.kite", "must define fun contract")
        assertFails(CaseFixtures.refute("arity", ok, ok, contract = "fun contract(a: IntArray, k: Int) {\n}"), "contract.kite", "the schema declares 1")
        assertFails(CaseFixtures.refute("name", ok, ok, contract = "fun contract(b: IntArray) {\n}"), "contract.kite", "the schema calls it 'a'")
        val longs = InputSchema(listOf(ParamSpec("a", ParamType.LongArrP(0, 4, 0, 9))))
        assertFails(CaseFixtures.refute("type", ok, ok, schema = longs), "contract.kite", "cannot receive schema type")
    }

    @Test
    fun schemaTypesMarshalOnlyIntoCompatibleKiteTypes() {
        with(CaseCompiler) {
            assertTrue(ParamType.IntP(0, 1).accepts(dev.counterproof.app.engine.kite.ast.KiteType.Long))
            assertTrue(ParamType.IntArrP(0, 1, 0, 1).accepts(dev.counterproof.app.engine.kite.ast.KiteType.ListOf(dev.counterproof.app.engine.kite.ast.KiteType.Int)))
            assertTrue(ParamType.TreeP(1, 4).accepts(dev.counterproof.app.engine.kite.ast.KiteType.IntArray))
            assertTrue(!ParamType.LongP(0, 1).accepts(dev.counterproof.app.engine.kite.ast.KiteType.Int))
            assertTrue(!ParamType.IntervalsP(0, 1, 0, 1).accepts(dev.counterproof.app.engine.kite.ast.KiteType.IntArray))
        }
    }

    @Test
    fun rolesMustFitTheClaim() {
        val spec = CaseFixtures.refute("roles", ok, ok)
        val twoSuspects = spec.copy(manifest = spec.manifest.copy(lanes = spec.manifest.lanes.map { it.copy(role = LaneRole.SUSPECT) }))
        assertFails(twoSuspects, CaseCompiler.MANIFEST_FILE, "exactly one SUSPECT and one REFERENCE")
        val stress = spec.copy(manifest = spec.manifest.copy(claim = ClaimKind.STRESS))
        assertFails(stress, CaseCompiler.MANIFEST_FILE, "needs a budget")
        val badGuard = spec.copy(manifest = spec.manifest.copy(guards = listOf(Guard.OrderInsensitive("zz"))))
        assertFails(badGuard, CaseCompiler.MANIFEST_FILE, "unknown parameter 'zz'")
        val missingSource = spec.copy(laneSources = listOf(ok))
        assertFails(missingSource, CaseCompiler.MANIFEST_FILE, "2 lanes declared but 1 sources given")
    }

    @Test
    fun sourceErrorsAreAttributedToTheirFile() {
        val d = failures(CaseFixtures.refute("syntax", ok, "fun solve(a: IntArray): Int {\n    return a.size +\n}"))
        assertTrue(d.isNotEmpty() && d.all { it.file == "lane_1.kite" }, "$d")
        assertTrue(d.first().toString().startsWith("lane_1.kite:"))
    }

    @Test
    fun manifestsRoundTripThroughJson() {
        val spec = CaseFixtures.refute("json", ok, ok)
        val m = spec.manifest.copy(guards = listOf(Guard.Idempotent, Guard.LengthPreserving("a", allowShorter = true)), budget = Budget(dev.counterproof.app.engine.tunnel.ComplexityClass.N_LOG_N, 12.5, "a"))
        assertEquals(m, CaseJson.decodeManifest(CaseJson.encodeManifest(m)))
    }
}
