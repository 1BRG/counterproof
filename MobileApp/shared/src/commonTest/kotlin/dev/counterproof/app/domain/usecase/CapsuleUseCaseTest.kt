package dev.counterproof.app.domain.usecase

import dev.counterproof.app.domain.model.Capsule
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.MINIMAL
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.RAW
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.useCaseEnv
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.engine.capsule.CapsuleDecode
import dev.counterproof.app.engine.capsule.CapsuleError
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.capsule.LaneSeal
import dev.counterproof.app.engine.capsule.ProofCapsule
import dev.counterproof.app.engine.capsule.VerifyOutcome
import dev.counterproof.app.engine.kite.Kite
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [SealWitnessUseCase] and [VerifyCapsuleUseCase] on the real engine and the real `longest-run` case. */
class CapsuleUseCaseTest {
    private val android = ProofCapsule.PLATFORM_ANDROID
    private val desktop = ProofCapsule.PLATFORM_DESKTOP

    private suspend fun TestScope.env(install: Boolean = true) = useCaseEnv(StandardTestDispatcher(testScheduler), install)

    private fun TestScope.sealer(e: UseCaseTestEnv, platform: String = android) = SealWitnessUseCase(
        cases = e.cases,
        witnesses = e.witnesses,
        capsules = e.capsules,
        engine = e.engine,
        engineDispatcher = StandardTestDispatcher(testScheduler),
        platform = platform,
        appVersion = "1.0.0",
        clock = { e.now },
        newId = { "cap-${e.db.capsules.value.size + 1}" },
    )

    private fun TestScope.verifier(e: UseCaseTestEnv) = VerifyCapsuleUseCase(
        capsules = e.capsules,
        cases = e.cases,
        verifier = CapsuleVerifier(e.engine),
        engineDispatcher = StandardTestDispatcher(testScheduler),
        clock = { e.now },
        newId = { "imp-${e.db.capsules.value.size + 1}" },
    )

    @Test
    fun `sealing an unreduced witness reduces it first, then stores a verified local capsule`() = runTest {
        val e = env()
        val found = e.witness("s0", RAW, id = "w-raw")

        val sealed = sealer(e)("w-raw", note = "plateau").getOrThrow()

        assertTrue(sealed.witness.isMinimal)
        assertEquals(MINIMAL, sealed.witness.minimalProbe, "longest-run reduces to [0, 0]")
        assertTrue(sealed.witness.reductionEvaluations > found.reductionEvaluations)
        assertEquals(sealed.witness, e.witnesses.get("w-raw").getOrThrow(), "the reduced witness is saved")
        assertEquals(MINIMAL, sealed.proof.probe)
        assertEquals("plateau", sealed.proof.note)
        assertEquals(android, sealed.proof.origin.platform)
        assertEquals(e.now, sealed.proof.origin.sealedAtEpochMs)
        assertEquals(VerifyOutcome.Verified(android, 2), sealed.outcome)

        val stored = e.capsules.get(sealed.capsule.id).getOrThrow()!!
        assertEquals(sealed.capsule, stored)
        assertEquals(CapsuleOriginKind.LOCAL, stored.origin)
        assertEquals("longest-run", stored.caseId)
        assertEquals("w-raw", stored.witnessId)
        assertTrue(stored.token.startsWith("cp1."))
        assertTrue(stored.verifiedHere)
        assertTrue(stored.verifyDetail!!.startsWith("Verified"))
        assertEquals(sealed.proof.expected[0].hashHi, stored.hashHi)
        assertEquals(sealed.proof.expected[0].hashLo, stored.hashLo)
        assertEquals(sealed.proof, assertIs<CapsuleDecode.Decoded>(CapsuleCodec.decode(stored.token)).capsule)
    }

    @Test
    fun `a minimal witness is sealed as is and resealing the same bytes does not duplicate`() = runTest {
        val e = env()
        e.witness("s0", RAW, MINIMAL, isMinimal = true, id = "w-min")
        val useCase = sealer(e)

        val first = useCase("w-min").getOrThrow()
        val second = useCase("w-min").getOrThrow()

        assertEquals(MINIMAL, first.proof.probe)
        assertEquals(first.capsule.id, second.capsule.id)
        assertEquals(1, e.db.capsules.value.size)
        assertEquals(1, e.capsules.observeAll().first().size)
    }

    @Test
    fun `a missing witness or case fails cleanly`() = runTest {
        val e = env()
        assertTrue(sealer(e)("nope").isFailure)
        val bare = env(install = false)
        bare.witness("s0", RAW, id = "orphan")
        assertTrue(sealer(bare)("orphan").isFailure)
    }

    @Test
    fun `importing a token stores it once as imported and verifies it`() = runTest {
        val sealedOn = env()
        sealedOn.witness("s0", RAW, MINIMAL, isMinimal = true, id = "w")
        val token = sealer(sealedOn, platform = android)("w").getOrThrow().capsule.token

        val e = env()
        val first = assertIs<CapsuleCheck.Checked>(verifier(e).importAndVerify("Proof: $token\n", desktop).getOrThrow())
        val again = assertIs<CapsuleCheck.Checked>(verifier(e).importAndVerify(token, desktop).getOrThrow())

        assertTrue(first.isNew)
        assertFalse(again.isNew)
        assertEquals(first.capsule.id, again.capsule.id)
        assertEquals(1, e.db.capsules.value.size)
        assertEquals(VerifyOutcome.Verified(android, 2), first.outcome)
        val stored = e.capsules.findByToken(token).getOrThrow()!!
        assertEquals(CapsuleOriginKind.IMPORTED, stored.origin)
        assertEquals(android, stored.originPlatform)
        assertNull(stored.witnessId)
        assertTrue(stored.verifiedHere)
        assertFalse(first.matchesOtherPlatform, "longest-run ships no reference seals yet")
    }

