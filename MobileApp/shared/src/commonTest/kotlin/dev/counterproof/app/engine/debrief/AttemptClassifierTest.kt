package dev.counterproof.app.engine.debrief

import dev.counterproof.app.engine.debrief.AttemptGrade.Advance
import dev.counterproof.app.engine.debrief.AttemptGrade.Drift
import dev.counterproof.app.engine.debrief.AttemptGrade.Echo
import dev.counterproof.app.engine.debrief.AttemptGrade.Hold
import dev.counterproof.app.engine.debrief.AttemptGrade.MinimalWitness
import dev.counterproof.app.engine.debrief.AttemptGrade.NearMiss
import dev.counterproof.app.engine.debrief.AttemptGrade.OutOfContract
import dev.counterproof.app.engine.debrief.AttemptGrade.Witness
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.probe.ProbeValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AttemptClassifierTest {
    private fun size(vararg xs: Int) = ProbeSize.of(Probe(ProbeValue.IntArrV(xs.toList())))

    private fun facts(
        ordinal: Int,
        proximity: Float,
        valid: Boolean = true,
        split: Boolean = false,
        path: Long = ordinal.toLong(),
        size: ProbeSize = size(1, 2, 3),
        reducedSize: ProbeSize? = null,
    ) = AttemptFacts(ordinal, valid, split, proximity, path, size, reducedSize)

    private fun grades(vararg attempts: AttemptFacts) = AttemptClassifier.classify(attempts.toList()).map { it.grade }

    @Test
    fun `out of contract wins over everything, even a split`() {
        assertEquals(listOf(OutOfContract), grades(facts(1, 1f, valid = false, split = true)))
    }

    @Test
    fun `a split is a witness until reduction shows it is minimal`() {
        val found = size(7, 3, 3, 9)
        assertEquals(listOf(Witness), grades(facts(1, 1f, split = true, size = found)))
        assertEquals(listOf(Witness), grades(facts(1, 1f, split = true, size = found, reducedSize = size(0, 0))))
        assertEquals(listOf(MinimalWitness), grades(facts(1, 1f, split = true, size = found, reducedSize = size(7, 3, 3, 9))))
    }

    @Test
    fun `reducibleBy is one minus reduced over found elements`() {
        val graded = AttemptClassifier.classify(listOf(facts(1, 1f, split = true, size = size(1, 2, 3, 4), reducedSize = size(0))))
        assertEquals(0.75f, graded.single().reducibleBy)
        assertNull(AttemptClassifier.classify(listOf(facts(1, 1f, split = true))).single().reducibleBy)
        assertNull(AttemptClassifier.classify(listOf(facts(1, 0.5f))).single().reducibleBy)
    }

    @Test
    fun `near miss only the first time proximity reaches 0_90`() {
        assertEquals(
            listOf(Advance, NearMiss, Hold),
            grades(facts(1, 0.5f), facts(2, 0.92f), facts(3, 0.93f)),
        )
    }

    @Test
    fun `advance needs more than eps over the best so far`() {
        assertEquals(
            listOf(Advance, Advance, Hold),
            grades(facts(1, 0.30f), facts(2, 0.40f), facts(3, 0.41f)),
        )
    }

    @Test
    fun `echo repeats an earlier path at the same proximity`() {
        assertEquals(
            listOf(Advance, Hold, Echo),
            grades(facts(1, 0.5f, path = 7), facts(2, 0.49f, path = 8), facts(3, 0.505f, path = 7)),
        )
    }

    @Test
    fun `the same path at a different proximity is not an echo`() {
        assertEquals(listOf(Advance, Drift), grades(facts(1, 0.5f, path = 7), facts(2, 0.2f, path = 7)))
    }

    @Test
    fun `drift falls more than eps below the previous valid probe`() {
        assertEquals(
            listOf(Advance, Advance, Drift, Hold),
            grades(facts(1, 0.3f), facts(2, 0.6f), facts(3, 0.4f), facts(4, 0.39f)),
        )
    }

    @Test
    fun `out of contract probes set neither best nor prev`() {
        assertEquals(
            listOf(Advance, OutOfContract, Hold),
            grades(facts(1, 0.6f), facts(2, 0.0f, valid = false), facts(3, 0.59f)),
        )
    }

    @Test
    fun `first valid probe at zero proximity is a hold`() {
        assertEquals(listOf(Hold), grades(facts(1, 0f)))
    }

    @Test
    fun `input order does not matter, ordinals do`() {
        val a = facts(1, 0.3f)
        val b = facts(2, 0.6f)
        assertEquals(listOf(1, 2), AttemptClassifier.classify(listOf(b, a)).map { it.facts.ordinal })
        assertEquals(listOf(Advance, Advance), AttemptClassifier.classify(listOf(b, a)).map { it.grade })
    }

    @Test
    fun `grade names round trip`() {
        AttemptGrade.entries.forEach { assertEquals(it, AttemptGrade.fromName(it.name)) }
        assertNull(AttemptGrade.fromName("Bogus"))
        assertNull(AttemptGrade.fromName(null))
    }
}
