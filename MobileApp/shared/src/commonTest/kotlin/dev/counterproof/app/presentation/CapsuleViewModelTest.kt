@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.counterproof.app.presentation

import dev.counterproof.app.data.repository.BenchSessionHolder
import dev.counterproof.app.domain.model.Capsule
import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.domain.usecase.SealWitnessUseCase
import dev.counterproof.app.domain.usecase.UseCaseTestEnv
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.MINIMAL
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.RAW
import dev.counterproof.app.domain.usecase.UseCaseTestEnv.Companion.useCaseEnv
import dev.counterproof.app.domain.usecase.VerifyCapsuleUseCase
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.engine.capsule.CapsuleDecode
import dev.counterproof.app.engine.capsule.CapsuleError
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.capsule.ProofCapsule
import dev.counterproof.app.presentation.components.capsule.CapsuleCardUi
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus
import dev.counterproof.app.presentation.screens.capsule.CapsuleEffect
import dev.counterproof.app.presentation.screens.capsule.CapsuleUiEvent
import dev.counterproof.app.presentation.screens.capsule.CapsuleViewModel
import dev.counterproof.app.util.AppUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Capsule screen's ViewModel on capsules sealed from the real `longest-run` case by the real engine. */
class CapsuleViewModelTest {
    private val main = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(main)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Records [shareText] calls (the share sheet on Android, the clipboard on desktop). */
    private class FakeAppUtil : AppUtil {
        val shared = mutableListOf<Pair<String, String>>()
        override fun getAppName() = "Counterproof"
        override fun shareApp() = Unit
        override fun openFeedbackMail() = Unit
        override fun getAppVersionInfo() = "1.0.0"
        override fun shareText(title: String, text: String) {
            shared += title to text
        }
    }

    private class Env(val use: UseCaseTestEnv, val holder: BenchSessionHolder, val appUtil: FakeAppUtil, val verify: VerifyCapsuleUseCase, val capsuleId: String, val token: String)

    /** A `longest-run` capsule sealed on Android and stored, as the Bench's Seal leaves it. */
    private suspend fun TestScope.env(): Env {
        val use = useCaseEnv(main)
        var ids = 0
        use.witness("s0", RAW, MINIMAL, isMinimal = true, id = "w1")
        val sealed = SealWitnessUseCase(
            cases = use.cases,
            witnesses = use.witnesses,
            capsules = use.capsules,
            engine = use.engine,
            engineDispatcher = main,
            platform = ProofCapsule.PLATFORM_ANDROID,
            clock = { use.now },
            newId = { "cap${++ids}" },
        )("w1").getOrThrow()
        val verify = VerifyCapsuleUseCase(
            capsules = use.capsules,
            cases = use.cases,
            verifier = CapsuleVerifier(use.engine),
            engineDispatcher = main,
            clock = { use.now },
            newId = { "imp${++ids}" },
        )
        return Env(use, BenchSessionHolder(), FakeAppUtil(), verify, sealed.capsule.id, sealed.capsule.token)
    }

    private fun Env.viewModel(capsuleId: String, isDesktop: Boolean = true) = CapsuleViewModel(
        capsuleId = capsuleId,
        capsules = use.capsules,
        verifyCapsule = verify,
        benchSession = holder,
        appUtil = appUtil,
        engineDispatcher = main,
        platform = ProofCapsule.PLATFORM_DESKTOP,
        isDesktop = isDesktop,
    )

    @Test
    fun `a stored capsule loads at once, then verifies on this device`() = runTest {
        val e = env()
        val vm = e.viewModel(e.capsuleId)
        assertTrue(vm.uiState.value.loading)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertFalse(s.loading)
        assertFalse(s.showImport)
        val card = assertNotNull(s.card)
        assertEquals(CapsuleVerifyStatus.Verified, card.verify)
        assertEquals("Longest increasing run", card.title)
        assertEquals(CapsuleOriginKind.LOCAL, card.origin)
        assertEquals(ProofCapsule.PLATFORM_ANDROID, card.originPlatform)
        assertEquals(2, card.laneCount)
        assertTrue(card.stepsTotal!! > 0)
        assertEquals(listOf("Suspect", "Reference"), card.lanes.map { it.label })
        assertEquals(listOf(false, true), card.lanes.map { it.sealed })
        assertTrue(card.lanes.none { it.expanded }, "every lane's source starts collapsed")
        assertTrue(card.lanes[1].lines.first().startsWith("fun solve"))
        assertFalse(card.matchesOtherPlatform, "longest-run ships no reference seals yet")
        assertEquals("longest-run", card.caseId)
        assertEquals(e.token, card.token)
        assertTrue(Regex("[0-9A-F]{4}(-[0-9A-F]{4}){3}").matches(card.hashText), card.hashText)
        assertEquals(CapsuleCardUi.formatHash(e.use.capsules.get(e.capsuleId).getOrThrow()!!.hashHi), card.hashText)
        assertTrue(e.use.capsules.get(e.capsuleId).getOrThrow()!!.verifiedHere)
    }

