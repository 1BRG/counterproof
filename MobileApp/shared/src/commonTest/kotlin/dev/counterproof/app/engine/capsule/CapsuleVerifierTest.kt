package dev.counterproof.app.engine.capsule

import dev.counterproof.app.engine.casefile.Budget
import dev.counterproof.app.engine.casefile.CaseManifest
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.LaneManifest
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.tunnel.ComplexityClass
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.fixtures.CaseFixtures
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sealing real witnesses and re-running the capsules: verified, tampered, incompatible, invalid, and Stress recipes. */
class CapsuleVerifierTest {
    private val engine = BenchEngine()
    private val verifier = CapsuleVerifier(engine)
    private val origin = CapsuleOrigin(ProofCapsule.PLATFORM_ANDROID, "1.0.0", 1_700_000_000_000L)

    private fun ints(vararg xs: Int) = Probe(ProbeValue.IntArrV(xs.toList()))

    private suspend fun longestRun(): CompiledCase = CaseFixtures.compile(CaseFixtures.loadSpec("longest-run"))

    private suspend fun sealedMinimal(): ProofCapsule = engine.seal(longestRun(), ints(0, 0), origin)

    private fun ProofCapsule.withSeal(lane: Int, change: (LaneSeal) -> LaneSeal) = copy(expected = expected.map { if (it.lane == lane) change(it) else it })

    @Test
    fun `the minimal longest-run witness seals and verifies`() = runTest {
        val case = longestRun()
        val capsule = engine.seal(case, ints(0, 0), origin, note = "plateau")

        assertEquals(Kite.VM_VERSION, capsule.vmVersion)
        assertEquals("longest-run", capsule.caseId)
        assertEquals(ClaimKind.REFUTE, capsule.claim)
        assertEquals(listOf("Suspect", "Reference"), capsule.lanes.map { it.label })
        assertTrue(capsule.lanes[1].sealed, "the sealed lane's source is embedded but flagged")
        assertEquals(case.spec.laneSources, capsule.lanes.map { it.source })
        assertEquals(case.spec.contractSource, capsule.contractSource)
        assertEquals(listOf(0, 1), capsule.expected.map { it.lane })
        assertEquals(listOf("2", "1"), capsule.expected.map { ProbeCodec.render(hexBytes(it.resultHex!!)) })
        // longest-run's pair is aligned, so the summary names the forensic first divergence.
        assertEquals(CapsuleSplitKind.OUTPUT, capsule.split.kind)
        assertEquals(listOf(0, 1), capsule.split.lanes)
        assertNotNull(capsule.split.step)
        assertNotNull(capsule.split.line)
        assertNotNull(capsule.split.text)

        assertEquals(VerifyOutcome.Verified(ProofCapsule.PLATFORM_ANDROID, 2), verifier.verify(capsule))
        assertEquals(VerifyOutcome.Verified(ProofCapsule.PLATFORM_ANDROID, 2), engine.verify(capsule))
    }

    @Test
    fun `the raw witness and a capsule decoded from its token verify too`() = runTest {
        val capsule = engine.seal(longestRun(), ints(7, 3, 3, 9, 4, 4, 8, 1, 6), origin)
        val decoded = assertIs<CapsuleDecode.Decoded>(CapsuleCodec.decode(CapsuleCodec.encode(capsule))).capsule

        assertIs<VerifyOutcome.Verified>(verifier.verify(decoded))
    }

    @Test
    fun `sealing a probe that does not split or breaks the contract fails`() = runTest {
        val case = longestRun()
        assertFailsWith<IllegalArgumentException> { engine.seal(case, ints(1, 2, 3), origin) }
        assertFailsWith<IllegalArgumentException> { engine.seal(case, ints(), origin) }
    }

    @Test
    fun `tampering with any sealed field names the lane and field`() = runTest {
        val capsule = sealedMinimal()

        assertEquals(VerifyOutcome.Mismatch(0, "hashHi", StableHash.hex(capsule.expected[0].hashHi xor 1), StableHash.hex(capsule.expected[0].hashHi)), verifier.verify(capsule.withSeal(0) { it.copy(hashHi = it.hashHi xor 1) }))
        assertMismatch(capsule.withSeal(1) { it.copy(hashLo = it.hashLo + 1) }, lane = 1, field = "hashLo")
        assertMismatch(capsule.withSeal(0) { it.copy(steps = it.steps + 1) }, lane = 0, field = "steps")
        assertMismatch(capsule.withSeal(1) { it.copy(fuel = it.fuel - 1) }, lane = 1, field = "fuel")
        val other = capsule.expected[1].resultHex
        val result = verifier.verify(capsule.withSeal(0) { it.copy(resultHex = other) })
        assertEquals(VerifyOutcome.Mismatch(0, "result", "1", "2"), result, "results are shown rendered")
        assertMismatch(capsule.withSeal(0) { it.copy(resultHex = null, trapKind = TrapKind.DivideByZero) }, lane = 0, field = "trap")
        assertMismatch(capsule.copy(split = capsule.split.copy(kind = CapsuleSplitKind.COST)), lane = -1, field = "split")
    }