    @Test
    fun `importing junk is rejected without storing or throwing`() = runTest {
        val e = env()
        val v = verifier(e)

        assertEquals(CapsuleCheck.Rejected(CapsuleError.NotACapsule), v.importAndVerify("hello", desktop).getOrThrow())
        assertIs<CapsuleError.Corrupt>(assertIs<CapsuleCheck.Rejected>(v.importAndVerify("cp1.abcd.00000000", desktop).getOrThrow()).error)
        assertTrue(e.db.capsules.value.isEmpty())
    }

    @Test
    fun `matchesOtherPlatform compares every lane seal with the other platform's reference seals`() = runTest {
        val e = env()
        e.witness("s0", RAW, MINIMAL, isMinimal = true, id = "w")
        val sealed = sealer(e, platform = desktop)("w").getOrThrow()
        val expected = sealed.proof.expected

        // The case records the same seals for Android: a desktop verification matches the other platform.
        e.install(e.spec.copy(manifest = e.spec.manifest.copy(referenceSeals = mapOf(android to expected))))
        val onDesktop = assertIs<CapsuleCheck.Checked>(verifier(e).verifyStored(sealed.capsule.id, desktop).getOrThrow())
        assertTrue(onDesktop.matchesOtherPlatform)
        assertIs<VerifyOutcome.Verified>(onDesktop.outcome)
        // On Android the only entry is its own platform's: no cross-device evidence.
        assertFalse(assertIs<CapsuleCheck.Checked>(verifier(e).verifyStored(sealed.capsule.id, android).getOrThrow()).matchesOtherPlatform)

        val tampered = expected.map { if (it.lane == 1) it.copy(steps = it.steps + 1) else it }
        e.install(e.spec.copy(manifest = e.spec.manifest.copy(referenceSeals = mapOf(android to tampered))))
        assertFalse(assertIs<CapsuleCheck.Checked>(verifier(e).verifyStored(sealed.capsule.id, desktop).getOrThrow()).matchesOtherPlatform)

        val manifest = e.spec.manifest.copy(referenceSeals = mapOf(android to expected.reversed()))
        assertTrue(VerifyCapsuleUseCase.matchesOtherPlatform(manifest, expected, desktop), "lane order does not matter")
        assertFalse(VerifyCapsuleUseCase.matchesOtherPlatform(manifest, expected.take(1), desktop), "every lane must match")
        assertFalse(VerifyCapsuleUseCase.matchesOtherPlatform(manifest, emptyList<LaneSeal>(), desktop))
    }

    @Test
    fun `a capsule that does not verify here never matches the other platform, even with copied seals`() = runTest {
        val e = env()
        e.witness("s0", RAW, MINIMAL, isMinimal = true, id = "w")
        val genuine = sealer(e, platform = desktop)("w").getOrThrow().proof
        // The case's public reference seals for Android equal the genuine capsule's.
        e.install(e.spec.copy(manifest = e.spec.manifest.copy(referenceSeals = mapOf(android to genuine.expected))))

        // A forgery copies those seals onto lanes that do something else.
        val forged = genuine.copy(lanes = genuine.lanes.map { it.copy(source = genuine.lanes[1].source) }, note = "forged")
        val check = assertIs<CapsuleCheck.Checked>(verifier(e).importAndVerify(CapsuleCodec.encode(forged), desktop).getOrThrow())

        assertFalse(check.outcome.isVerified, "the forged lanes do not reproduce the seals: ${check.outcome}")
        assertFalse(check.matchesOtherPlatform, "unverified seals are only claims")
        assertFalse(assertIs<CapsuleCheck.Checked>(verifier(e).verifyStored(check.capsule.id, desktop).getOrThrow()).matchesOtherPlatform)
    }

    @Test
    fun `verifying a stored capsule records the verdict, and a capsule from another VM is rejected`() = runTest {
        val e = env()
        e.witness("s0", RAW, MINIMAL, isMinimal = true, id = "w")
        val sealed = sealer(e)("w").getOrThrow()
        e.capsules.save(sealed.capsule.copy(verifiedHere = false, verifyDetail = null)).getOrThrow()

        val checked = assertIs<CapsuleCheck.Checked>(verifier(e).verifyStored(sealed.capsule.id, desktop).getOrThrow())
        assertTrue(checked.capsule.verifiedHere)
        assertTrue(e.capsules.get(sealed.capsule.id).getOrThrow()!!.verifiedHere)

        val future = CapsuleCodec.encode(sealed.proof.copy(vmVersion = Kite.VM_VERSION + 1))
        val row = Capsule(
            id = "future",
            caseId = "longest-run",
            witnessId = null,
            title = "From the future",
            token = future,
            origin = CapsuleOriginKind.IMPORTED,
            originPlatform = android,
            hashHi = 0,
            hashLo = 0,
            verifiedHere = true,
            createdAt = 0,
        )
        e.capsules.save(row).getOrThrow()
        val rejected = assertIs<CapsuleCheck.Rejected>(verifier(e).verifyStored("future", desktop).getOrThrow())
        assertEquals(CapsuleError.VmMismatch(Kite.VM_VERSION + 1, Kite.VM_VERSION), rejected.error)
        val stored = e.capsules.get("future").getOrThrow()!!
        assertFalse(stored.verifiedHere)
        assertTrue("VM" in stored.verifyDetail!!)
        assertTrue(verifier(e).verifyStored("missing", desktop).isFailure)
    }
}
