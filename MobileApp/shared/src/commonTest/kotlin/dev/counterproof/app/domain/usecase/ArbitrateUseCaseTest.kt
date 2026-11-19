package dev.counterproof.app.domain.usecase

import dev.counterproof.app.data.source.local.entity.toEntity
import dev.counterproof.app.data.source.local.entity.toModel
import dev.counterproof.app.domain.model.LaneInfo
import dev.counterproof.app.domain.model.LaneStatus
import dev.counterproof.app.domain.model.Ruling
import dev.counterproof.app.domain.model.RulingDecision
import dev.counterproof.app.domain.model.RulingGuardFlag
import dev.counterproof.app.domain.model.SessionOutcome
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv.Companion.ANAGRAMS
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv.Companion.MERGE
import dev.counterproof.app.domain.usecase.ArbitrateTestEnv.Companion.awaitClass
import dev.counterproof.app.engine.casefile.CaseJson
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.fuzz.ClassStatus
import dev.counterproof.app.engine.fuzz.FuzzEvent
import dev.counterproof.app.engine.fuzz.StopReason
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.serializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * [ArbitrateUseCase] on the real fuzzer and the real bundled `merge-intervals` (A01) and `anagrams` (A04) cases
 * (blueprint Section 4.3, "Applying a ruling").
 */
class ArbitrateUseCaseTest {
    @Test
    fun `ruling a block strikes every active lane outside it, persists the ruling and keeps fuzzing the survivors`() = runTest(timeout = 3.minutes) {
        val e = ArbitrateTestEnv(this)
        e.install(MERGE)
        val session = e.open(MERGE)
        assertEquals((0..6).toSet(), session.activeLanes)
        assertNull(session.sessionId, "the Room session starts lazily")

        val cls = session.awaitClass { open -> open.firstOrNull { it.partition.blocks.size >= 3 } }
        val keep = cls.partition.blockOf(0)
        val outcome = session.rule(cls.id, ArbitrateDecision.Block(keep), thinkMillis = 1_200).getOrThrow()

        val expectedStruck = (0..6).filter { it !in cls.partition.blocks[keep] }
        assertEquals(expectedStruck, outcome.struckLanes)
        assertEquals((0..6).toSet() - expectedStruck.toSet(), outcome.activeLanes)
        assertEquals(outcome.activeLanes, session.activeLanes)
        assertFalse(outcome.closed)
        assertNull(outcome.ruling.matchedTruth, "never revealed before the case is closed")

        val stored = e.rulings.byCase(MERGE).getOrThrow().single()
        assertEquals(RulingDecision.BLOCK, stored.decision)
        assertEquals(keep, stored.chosenBlock)
        assertEquals(cls.key, stored.classKey)
        assertEquals(cls.partition.signature, stored.partitionSignature)
        assertEquals(cls.representative, stored.representative)
        assertEquals(cls.outputsByBlock, stored.outputsByBlock)
        assertEquals(expectedStruck, stored.struckLanes)
        assertEquals(true, stored.matchedTruth, "the kept block holds both truth lanes (0 and 1)")
        assertEquals(1_200, stored.thinkMillis)
        assertEquals(cls.partition.blocks.indexOf(cls.partition.majority()), stored.majorityBlock)

        val lanes = e.cases.getLanes(MERGE).getOrThrow()
        for (lane in lanes) {
            if (lane.ordinal in expectedStruck) {
                assertEquals(LaneStatus.STRUCK, lane.status, "lane ${lane.ordinal}")
                assertEquals(stored.id, lane.struckByRulingId)
            } else {
                assertEquals(LaneStatus.ACTIVE, lane.status, "lane ${lane.ordinal}")
            }
        }

        val sessionId = assertNotNull(session.sessionId)
        assertEquals(sessionId, stored.sessionId)
        assertNotNull(e.sessions.get(sessionId).getOrThrow())
        val witness = e.witnesses.observeByCase(MERGE).first().single()
        assertEquals(cls.representative, witness.minimalProbe)
        assertEquals(cls.key, witness.classKey)
        assertEquals(sessionId, witness.sessionId)

        assertTrue(outcome.events.any { it is FuzzEvent.ClassUpdated && it.cls.id == cls.id }, "the ruled class reports its new state")
        val next = session.runEpoch()
        assertTrue(next.any { it is FuzzEvent.Progress }, "the fuzzer continues after the strike")
        for (c in session.classes) assertTrue(c.partition.lanes.all { it in session.activeLanes } || !c.isOpen, "open classes only hold survivors: ${c.partition}")
        assertFalse(session.classes.any { it.isOpen && it.partition.blocks.size < 2 })
    }

