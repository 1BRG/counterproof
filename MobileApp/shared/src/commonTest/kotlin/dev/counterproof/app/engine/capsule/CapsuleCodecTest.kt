package dev.counterproof.app.engine.capsule

import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.tunnel.ProbeRecipe
import dev.counterproof.app.engine.util.Base64Url
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.engine.vm.trace.TraceHash
import dev.counterproof.app.fixtures.CaseFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The `cp1.<payload>.<check>` token: round trips, its exact shape, and every decode failure. */
class CapsuleCodecTest {
    private val origin = CapsuleOrigin(ProofCapsule.PLATFORM_DESKTOP, "1.0.0", 1_700_000_000_000L)

    private val sealed: ProofCapsule by lazy {
        CaseFixtures.engine.seal(CaseFixtures.longestRun(), Probe(ProbeValue.IntArrV(listOf(0, 0))), origin, note = "plateau")
    }

    private fun decoded(text: String): ProofCapsule = assertIs<CapsuleDecode.Decoded>(CapsuleCodec.decode(text)).capsule

    private fun error(text: String): CapsuleError = assertIs<CapsuleDecode.Failed>(CapsuleCodec.decode(text)).error

    /** A token around arbitrary [json], with a correct checksum. */
    private fun tokenOf(json: String, format: Int = 1): String {
        val payload = Base64Url.encode(json.encodeToByteArray())
        return "cp$format.$payload.${CapsuleCodec.checksum(payload)}"
    }

    @Test
    fun `a probe capsule round-trips through its token`() {
        val token = CapsuleCodec.encode(sealed)

        assertEquals(sealed, decoded(token))
        assertEquals(token, CapsuleCodec.encode(decoded(token)), "re-encoding gives the same bytes")
        assertEquals(token, CapsuleCodec.encode(sealed), "encoding is deterministic")
    }

    @Test
    fun `a recipe capsule round-trips`() {
        val recipe = ProbeRecipe("random", 16, seed = 7, defaults = Probe(ProbeValue.IntArrV(listOf(0))))
        val capsule = sealed.copy(probe = null, recipe = recipe)

        assertEquals(capsule, decoded(CapsuleCodec.encode(capsule)))
    }

