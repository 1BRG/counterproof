package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.fuzz.guards.GuardViolation

/** Why a fuzzing session finished. */
enum class StopReason { OneLaneLeft, Stable, MaxEpochs, Cancelled }

/**
 * What a fuzzing session reports (blueprint Section 4.3). Every event is deterministic for a seed; executions per
 * second is not an event, the ViewModel derives it from the wall clock.
 *
 * Per epoch, in order: class events (by class id: [ClassFound] for a class new this epoch, [ClassUpdated] for one that
 * changed, [ClassDropped] for one that left), then [GuardBroken], then [Progress], then [Finished] if the session ends.
 * Class events carry the class as it stands at the end of the epoch, so a class that changes many times in one epoch is
 * reported once.
 */
sealed interface FuzzEvent {
    data class Progress(val epoch: Int, val executions: Long, val rejected: Long, val coverage: Int, val queueSize: Int, val openClasses: Int) : FuzzEvent

    data class ClassFound(val cls: EquivalenceClass) : FuzzEvent

    /** A smaller representative, a higher count, a new status, or (after a strike) a new partition and key. */
    data class ClassUpdated(val cls: EquivalenceClass) : FuzzEvent

    /**
     * Beyond the blueprint: class [id] left the list, evicted by the 24-open-class cap or merged into another class
     * after a strike. A UI keyed by class id removes it.
     */
    data class ClassDropped(val id: Int, val key: String) : FuzzEvent

    /** Every active lane agrees on a probe and every one of them violates [violation]'s guard (reported once per guard). */
    data class GuardBroken(val violation: GuardViolation) : FuzzEvent

    data class Finished(val reason: StopReason, val executions: Long) : FuzzEvent
}
