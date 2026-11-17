package dev.counterproof.app.engine.probe

import kotlinx.serialization.json.Json

/**
 * The readable form of probes for manifests, telemetry and agent tools, e.g.
 * `{"values":[{"type":"ints","values":[3,9,9]}]}`. [ProbeCodec] remains the canonical byte form.
 */
object ProbeJson {
    val json: Json = Json {
        classDiscriminator = "type"
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    fun encode(probe: Probe): String = json.encodeToString(Probe.serializer(), probe)

    fun decode(json: String): Probe = this.json.decodeFromString(Probe.serializer(), json)

    fun encodeValue(value: ProbeValue): String = json.encodeToString(ProbeValue.serializer(), value)

    fun decodeValue(json: String): ProbeValue = this.json.decodeFromString(ProbeValue.serializer(), json)
}