    @Test
    fun `both acceptable strikes nothing and leaves an open clause`() = runTest(timeout = 3.minutes) {
        val e = ArbitrateTestEnv(this)
        e.install(MERGE)
        val session = e.open(MERGE)
        val cls = session.awaitClass { open -> open.firstOrNull() }

        val outcome = session.rule(cls.id, ArbitrateDecision.BothAcceptable).getOrThrow()

        assertEquals(emptyList(), outcome.struckLanes)
        assertEquals((0..6).toSet(), session.activeLanes)
        val updated = outcome.events.filterIsInstance<FuzzEvent.ClassUpdated>().single { it.cls.id == cls.id }.cls
        assertEquals(ClassStatus.OpenClause, updated.status)
        assertEquals(ClassStatus.OpenClause, session.classes.single { it.id == cls.id }.status)
        val stored = e.rulings.byCase(MERGE).getOrThrow().single()
        assertEquals(RulingDecision.BOTH, stored.decision)
        assertNull(stored.matchedTruth, "both acceptable is never matched against the truth")
        assertTrue(e.cases.getLanes(MERGE).getOrThrow().none { it.isStruck })
        assertTrue(session.rule(cls.id, ArbitrateDecision.Block(0)).isFailure, "a class is ruled once")
    }

    @Test
    fun `neither strikes lanes that differ from the expected output, or the whole class without one, and closes the case`() = runTest(timeout = 3.minutes) {
        val e = ArbitrateTestEnv(this)
        e.install(ANAGRAMS)
        val session = e.open(ANAGRAMS)
        // XOR of codes (lane 3) alone, or sum of codes (lane 2) alone.
        val xor = session.awaitClass { open -> open.firstOrNull { it.partition.signature == "0,1,2|3" } }
        val expected = xor.outputsByBlock[0]

        val first = session.rule(xor.id, ArbitrateDecision.Neither(" $expected ")).getOrThrow()

        assertEquals(listOf(3), first.struckLanes, "only the lane whose output differs from \"$expected\"")
        assertEquals(setOf(0, 1, 2), session.activeLanes)
        val ruled = e.rulings.byCase(ANAGRAMS).getOrThrow().single()
        assertEquals(RulingDecision.NEITHER, ruled.decision)
        assertEquals(expected, ruled.expected, "stored trimmed")
        assertEquals(true, ruled.matchedTruth, "the kept lanes hold the truth lanes 0 and 1")
        assertTrue(session.classes.none { it.isOpen && 3 in it.partition.lanes }, "lane 3 left every open class")

        val sum = session.awaitClass { open -> open.firstOrNull { it.partition.signature == "0,1|2" } }
        val last = session.rule(sum.id, ArbitrateDecision.Neither()).getOrThrow()

        assertEquals(listOf(0, 1, 2), last.struckLanes, "no expected output: every lane of the class")
        assertTrue(session.activeLanes.isEmpty())
        assertTrue(last.closed)
        assertTrue(session.isComplete)
        assertEquals(false, last.ruling.matchedTruth, "revealed once closed: striking the truth lanes was wrong")
        assertNotNull(e.cases.getCase(ANAGRAMS).getOrThrow()!!.closedAt)
        val finished = e.sessions.get(session.sessionId!!).getOrThrow()!!
        assertEquals(SessionOutcome.WITNESS, finished.outcome)
        assertTrue(e.cases.getLanes(ANAGRAMS).getOrThrow().all { it.isStruck })
        assertTrue(session.rule(sum.id, ArbitrateDecision.BothAcceptable).isFailure, "no rulings after completion")
    }

    @Test
    fun `blocking every wrong lane then finishing the fuzzer closes the case`() = runTest(timeout = 3.minutes) {
        val e = ArbitrateTestEnv(this)
        e.install(ANAGRAMS)
        val session = e.open(ANAGRAMS, maxEpochs = 6)
        val xor = session.awaitClass { open -> open.firstOrNull { it.partition.signature == "0,1,2|3" } }
        session.rule(xor.id, ArbitrateDecision.Block(0)).getOrThrow()
        val sum = session.awaitClass(epochs = 6) { open -> open.firstOrNull { it.partition.signature == "0,1|2" } }
        val outcome = session.rule(sum.id, ArbitrateDecision.Block(0)).getOrThrow()
        assertFalse(outcome.closed, "two truth lanes remain and the fuzzer has not finished")
        assertEquals(setOf(0, 1), session.activeLanes)

        val rest = session.events.toList() // runs the remaining epochs to MaxEpochs
        val end = rest.last()

        assertTrue(end is FuzzEvent.Finished && end.reason == StopReason.MaxEpochs, "ended with $end")
        assertTrue(session.isComplete)
        assertTrue(session.isClosed)
        assertNotNull(e.cases.getCase(ANAGRAMS).getOrThrow()!!.closedAt)
        val stored = e.rulings.byCase(ANAGRAMS).getOrThrow()
        assertEquals(listOf(true, true), stored.map { it.matchedTruth })
        assertEquals(listOf(listOf(3), listOf(2)), stored.map { it.struckLanes })
    }

