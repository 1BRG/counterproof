package dev.counterproof.app.engine.capsule

import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.util.Base64Url
import dev.counterproof.app.engine.util.StableHash
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Why a text is not a usable capsule. */
sealed interface CapsuleError {
    /** No `cp<format>.<payload>.<check>` token in the text. */
    data object NotACapsule : CapsuleError

    /** The checksum, the Base64URL payload or the JSON is damaged, or the capsule breaks its own invariants. */
    data class Corrupt(val reason: String) : CapsuleError

    /** A capsule format this build does not read. */
    data class UnsupportedFormat(val format: Int) : CapsuleError

    /** Sealed by a different Kite VM version: its fuel, steps and hashes cannot be compared here. */
    data class VmMismatch(val capsule: Int, val local: Int) : CapsuleError
}

/** The result of [CapsuleCodec.decode]. */
sealed interface CapsuleDecode {
    data class Decoded(val capsule: ProofCapsule, val token: String) : CapsuleDecode

    data class Failed(val error: CapsuleError) : CapsuleDecode
}

/**
 * The text form of a [ProofCapsule] (blueprint Section 4.5):
 *
 * 1. JSON with `encodeDefaults = true`, `explicitNulls = false` and the `"type"` class discriminator shared with
 *    `ProbeJson` and `CaseJson`. Field order is declaration order, so the bytes are stable.
 * 2. The UTF-8 bytes as Base64URL without padding.
 * 3. The token `cp1.<payload>.<check>`, where `check` is eight lowercase hex digits of the low 32 bits of FNV-1a 64
 *    over the payload's bytes. A `.cproof` file is the token as UTF-8 text.
 *
 * Decoding never throws: it finds the token in the text (surrounding whitespace, a sentence or a file's trailing
 * newline are fine), checks the prefix's format number, the checksum, the Base64URL, the JSON, `format`, the single
 * input rule and finally the VM version.
 */
object CapsuleCodec {
    const val PREFIX: String = "cp"
    const val FILE_EXTENSION: String = "cproof"

    val json: Json = Json {
        classDiscriminator = "type"
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = false
        prettyPrint = false
    }

    private val TOKEN = Regex("""cp(\d{1,4})\.([A-Za-z0-9_-]+)\.([0-9A-Fa-f]{8})(?![0-9A-Za-z_-])""")

    /** The token for [capsule]. */
    fun encode(capsule: ProofCapsule): String {
        val payload = Base64Url.encode(json.encodeToString(ProofCapsule.serializer(), capsule).encodeToByteArray())
        return "$PREFIX${capsule.format}.$payload.${checksum(payload)}"
    }

    /** Eight lowercase hex digits: the low 32 bits of FNV-1a 64 over [payload]'s bytes. */
    fun checksum(payload: String): String = StableHash.hex(StableHash.fnv64(payload)).takeLast(8)

    /**
     * Decodes the first capsule token in [text]. [localVmVersion] is this build's `Kite.VM_VERSION`; a capsule sealed by
     * another version decodes to [CapsuleError.VmMismatch].
     */
    fun decode(text: String, localVmVersion: Int = Kite.VM_VERSION): CapsuleDecode {
        val match = TOKEN.find(text.trim()) ?: return CapsuleDecode.Failed(CapsuleError.NotACapsule)
        val (formatDigits, payload, check) = match.destructured
        val token = match.value
        val prefixFormat = formatDigits.toIntOrNull() ?: return CapsuleDecode.Failed(CapsuleError.NotACapsule)
        if (prefixFormat != ProofCapsule.FORMAT) return CapsuleDecode.Failed(CapsuleError.UnsupportedFormat(prefixFormat))
        if (checksum(payload) != check.lowercase()) return fail("checksum mismatch")
        val bytes = try {
            Base64Url.decode(payload)
        } catch (e: IllegalArgumentException) {
            return fail("payload is not Base64URL: ${e.message}")
        }
        val element = try {
            json.parseToJsonElement(bytes.decodeToString())
        } catch (e: SerializationException) {
            return fail("payload is not JSON")
        }
        val format = ((element as? JsonObject)?.get("format") as? JsonPrimitive)?.intOrNull ?: return fail("no format field")
        if (format != ProofCapsule.FORMAT) return CapsuleDecode.Failed(CapsuleError.UnsupportedFormat(format))
        val capsule = try {
            json.decodeFromJsonElement(ProofCapsule.serializer(), element)
        } catch (e: SerializationException) {
            return fail("payload is not a capsule: ${e.message?.lineSequence()?.firstOrNull()}")
        } catch (e: IllegalArgumentException) {
            return fail("payload is not a capsule: ${e.message?.lineSequence()?.firstOrNull()}")
        }
        if (!capsule.hasSingleInput) return fail("a capsule carries exactly one of probe and recipe")
        if (capsule.vmVersion != localVmVersion) return CapsuleDecode.Failed(CapsuleError.VmMismatch(capsule.vmVersion, localVmVersion))
        // Normalise the checksum's case so equal capsules always store the same token.
        return CapsuleDecode.Decoded(capsule, if (check == check.lowercase()) token else token.dropLast(8) + check.lowercase())
    }

    /** A human-readable sentence for [error]. */
    fun describe(error: CapsuleError): String = when (error) {
        CapsuleError.NotACapsule -> "This is not a Counterproof capsule."
        is CapsuleError.Corrupt -> "The capsule is damaged (${error.reason})."
        is CapsuleError.UnsupportedFormat -> "Capsule format ${error.format} is not supported by this version."
        is CapsuleError.VmMismatch -> "Sealed with Kite VM ${error.capsule}; this build runs VM ${error.local}."
    }

    private fun fail(reason: String): CapsuleDecode = CapsuleDecode.Failed(CapsuleError.Corrupt(reason))
}