    @Test
    fun `verify runs again and unseal toggles a sealed lane's source`() = runTest {
        val e = env()
        val vm = e.viewModel(e.capsuleId)
        advanceUntilIdle()

        vm.onUiEvent(CapsuleUiEvent.ToggleUnseal(1))
        assertTrue(vm.uiState.value.card!!.lanes[1].expanded)
        vm.onUiEvent(CapsuleUiEvent.Verify)
        assertEquals(CapsuleVerifyStatus.Running, vm.uiState.value.card!!.verify)
        advanceUntilIdle()
        assertEquals(CapsuleVerifyStatus.Verified, vm.uiState.value.card!!.verify)
        assertTrue(vm.uiState.value.card!!.lanes[1].expanded, "re-verifying keeps an unsealed lane open")

        vm.onUiEvent(CapsuleUiEvent.ToggleUnseal(1))
        assertFalse(vm.uiState.value.card!!.lanes[1].expanded)
    }

    @Test
    fun `share hands the token to the platform and desktop says copied`() = runTest {
        val e = env()
        val vm = e.viewModel(e.capsuleId, isDesktop = true)
        advanceUntilIdle()

        vm.onUiEvent(CapsuleUiEvent.Share)

        assertEquals(listOf("Longest increasing run" to e.token), e.appUtil.shared)
        assertEquals("Copied", vm.uiState.value.message)
    }

    @Test
    fun `share on android opens the share sheet without a copied message`() = runTest {
        val e = env()
        val vm = e.viewModel(e.capsuleId, isDesktop = false)
        advanceUntilIdle()

        vm.onUiEvent(CapsuleUiEvent.Share)

        assertEquals(1, e.appUtil.shared.size)
        assertNull(vm.uiState.value.message)
    }

    @Test
    fun `an empty id opens in import mode and a valid token is imported, verified and shown`() = runTest {
        val e = env()
        e.use.db.capsules.value = emptyMap() // as if the token came from another device
        val vm = e.viewModel("")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showImport)
        assertNull(vm.uiState.value.card)

        vm.onUiEvent(CapsuleUiEvent.ImportTextChanged("  ${e.token}\n"))
        vm.onUiEvent(CapsuleUiEvent.ImportToken(vm.uiState.value.importText))
        assertTrue(vm.uiState.value.importBusy)
        advanceUntilIdle()