    /** Completes `anagrams` (A04) by keeping lane 0's block twice, then letting the fuzzer finish. */
    private suspend fun ArbitrationSession.complete() {
        val xor = awaitClass { open -> open.firstOrNull { it.partition.signature == "0,1,2|3" } }
        rule(xor.id, ArbitrateDecision.Block(0)).getOrThrow()
        val sum = awaitClass(epochs = 6) { open -> open.firstOrNull { it.partition.signature == "0,1|2" } }
        rule(sum.id, ArbitrateDecision.Block(0)).getOrThrow()
        events.toList()
        assertTrue(isComplete)
    }

    /**
     * Audit of Epic 8: a reset keeps the case closed, so "closed" alone must not reveal truth to the fresh arbitration.
     * Before the fix the re-run session reported the truth revealed from its first card.
     */
    @Test
    fun `truth stays hidden through an arbitration re-run after a reset until it completes again`() = runTest(timeout = 3.minutes) {
        val e = ArbitrateTestEnv(this)
        e.install(ANAGRAMS)
        e.open(ANAGRAMS, maxEpochs = 6).complete()
        assertTrue(e.open(ANAGRAMS, maxEpochs = 6).isTruthRevealed, "a concluded arbitration shows its truth when reopened")

        e.now += 1_000
        e.arbitrate.reset(ANAGRAMS).getOrThrow()
        val rerun = e.open(ANAGRAMS, maxEpochs = 6)
        assertTrue(rerun.isClosed, "the case stays closed")
        assertFalse(rerun.isTruthRevealed, "but its truth is hidden again")
        val cls = rerun.awaitClass { open -> open.firstOrNull { it.partition.signature == "0,1,2|3" } }
        val outcome = rerun.rule(cls.id, ArbitrateDecision.Block(0)).getOrThrow()
        assertNull(outcome.ruling.matchedTruth)
        assertFalse(rerun.isTruthRevealed)
        val closedAt = e.cases.getCase(ANAGRAMS).getOrThrow()!!.closedAt
        assertFalse(ArbitrateUseCase.revealsTruth(closedAt, e.rulings.byCase(ANAGRAMS).getOrThrow(), e.sessions), "the Debrief rule agrees")
        assertFalse(e.open(ANAGRAMS, maxEpochs = 6).isTruthRevealed, "an unfinished re-run reopened still hides it")

        val sum = rerun.awaitClass(epochs = 6) { open -> open.firstOrNull { it.partition.signature == "0,1|2" } }
        rerun.rule(sum.id, ArbitrateDecision.Block(0)).getOrThrow()
        rerun.events.toList()
        assertTrue(rerun.isComplete)
        assertTrue(rerun.isTruthRevealed, "completing the re-run reveals it")
        assertTrue(ArbitrateUseCase.revealsTruth(closedAt, e.rulings.byCase(ANAGRAMS).getOrThrow(), e.sessions), "its session finished")
        assertTrue(e.open(ANAGRAMS, maxEpochs = 6).isTruthRevealed, "and reopening the completed re-run shows it")
    }

    @Test
    fun `truth is revealed by rulings that predate the first close or sit in a finished session`() {
        fun ruling(at: Long, session: String = "s") = Ruling(
            id = "r$at", caseId = "c", sessionId = session, classKey = "k", partitionSignature = "0|1",
            representative = Probe(ProbeValue.IntervalsV(emptyList())), outputsByBlock = listOf("a", "b"),
            decision = RulingDecision.BLOCK, chosenBlock = 0, majorityBlock = 0, matchedTruth = true, thinkMillis = 0, decidedAt = at,
        )
        assertFalse(ArbitrateUseCase.truthRevealed(null, listOf(ruling(5))), "an open case")
        assertTrue(ArbitrateUseCase.truthRevealed(10, listOf(ruling(5), ruling(10))))
        assertFalse(ArbitrateUseCase.truthRevealed(10, emptyList()), "closed, then reset: nothing stored")
        assertFalse(ArbitrateUseCase.truthRevealed(10, listOf(ruling(11), ruling(12))), "a re-run in progress")
        assertTrue(ArbitrateUseCase.truthRevealed(10, listOf(ruling(11, "done"), ruling(12)), finishedSessions = setOf("done")), "a completed re-run")
    }

