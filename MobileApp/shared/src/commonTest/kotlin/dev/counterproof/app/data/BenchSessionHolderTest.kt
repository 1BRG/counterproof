package dev.counterproof.app.data

import dev.counterproof.app.data.repository.BenchSessionHolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Audit of Epic 8: a Bench fuzz request (F) never outlives the case it was made for. */
class BenchSessionHolderTest {
    @Test
    fun switchingOrClosingTheBenchDropsAnUnconsumedFuzzRequestForAnotherCase() {
        val holder = BenchSessionHolder()
        holder.open("a")
        holder.requestFuzzToggle("a")
        val pending = holder.fuzzToggle.value

        holder.open("a")
        assertEquals(pending, holder.fuzzToggle.value, "reopening the same case keeps it")

        holder.open("b")
        assertNull(holder.fuzzToggle.value, "another case on the Bench: the request for a is dropped")

        holder.requestFuzzToggle("b")
        holder.close()
        assertNull(holder.fuzzToggle.value, "an empty Bench drops it too")
    }

    @Test
    fun consumingAnOlderRequestKeepsTheNewerOne() {
        val holder = BenchSessionHolder()
        holder.requestFuzzToggle("a")
        val first = holder.fuzzToggle.value!!
        holder.requestFuzzToggle("a")
        val second = holder.fuzzToggle.value!!
        holder.consumeFuzzToggle(first)
        assertEquals(second, holder.fuzzToggle.value)
    }
}