    @Test
    fun `the token is cp1, Base64URL without padding, and the low 32 bits of FNV-1a 64`() {
        val token = CapsuleCodec.encode(sealed)
        val parts = token.split('.')

        assertEquals(3, parts.size)
        assertEquals("cp1", parts[0])
        assertTrue(Regex("[A-Za-z0-9_-]+").matches(parts[1]), "URL-safe alphabet, no '=' padding")
        assertTrue(Regex("[0-9a-f]{8}").matches(parts[2]))
        val fnv = StableHash.fnv64(parts[1].encodeToByteArray())
        assertEquals((fnv and 0xFFFFFFFFL).toString(16).padStart(8, '0'), parts[2])

        val json = Base64Url.decode(parts[1]).decodeToString()
        assertTrue(json.startsWith("""{"format":1,"vmVersion":${Kite.VM_VERSION},"caseId":"longest-run""""), json)
        assertTrue(""""type":"ints"""" in json, "probes use the shared \"type\" discriminator")
        assertTrue("\"recipe\"" !in json, "nulls are left out")
    }

    @Test
    fun `tokens are found inside surrounding text and an uppercase checksum is accepted`() {
        val token = CapsuleCodec.encode(sealed)

        assertEquals(sealed, decoded("  Here is my proof: $token\n"))
        val upper = token.dropLast(8) + token.takeLast(8).uppercase()
        val result = assertIs<CapsuleDecode.Decoded>(CapsuleCodec.decode(upper))
        assertEquals(token, result.token, "the stored token is normalised to lowercase")
    }

    @Test
    fun `a damaged checksum or payload is corrupt`() {
        val token = CapsuleCodec.encode(sealed)
        val lastDigit = token.last()
        val badCheck = token.dropLast(1) + (if (lastDigit == '0') '1' else '0')
        assertIs<CapsuleError.Corrupt>(error(badCheck))

        val parts = token.split('.')
        val payload = parts[1]
        val flipped = payload.substring(0, 10) + (if (payload[10] == 'A') 'B' else 'A') + payload.substring(11)
        assertIs<CapsuleError.Corrupt>(error("cp1.$flipped.${parts[2]}"))

        assertIs<CapsuleError.Corrupt>(error(tokenOf("not json at all")))
        assertIs<CapsuleError.Corrupt>(error(tokenOf("""{"format":1,"title":"no fields"}""")))
        assertIs<CapsuleError.Corrupt>(error(tokenOf("[1, 2, 3]")))
    }

    @Test
    fun `a capsule must carry exactly one of probe and recipe`() {
        val recipe = ProbeRecipe("random", 4, 1, Probe(ProbeValue.IntArrV(listOf(0))))
        val both = CapsuleCodec.json.encodeToString(ProofCapsule.serializer(), sealed.copy(recipe = recipe))
        val neither = CapsuleCodec.json.encodeToString(ProofCapsule.serializer(), sealed.copy(probe = null))

        assertIs<CapsuleError.Corrupt>(error(tokenOf(both)))
        assertIs<CapsuleError.Corrupt>(error(tokenOf(neither)))
    }

    @Test
    fun `plain text is not a capsule`() {
        assertEquals(CapsuleError.NotACapsule, error(""))
        assertEquals(CapsuleError.NotACapsule, error("hello world"))
        assertEquals(CapsuleError.NotACapsule, error("cp1.only-two-parts"))
        assertEquals(CapsuleError.NotACapsule, error("cp1..0123abcd"))
    }

    @Test
    fun `other formats are unsupported, by prefix or by field`() {
        assertEquals(CapsuleError.UnsupportedFormat(2), error(tokenOf("{}", format = 2)))
        val inner = CapsuleCodec.json.encodeToString(ProofCapsule.serializer(), sealed.copy(format = 2))
        assertEquals(CapsuleError.UnsupportedFormat(2), error(tokenOf(inner)))
    }

    @Test
    fun `a capsule from another VM version is a VM mismatch`() {
        val token = tokenOf(CapsuleCodec.json.encodeToString(ProofCapsule.serializer(), sealed.copy(vmVersion = 99)))

        assertEquals(CapsuleError.VmMismatch(capsule = 99, local = Kite.VM_VERSION), error(token))
        assertTrue("VM 99" in CapsuleCodec.describe(CapsuleError.VmMismatch(99, 1)))
    }

    @Test
    fun `seal glyph bits are deterministic and in range`() {
        assertEquals(SealGlyphBits(0, 2, 0), SealGlyphBits.of(TraceHash(0, 0, 0, 0)))
        val packed = 0x7FFFL or (3L shl 15) or (6L shl 17)
        assertEquals(SealGlyphBits(cells = 0x7FFF, rings = 4, hue = 6), SealGlyphBits.of(TraceHash(packed, 99, 1, 1)))
        assertEquals(0, SealGlyphBits.of((7L shl 17)).hue, "hue 7 wraps to 0")

        val rng = Rng(42)
        repeat(2_000) {
            val hi = rng.nextLong()
            val bits = SealGlyphBits.of(TraceHash(hi, rng.nextLong(), 3, 4))
            assertEquals(bits, SealGlyphBits.of(hi), "the same hash always draws the same glyph")
            assertTrue(bits.cells in 0..0x7FFF)
            assertTrue(bits.rings in 2..4)
            assertTrue(bits.hue in 0..6)
        }
        val sample = SealGlyphBits.of(0b10L)
        assertTrue(sample.filled(0, 1))
        assertTrue(!sample.filled(0, 0))
    }
}