    @Test
    fun `reset deletes the rulings and restores every lane`() = runTest(timeout = 3.minutes) {
        val e = ArbitrateTestEnv(this)
        e.install(MERGE)
        val session = e.open(MERGE)
        val cls = session.awaitClass { open -> open.firstOrNull { it.partition.blocks.size >= 2 } }
        session.rule(cls.id, ArbitrateDecision.Block(cls.partition.blockOf(0))).getOrThrow()
        assertTrue(e.cases.getLanes(MERGE).getOrThrow().any { it.isStruck })

        e.arbitrate.reset(MERGE).getOrThrow()

        assertEquals(emptyList(), e.rulings.byCase(MERGE).getOrThrow())
        assertTrue(e.cases.getLanes(MERGE).getOrThrow().none { it.isStruck || it.struckByRulingId != null })
        assertEquals((0..6).toSet(), e.open(MERGE).activeLanes, "a reopened arbitration fuzzes every lane again")
    }

    @Test
    fun `a reopened arbitration resumes with the surviving lanes`() = runTest(timeout = 3.minutes) {
        val e = ArbitrateTestEnv(this)
        e.install(MERGE)
        val session = e.open(MERGE)
        val cls = session.awaitClass { open -> open.firstOrNull { it.partition.blocks.size >= 2 } }
        val outcome = session.rule(cls.id, ArbitrateDecision.Block(cls.partition.blockOf(0))).getOrThrow()

        assertEquals(outcome.activeLanes, e.open(MERGE, seed = 99).activeLanes)
        assertTrue(e.arbitrate.open("no-such-case").isFailure)
    }

    @Test
    fun `matched truth keeps the whole truth set, ignores both acceptable and needs stored truth`() {
        fun lane(i: Int, truth: Boolean?) = LaneInfo(LaneInfo.idOf("c", i), "c", i, "L$i", LaneRole.VARIANT, false, "", LaneInfo.ORIGIN_AUTHORED, truthCorrect = truth)
        val lanes = listOf(lane(0, true), lane(1, true), lane(2, false), lane(3, false))
        val partition = listOf(listOf(0, 1, 3), listOf(2))

        assertEquals(true, ArbitrateUseCase.matchedTruth(lanes, partition, RulingDecision.BLOCK, setOf(0, 1, 3)), "a block may hold unexposed wrong lanes")
        assertEquals(false, ArbitrateUseCase.matchedTruth(lanes, partition, RulingDecision.BLOCK, setOf(2)))
        assertEquals(false, ArbitrateUseCase.matchedTruth(lanes, partition, RulingDecision.NEITHER, emptySet()))
        assertEquals(true, ArbitrateUseCase.matchedTruth(lanes, listOf(listOf(2), listOf(3)), RulingDecision.NEITHER, emptySet()), "no truth lane in the class")
        assertNull(ArbitrateUseCase.matchedTruth(lanes, partition, RulingDecision.BOTH, setOf(0, 1, 2, 3)))
        assertNull(ArbitrateUseCase.matchedTruth(lanes.map { it.copy(truthCorrect = null) }, partition, RulingDecision.BLOCK, setOf(0, 1, 3)))
    }

    @Test
    fun `a ruling survives the entity round trip and hides its truth until closed`() {
        val ruling = Ruling(
            id = "r1",
            caseId = MERGE,
            sessionId = "s1",
            classKey = "0,1|2#00ff",
            partitionSignature = "0,1|2",
            representative = Probe(ProbeValue.IntervalsV(listOf(IntervalV(0, 1), IntervalV(1, 1)))),
            outputsByBlock = listOf("[Interval(0, 1)]", "[]"),
            decision = RulingDecision.NEITHER,
            expected = "say \"hi\"",
            majorityBlock = 0,
            guardFlags = listOf(RulingGuardFlag(1, Guard.OrderInsensitive("intervals")), RulingGuardFlag(0, Guard.Idempotent)),
            struckLanes = listOf(2),
            matchedTruth = false,
            thinkMillis = 4,
            decidedAt = 5,
        )
        val entity = ruling.toEntity()

        assertEquals(ruling, entity.toModel())
        assertEquals("NEITHER", entity.decision)
        assertEquals("[2]", entity.struckLanesJson)
        assertTrue(entity.guardFlagsJson.contains("\"order-insensitive\""), entity.guardFlagsJson)
        assertEquals("say \"hi\"", CaseJson.json.decodeFromString(String.serializer(), entity.expectedJson!!))
        assertEquals(listOf(listOf(0, 1), listOf(2)), ruling.partition.blocks)
        assertNull(ruling.revealedIf(caseClosed = false).matchedTruth)
        assertEquals(false, ruling.revealedIf(caseClosed = true).matchedTruth)
    }
}
