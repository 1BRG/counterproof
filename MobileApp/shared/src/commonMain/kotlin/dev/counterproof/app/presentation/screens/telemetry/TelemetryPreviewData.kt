package dev.counterproof.app.presentation.screens.telemetry

import dev.counterproof.app.domain.model.TelemetryTypeCount

/** Sample states for previews, screenshots and headless UI tests. */
object TelemetryPreviewData {
    val off = TelemetryUiState(loading = false, optIn = false)

    val recording = TelemetryUiState(
        loading = false,
        optIn = true,
        participantShort = "3f6c1e0a",
        count = 4,
        pending = 3,
        typeCounts = listOf(
            TelemetryTypeCount("case.opened", 1),
            TelemetryTypeCount("consent.changed", 1),
            TelemetryTypeCount("probe.committed", 2),
        ),
        rows = listOf(
            TelemetryRowUi(
                seq = 4,
                time = "2026-11-28T14:03:11Z",
                type = "probe.committed",
                caseId = "longest-run",
                payload = """{"ordinal":2,"probe":{"values":[{"type":"ints","values":[3,9,9]}]},"valid":true,"split":true}""",
            ),
            TelemetryRowUi(
                seq = 3,
                time = "2026-11-28T14:02:58Z",
                type = "probe.committed",
                caseId = "longest-run",
                payload = """{"ordinal":1,"probe":{"values":[{"type":"ints","values":[1,2]}]},"valid":true,"split":false}""",
            ),
            TelemetryRowUi(seq = 2, time = "2026-11-28T14:02:40Z", type = "case.opened", caseId = "longest-run", payload = """{"claim":"REFUTE","family":"off-by-one"}"""),
            TelemetryRowUi(seq = 1, time = "2026-11-28T14:02:31Z", type = "consent.changed", caseId = null, payload = """{"optIn":true}""", exported = true),
        ),
    )
}