        val s = vm.uiState.value
        assertFalse(s.importBusy)
        assertFalse(s.showImport)
        assertNull(s.importError)
        assertEquals("", s.importText)
        val card = assertNotNull(s.card)
        assertEquals(CapsuleOriginKind.IMPORTED, card.origin)
        assertEquals(CapsuleVerifyStatus.Verified, card.verify)
        assertEquals("Imported", s.message)
        val stored = e.use.db.capsules.value.values.single()
        assertEquals(card.id, stored.id)
        assertEquals("IMPORTED", stored.origin)
    }

    @Test
    fun `importing a token already stored verifies that capsule again`() = runTest {
        val e = env()
        val vm = e.viewModel("")
        advanceUntilIdle()

        vm.onUiEvent(CapsuleUiEvent.ImportToken(e.token))
        advanceUntilIdle()

        assertEquals(e.capsuleId, vm.uiState.value.card?.id)
        assertEquals(1, e.use.db.capsules.value.size)
    }

    @Test
    fun `garbage and corrupted tokens report the exact capsule error`() = runTest {
        val e = env()
        val vm = e.viewModel("")
        advanceUntilIdle()

        vm.onUiEvent(CapsuleUiEvent.ImportToken("hello, not a capsule"))
        advanceUntilIdle()
        assertEquals(CapsuleCodec.describe(CapsuleError.NotACapsule), vm.uiState.value.importError)
        assertNull(vm.uiState.value.card)
        assertTrue(vm.uiState.value.showImport)

        val parts = e.token.split('.')
        val payload = parts[1]
        val flipped = (if (payload[10] == 'A') 'B' else 'A').toString()
        val corrupted = listOf(parts[0], payload.substring(0, 10) + flipped + payload.substring(11), parts[2]).joinToString(".")
        vm.onUiEvent(CapsuleUiEvent.ImportToken(corrupted))
        advanceUntilIdle()
        val error = assertNotNull(vm.uiState.value.importError)
        assertTrue(error.startsWith("The capsule is damaged"), error)
        assertEquals(1, e.use.db.capsules.value.size, "nothing was stored")

        vm.onUiEvent(CapsuleUiEvent.ImportToken("   "))
        assertNotNull(vm.uiState.value.importError)

        vm.onUiEvent(CapsuleUiEvent.ImportTextChanged("cp1."))
        assertNull(vm.uiState.value.importError, "typing clears the error")
    }

    @Test
    fun `a stored token that no longer decodes shows as not reproduced with the reason`() = runTest {
        val e = env()
        e.use.capsules.save(
            Capsule(
                id = "bad",
                caseId = "longest-run",
                witnessId = null,
                title = "Broken",
                token = "cp1.AAAA.00000000",
                origin = CapsuleOriginKind.IMPORTED,
                originPlatform = ProofCapsule.PLATFORM_ANDROID,
                hashHi = 0x1234L,
                hashLo = 0L,
                verifiedHere = true,
                createdAt = 0,
            ),
        ).getOrThrow()
        val vm = e.viewModel("bad")
        advanceUntilIdle()

        val card = assertNotNull(vm.uiState.value.card)
        assertEquals(CapsuleVerifyStatus.Mismatch, card.verify)
        assertTrue(card.verifyDetail!!.startsWith("The capsule is damaged"), card.verifyDetail)
        assertFalse(e.use.capsules.get("bad").getOrThrow()!!.verifiedHere, "the failed check is recorded")
    }

    @Test
    fun `import another shows the import panel beside the capsule and cancel hides it`() = runTest {
        val e = env()
        val vm = e.viewModel(e.capsuleId)
        advanceUntilIdle()

        vm.onUiEvent(CapsuleUiEvent.ImportAnother)
        assertTrue(vm.uiState.value.showImport)
        assertNotNull(vm.uiState.value.card)

        vm.onUiEvent(CapsuleUiEvent.CancelImport)
        assertFalse(vm.uiState.value.showImport)
    }

    @Test
    fun `open on bench opens the capsule's case and asks to show the bench`() = runTest {
        val e = env()
        val vm = e.viewModel(e.capsuleId)
        val effects = mutableListOf<CapsuleEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.toList(effects) }
        advanceUntilIdle()

        vm.onUiEvent(CapsuleUiEvent.OpenOnBench)
        advanceUntilIdle()

        assertEquals("longest-run", e.holder.openCaseId.value)
        assertEquals(listOf<CapsuleEffect>(CapsuleEffect.ShowBench), effects)
    }

    @Test
    fun `saving and file errors are reported`() = runTest {
        val e = env()
        val vm = e.viewModel(e.capsuleId)
        advanceUntilIdle()

        vm.onUiEvent(CapsuleUiEvent.FileSaved("longest-increasing-run.cproof"))
        assertEquals("Saved longest-increasing-run.cproof", vm.uiState.value.message)
        assertEquals("longest-increasing-run", vm.uiState.value.card?.fileName)

        vm.onUiEvent(CapsuleUiEvent.FileUnreadable("big.cproof is larger than 512 KB, so it is not a capsule."))
        assertTrue(vm.uiState.value.showImport)
        assertEquals("big.cproof is larger than 512 KB, so it is not a capsule.", vm.uiState.value.importError)
    }

    @Test
    fun `lane source is shown without target directives while the capsule keeps its sealed bytes`() = runTest {
        val e = env()
        val vm = e.viewModel(e.capsuleId)
        advanceUntilIdle()

        val suspect = assertNotNull(vm.uiState.value.card).lanes[0]
        assertTrue(suspect.lines.none { "@target" in it }, "Section 6.2: ${suspect.lines}")
        assertTrue(suspect.lines.any { "if (a[i] >= a[i - 1])" in it })
        val proof = assertIs<CapsuleDecode.Decoded>(CapsuleCodec.decode(e.token)).capsule
        assertTrue("//@target" in proof.lanes[0].source, "the embedded source (hashed and verified) is untouched")
        assertEquals(proof.lanes[0].source.trimEnd().lines().size - 1, suspect.lines.size)
    }

    @Test
    fun `a second import while one is running is ignored, so one token is stored once`() = runTest {
        val e = env()
        val proof = assertIs<CapsuleDecode.Decoded>(CapsuleCodec.decode(e.token)).capsule
        val fresh = CapsuleCodec.encode(proof.copy(note = "shared twice"))
        val before = e.use.db.capsules.value.size
        val vm = e.viewModel("")
        advanceUntilIdle()

        vm.onUiEvent(CapsuleUiEvent.ImportToken(fresh))
        vm.onUiEvent(CapsuleUiEvent.ImportToken(fresh)) // a double tap, or Enter and a click
        advanceUntilIdle()

        assertEquals(before + 1, e.use.db.capsules.value.size)
        assertEquals("Imported", vm.uiState.value.message)
        assertFalse(vm.uiState.value.importBusy)
    }

    @Test
    fun `a missing capsule id falls back to import mode with an error`() = runTest {
        val e = env()
        val vm = e.viewModel("missing")
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.error)
        assertTrue(vm.uiState.value.showImport)
    }
}
