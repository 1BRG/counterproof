package dev.counterproof.app.domain.model

import dev.counterproof.app.engine.probe.Probe

/** One committed probe of a session, with the Gauge reading it produced. */
data class ProbeAttempt(
    val id: String,
    val sessionId: String,
    /** 1-based position within the session. */
    val ordinal: Int,
    val probe: Probe,
    val valid: Boolean,
    val split: Boolean,
    val proximity: Float,
    val gateIndex: Int,
    val gateCount: Int,
    val pathSignature: Long,
    val elements: Int,
    /** Set by the Debrief's classifier once the session is concluded. */
    val grade: String? = null,
    /** The brush id when the probe came from a brush. */
    val viaBrush: String? = null,
    val thinkMillis: Long,
    val createdAt: Long,
)