    @Test
    fun `a different probe reproduces nothing`() = runTest {
        val capsule = sealedMinimal()
        val outcome = verifier.verify(capsule.copy(probe = ints(5, 5)))
        val mismatch = assertIs<VerifyOutcome.Mismatch>(outcome)
        assertEquals(0, mismatch.lane)
    }

    @Test
    fun `another VM version is incompatible and nothing runs`() = runTest {
        val capsule = sealedMinimal()
        assertEquals(VerifyOutcome.Incompatible(2, Kite.VM_VERSION), verifier.verify(capsule.copy(vmVersion = 2)))
    }

    @Test
    fun `an uncompilable lane, a rejected probe or a malformed capsule is invalid`() = runTest {
        val capsule = sealedMinimal()

        val broken = capsule.copy(lanes = capsule.lanes.mapIndexed { i, l -> if (i == 0) l.copy(source = "fun solve(") else l })
        val invalid = assertIs<VerifyOutcome.Invalid>(verifier.verify(broken))
        assertTrue("lane_0.kite" in invalid.reason, invalid.reason)
        assertIs<VerifyOutcome.Invalid>(verifier.verify(capsule.copy(contractSource = "fun contract(a: IntArray) { x }")))
        assertIs<VerifyOutcome.Invalid>(verifier.verify(capsule.copy(probe = ints())), "out of contract")
        assertIs<VerifyOutcome.Invalid>(verifier.verify(capsule.copy(probe = ints(5000))), "out of schema")
        assertIs<VerifyOutcome.Invalid>(verifier.verify(capsule.copy(probe = null)))
        assertIs<VerifyOutcome.Invalid>(verifier.verify(capsule.copy(expected = capsule.expected.take(1))))
        assertIs<VerifyOutcome.Invalid>(verifier.verify(capsule.copy(format = 3)))
        assertTrue(CapsuleVerifier.describe(VerifyOutcome.Invalid("x")).startsWith("Invalid"))
    }

    @Test
    fun `a Stress capsule stores its recipe and verifies by expanding it`() {
        val case = CaseFixtures.compile(stressSpec())
        val recipe = ProbeRecipe("random", size = 16, seed = 7, defaults = ints(0))
        val probe = assertNotNull(engine.expand(case, recipe))
        assertEquals(16, (probe.values.single() as ProbeValue.IntArrV).values.size)
        assertEquals(probe, engine.expand(case, recipe), "a recipe expands the same way every time")

        val capsule = engine.seal(case, probe, origin, recipe = recipe)

        assertNull(capsule.probe)
        assertEquals(recipe, capsule.recipe)
        assertEquals("a", capsule.sizeParam)
        assertEquals(CapsuleSplitKind.COST, capsule.split.kind)
        assertEquals(listOf(0), capsule.split.lanes)
        val roundTrip = assertIs<CapsuleDecode.Decoded>(CapsuleCodec.decode(CapsuleCodec.encode(capsule))).capsule
        assertEquals(VerifyOutcome.Verified(ProofCapsule.PLATFORM_ANDROID, 1), verifier.verify(roundTrip))

        // Another seed expands to another probe, which cannot reproduce the seal.
        assertIs<VerifyOutcome.Mismatch>(verifier.verify(capsule.copy(recipe = recipe.copy(seed = 8))))
        assertIs<VerifyOutcome.Invalid>(verifier.verify(capsule.copy(recipe = recipe.copy(family = "no-such-brush"))))
        // A recipe that does not expand to the probe cannot be sealed.
        assertFailsWith<IllegalArgumentException> { engine.seal(case, probe, origin, recipe = recipe.copy(seed = 8)) }
    }

    private fun assertMismatch(capsule: ProofCapsule, lane: Int, field: String) {
        val outcome = assertIs<VerifyOutcome.Mismatch>(verifier.verify(capsule))
        assertEquals(lane, outcome.lane, "lane of $outcome")
        assertEquals(field, outcome.field, "field of $outcome")
    }

    private fun hexBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    /** A one-lane Stress case: a quadratic pair count against a linear budget of 40 fuel per element. */
    private fun stressSpec(): CaseSpec = CaseSpec(
        CaseManifest(
            id = "pairs-quadratic",
            title = "Pair count",
            claim = ClaimKind.STRESS,
            family = "complexity",
            statement = "Count ordered pairs within a linear budget.",
            schema = CaseFixtures.intArraySchema(),
            lanes = listOf(LaneManifest("lane_0.kite", "Suspect", LaneRole.SUSPECT)),
            budget = Budget(ComplexityClass.N, 40.0, "a"),
            sizeParam = "a",
        ),
        CaseFixtures.INT_ARRAY_CONTRACT.trimIndent(),
        listOf(
            """
            fun solve(a: IntArray): Int {
                var count = 0
                for (i in 0 until a.size) {
                    for (j in 0 until a.size) {
                        if (a[i] < a[j]) {
                            count += 1
                        }
                    }
                }
                return count
            }
            """.trimIndent(),
        ),
    )
}
