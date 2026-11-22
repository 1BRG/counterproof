@file:OptIn(ExperimentalUuidApi::class)

package dev.counterproof.app.data.telemetry

import dev.counterproof.app.data.repository.SettingsRepository
import dev.counterproof.app.data.source.local.dao.TelemetryEventDao
import dev.counterproof.app.data.source.local.entity.TelemetryEventEntity
import dev.counterproof.app.domain.model.AppSettings
import dev.counterproof.app.util.extensions.nowEpochMillis
import dev.counterproof.app.util.logging.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * The opt-in telemetry log (blueprint Section 5.4): a local, append-only event log that exists only after the person
 * opted in. Nothing is uploaded.
 *
 * - [log] never suspends and never throws. It is a strict no-op unless `telemetryOptIn` is on and a participant id
 *   exists. Rows go through a buffered channel (256, oldest dropped on overflow) to a single writer on the application
 *   scope; a failing insert is logged and the writer keeps going.
 * - [setOptIn] is the only way the opt-in changes: turning it on marks the consent asked, creates the random
 *   participant id on first use and records `consent.changed`; turning it off records `consent.changed` first (so the
 *   opt-out is in the log) and never logs anything for someone who was not opted in.
 * - [NoOp] logs nothing (tests and previews that do not care about telemetry).
 *
 * Callers pass only what the thesis needs: never API keys, model replies, imported case sources or device identifiers.
 */
class TelemetryLogger private constructor(private val sink: Sink?) {
    constructor(
        dao: TelemetryEventDao,
        settings: SettingsRepository,
        scope: CoroutineScope,
        clock: () -> Long = ::nowEpochMillis,
        newParticipantId: () -> String = { Uuid.random().toString() },
    ) : this(Sink(dao, settings, scope, clock, newParticipantId))

    private class Sink(
        val dao: TelemetryEventDao,
        val settings: SettingsRepository,
        scope: CoroutineScope,
        val clock: () -> Long,
        val newParticipantId: () -> String,
    ) {
        /** Rows logged and not yet written (or dropped); [flush] waits for zero. */
        val inFlight = MutableStateFlow(0)

        val queue = Channel<TelemetryEventEntity>(
            capacity = QUEUE_CAPACITY,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
            onUndeliveredElement = { inFlight.update { it - 1 } },
        )

        init {
            scope.launch {
                for (row in queue) {
                    try {
                        dao.insert(row)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        report("Telemetry: could not store a ${row.type} event", e)
                    } finally {
                        inFlight.update { it - 1 }
                    }
                }
            }
        }
    }

    /** True when [settings] would record events right now. */
    val isRecording: Boolean get() = sink?.settings?.settings?.value?.let(::records) == true

    /**
     * Queues one event of [type] when the person has opted in; otherwise does nothing. Never suspends and never throws
     * (a payload that fails to build is dropped).
     */
    fun log(type: String, sessionId: String? = null, caseId: String? = null, data: JsonObjectBuilder.() -> Unit = {}) {
        val s = sink ?: return
        try {
            val current = s.settings.settings.value ?: return
            if (!records(current)) return
            val row = TelemetryEventEntity(
                type = type,
                at = s.clock(),
                participant = current.participantId,
                sessionId = sessionId,
                caseId = caseId,
                payloadJson = buildJsonObject(data).toString(),
            )
            s.inFlight.update { it + 1 }
            if (!s.queue.trySend(row).isSuccess) s.inFlight.update { it - 1 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report("Telemetry: dropped a $type event", e)
        }
    }

    /**
     * Turns recording on or off (the consent sheet's "Record my sessions" and the Telemetry screen's switch). Both
     * directions mark the consent as asked. A change is logged as `consent.changed`; setting the current value again
     * changes nothing and logs nothing. Returns the settings afterwards (null for [NoOp]).
     */
    suspend fun setOptIn(optIn: Boolean): AppSettings? {
        val s = sink ?: return null
        val before = s.settings.current()
        if (optIn) {
            val after = s.settings.update {
                it.copy(consentAsked = true, telemetryOptIn = true, participantId = it.participantId.ifBlank { s.newParticipantId() })
            }
            if (!records(before)) log(TelemetryEvents.CONSENT_CHANGED) { put("optIn", true) }
            return after
        }
        // Recorded while still opted in, so the opt-out is in the log; nothing is ever logged for a non-participant.
        if (records(before)) log(TelemetryEvents.CONSENT_CHANGED) { put("optIn", false) }
        return s.settings.update { it.copy(consentAsked = true, telemetryOptIn = false) }
    }

    /** "Not now" (or dismissing the consent sheet): the sheet never shows again and nothing is recorded. */
    suspend fun declineConsent(): AppSettings? = sink?.settings?.update { it.copy(consentAsked = true) }

    /** Waits until every event logged so far has been written (or dropped). Tests and the exporter use it. */
    suspend fun flush() {
        sink?.inFlight?.first { it <= 0 }
    }

    /**
     * Waits for every queued event to be written, then deletes every stored event (own and imported). Clear user data
     * calls it once recording has stopped, so no event logged before (or during) the wipe is written after it.
     */
    suspend fun purgeStored() {
        val s = sink ?: return
        flush()
        s.dao.deleteAll()
    }

    private fun records(settings: AppSettings): Boolean = settings.telemetryOptIn && settings.participantId.isNotBlank()

    companion object {
        const val QUEUE_CAPACITY = 256

        /** Logs a telemetry failure; a logger that cannot log (no Koin yet) must not kill the writer. */
        private fun report(message: String, error: Throwable) {
            try {
                AppLogger.e(message, error)
            } catch (e: Throwable) {
                // Nothing else to tell (an uninitialised logger fails in its initializer): telemetry never takes the app down.
            }
        }

        /** A logger that never records anything. */
        val NoOp: TelemetryLogger = TelemetryLogger(null)
    }
}
