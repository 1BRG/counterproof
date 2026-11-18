package dev.counterproof.app.presentation.screens.capsule

import dev.counterproof.app.domain.model.CapsuleOriginKind
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.presentation.components.capsule.CapsuleCardUi
import dev.counterproof.app.presentation.components.capsule.CapsuleLaneUi
import dev.counterproof.app.presentation.components.capsule.CapsuleVerifyStatus

/** Capsule screen fixtures for previews, store screenshots (`09-capsule`) and headless UI tests. */
object CapsulePreviewData {
    private val suspectSource = listOf(
        "fun solve(a: IntArray): Int {",
        "    if (a.isEmpty()) return 0",
        "    var best = 1",
        "    var run = 1",
        "    for (i in 1 until a.size) {",
        "        if (a[i] >= a[i - 1]) run++ else run = 1",
        "        best = maxOf(best, run)",
        "    }",
        "    return best",
        "}",
    )

    private val referenceSource = listOf(
        "fun solve(a: IntArray): Int {",
        "    if (a.isEmpty()) return 0",
        "    var best = 1",
        "    var run = 1",
        "    for (i in 1 until a.size) {",
        "        if (a[i] > a[i - 1]) run++ else run = 1",
        "        best = maxOf(best, run)",
        "    }",
        "    return best",
        "}",
    )

    /** `longest-run` sealed on Android, verified here, matching the desktop seal. */
    val verifiedCard = CapsuleCardUi(
        id = "cap-preview",
        title = "Longest increasing run",
        hashHi = -0x63BE0F55ED418829L,
        origin = CapsuleOriginKind.LOCAL,
        originPlatform = "android",
        verify = CapsuleVerifyStatus.Verified,
        stepsTotal = 37,
        laneCount = 2,
        matchesOtherPlatform = true,
        lanes = listOf(
            CapsuleLaneUi(0, "Suspect", LaneRole.SUSPECT, sealed = false, lines = suspectSource, steps = 18),
            CapsuleLaneUi(1, "Reference", LaneRole.REFERENCE, sealed = true, lines = referenceSource, steps = 19),
        ),
        token = "cp1.eyJmb3JtYXQiOjF9.0a1b2c3d",
        caseId = "longest-run",
        note = "Witness [0, 0]: Suspect 2 · Reference 1",
    )

    val verified = CapsuleUiState(card = verifiedCard)

    val mismatch = CapsuleUiState(
        card = verifiedCard.copy(
            origin = CapsuleOriginKind.IMPORTED,
            originPlatform = "desktop-jvm",
            verify = CapsuleVerifyStatus.Mismatch,
            verifyDetail = "Mismatch: lane 1 steps expected 19, got 21",
            matchesOtherPlatform = false,
        ),
    )

    val running = CapsuleUiState(card = verifiedCard.copy(verify = CapsuleVerifyStatus.Running))

    val import = CapsuleUiState(importing = true)

    val importRejected = CapsuleUiState(importing = true, importText = "cp1.garbage.00000000", importError = "The capsule is damaged (checksum mismatch).")
}
