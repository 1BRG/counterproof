package dev.counterproof.app.tools

import dev.counterproof.app.data.corpus.CapsuleIndex
import dev.counterproof.app.engine.capsule.CapsuleCodec
import dev.counterproof.app.engine.capsule.CapsuleDecode
import dev.counterproof.app.engine.capsule.CapsuleVerifier
import dev.counterproof.app.engine.capsule.LaneSeal
import dev.counterproof.app.engine.capsule.VerifyOutcome
import dev.counterproof.app.engine.casefile.CaseJson
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.fixtures.readBundledBytes
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The committed golden hashes are current: every bundled case's `referenceSeals["desktop-jvm"]` and every bundled
 * capsule equal a fresh [GoldenHashWriter] seal made now (on the packaged corpus). With `COUNTERPROOF_WRITE_GOLDENS`
 * set, [refreshGoldens] rewrites them first (see [GoldenHashWriter]).
 */
class GoldenHashWriterTest {
    @Test
    fun refreshGoldens() {
        if (System.getenv(GoldenHashWriter.WRITE_ENV).isNullOrBlank()) return
        val report = GoldenHashWriter.write()
        println("GoldenHashWriter: updated ${report.updatedCases}, unchanged ${report.unchangedCases}, capsules ${report.capsules}")
    }

    @Test
    fun everyBundledCaseCarriesItsCurrentDesktopSeals() = runTest {
        val ids = CaseFixtures.corpusIds()
        assertEquals(31, ids.size)
        for (id in ids) {
            val spec = CaseFixtures.loadSpec(id)
            val stored = assertNotNull(spec.manifest.referenceSeals[GoldenHashWriter.PLATFORM], "$id has no desktop-jvm seals; run GoldenHashWriter")
            assertEquals(GoldenHashWriter.freshSeals(spec), stored, "$id: stored desktop-jvm seals are stale; run GoldenHashWriter")
            assertEquals(spec.manifest.lanes.indices.toList(), stored.map { it.lane }, "$id: one seal per lane")
        }
    }

    @Test
    fun bundledCapsulesAreCurrentVerifyAndMatchTheirCaseSeals() = runTest {
        val index = Json.decodeFromString(CapsuleIndex.serializer(), readBundledBytes("${GoldenHashWriter.CAPSULE_DIR}/index.json").decodeToString())
        assertEquals(GoldenHashWriter.BUNDLED_CAPSULE_CASES.map { "$it.cproof" }, index.capsules)
        val verifier = CapsuleVerifier(BenchEngine())
        for ((file, id) in index.capsules.zip(GoldenHashWriter.BUNDLED_CAPSULE_CASES)) {
            val text = readBundledBytes("${GoldenHashWriter.CAPSULE_DIR}/$file").decodeToString()
            val decoded = assertIs<CapsuleDecode.Decoded>(CapsuleCodec.decode(text), file)
            val spec = CaseFixtures.loadSpec(id)
            assertEquals(GoldenHashWriter.capsuleToken(spec), decoded.token, "$file is stale; run GoldenHashWriter")
            assertEquals(id, decoded.capsule.caseId)
            assertEquals(spec.manifest.referenceWitness, decoded.capsule.probe)
            assertEquals(GoldenHashWriter.PLATFORM, decoded.capsule.origin.platform)
            assertIs<VerifyOutcome.Verified>(verifier.verify(decoded.capsule), file)
            assertEquals(spec.manifest.referenceSeals.getValue(GoldenHashWriter.PLATFORM), decoded.capsule.expected.sortedBy { it.lane })
        }
    }

    @Test
    fun writingSealsKeepsOtherPlatformsAndTheAuthoredText() {
        val android = LaneSeal(lane = 0, resultHex = "02", steps = 3, fuel = 9, hashHi = 1, hashLo = 2)
        val desktop = LaneSeal(lane = 0, resultHex = "02", steps = 3, fuel = 9, hashHi = 7, hashLo = 8)
        val authored = """
            {
              "id": "x",
              "title": "X",
              "claim": "REFUTE",
              "family": "test",
              "statement": "s",
              "schema": { "params": [] },
              "lanes": []
            }
        """.trimIndent() + "\n"

        val once = GoldenHashWriter.withSeals(authored, "android", listOf(android))
        val twice = GoldenHashWriter.withSeals(once, GoldenHashWriter.PLATFORM, listOf(desktop))

        assertTrue(twice.startsWith(authored.trimEnd().removeSuffix("}").trimEnd()), "the authored keys are untouched")
        val seals = CaseJson.decodeManifest(twice).referenceSeals
        assertEquals(mapOf("android" to listOf(android), GoldenHashWriter.PLATFORM to listOf(desktop)), seals)
        assertEquals(twice, GoldenHashWriter.withSeals(twice, GoldenHashWriter.PLATFORM, listOf(desktop)), "idempotent")
    }
}
