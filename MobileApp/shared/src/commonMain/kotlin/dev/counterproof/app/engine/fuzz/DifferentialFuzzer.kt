package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.guards.GuardCheck
import dev.counterproof.app.engine.fuzz.guards.GuardChecker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlin.concurrent.Volatile

/**
 * A deterministic differential fuzzing session over one case (blueprint Section 4.3). The same seed asks the same
 * questions on a phone and a workstation:
 *
 * 1. Work is cut into epochs of `batchesPerEpoch` batches of `batchSize` probes; batch `b` of epoch `e` draws from
 *    `Rng(seed xor (e shl 20) xor b)` (see [ProbeGenerator] for the probe mix).
 * 2. Every batch of an epoch sees the same immutable snapshot of the queue and coverage, taken at the epoch start.
 * 3. With [parallelism] above 1, that many workers on `dispatcher.limitedParallelism(parallelism)` pull batch indices
 *    from a channel; each owns its VM state. With 1, batches run in order in the caller's context.
 * 4. When every batch is done, [FuzzEpoch.merge] applies the results in batch-index order. Worker count changes speed only.
 *
 * The session is long-lived and resumable, for an Arbitrate bench that pauses the fuzzer to rule:
 * - [events] runs epochs until a [StopReason]. Cancelling the collector pauses the session; an epoch interrupted
 *   before its merge leaves no trace and is re-run identically by the next [events] collection.
 * - [applyStrike] and [setStatus] (rulings) wait for the epoch in progress to merge, then take effect from the next
 *   epoch, keeping the queue, the coverage and the classes.
 * - [stop] ends the session at the next epoch boundary with [StopReason.Cancelled].
 *
 * The read-only properties are meant to be read between epochs (after a pause or once finished).
 */
class DifferentialFuzzer(
    val case: CompiledCase,
    val config: FuzzConfig,
    private val parallelism: Int = 1,
    private val guardCheck: GuardCheck = GuardChecker(),
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    init {
        require(parallelism >= 1) { "parallelism must be at least 1" }
    }

    private val state = FuzzState(case, config, guardCheck)
    private val generator = ProbeGenerator(case, config)
    private val workers = arrayOfNulls<FuzzWorker>(parallelism)
    private val workerDispatcher: CoroutineDispatcher? = if (parallelism > 1) dispatcher.limitedParallelism(parallelism) else null
    private val mutex = Mutex()
    private var active: Set<Int> = config.activeLanes.filterTo(LinkedHashSet()) { it in case.lanes.indices }
    private var stableEpochs = 0

    @Volatile
    private var stopRequested = false

    /** The next epoch to run (the number of epochs merged so far). */
    var epoch: Int = 0
        private set

    /** Why the session ended, or null while it can still run. */
    var finished: StopReason? = null
        private set

    val activeLanes: Set<Int> get() = active.toSet()

    val executions: Long get() = state.executions

    val rejected: Long get() = state.rejected

    /** Number of `(lane, atomId, outcome)` triples covered so far. */
    val coverage: Int get() = state.covered

    val classes: List<EquivalenceClass> get() = state.clusterer.classes

    fun queue(): List<QueueEntry> = state.queue.snapshot()

    /** The guards every active lane was seen breaking together, in the order reported. */
    val brokenGuards: List<Guard> get() = state.brokenGuards.toList()

    /**
     * Runs epochs and emits their events until the session finishes, ending with [FuzzEvent.Finished]. Cold: each
     * collection continues from the session's current epoch; a finished session emits its [FuzzEvent.Finished] again.
     */
    fun events(): Flow<FuzzEvent> = flow {
        while (true) {
            val batch = mutex.withLock { step() }
            for (event in batch) emit(event)
            if (batch.lastOrNull() is FuzzEvent.Finished) break
        }
    }

    /** Runs one epoch (or reports why the session cannot) and returns its events. */
    suspend fun runEpoch(): List<FuzzEvent> = mutex.withLock { step() }

    /**
     * Strikes every lane outside [activeLanes] from the epoch after the one in progress: classes re-run on the
     * survivors, unanimous ones close and coinciding ones merge. Returns the class events this caused. With one lane
     * left, the next epoch finishes with [StopReason.OneLaneLeft].
     */
    suspend fun applyStrike(activeLanes: Set<Int>): List<FuzzEvent> = mutex.withLock {
        active = active.filterTo(LinkedHashSet()) { it in activeLanes }
        state.clusterer.applyStrike(active)
        state.clusterer.drainEvents()
    }

    /** Records a ruling's status on class [classId]; returns the class events this caused. */
    suspend fun setStatus(classId: Int, status: ClassStatus): List<FuzzEvent> = mutex.withLock {
        state.clusterer.setStatus(classId, status)
        state.clusterer.drainEvents()
    }

    /** Asks the session to finish with [StopReason.Cancelled] at the next epoch boundary. */
    fun stop() {
        stopRequested = true
    }

    private suspend fun step(): List<FuzzEvent> {
        finished?.let { return listOf(FuzzEvent.Finished(it, state.executions)) }
        val before = when {
            stopRequested -> StopReason.Cancelled
            active.size <= 1 -> StopReason.OneLaneLeft
            epoch >= config.maxEpochs -> StopReason.MaxEpochs
            else -> null
        }
        if (before != null) return listOf(finish(before))

        val e = epoch
        val snapshot = EpochSnapshot(
            queue = state.queue.snapshot(),
            coverage = state.coverage.copyOf(),
            activeLanes = active.sorted().toIntArray(),
            probeGuards = config.probeGuards,
            brokenGuards = state.brokenGuards.toList(),
        )
        val results = runBatches(e, snapshot) // cancellable; nothing is merged until every batch is done
        val outcome = FuzzEpoch(e, results).merge(state)
        epoch = e + 1
        stableEpochs = if (outcome.newClasses == 0 && outcome.coverageGain == 0) stableEpochs + 1 else 0
        val events = ArrayList(outcome.events)
        events += FuzzEvent.Progress(e, state.executions, state.rejected, state.covered, state.queue.size, state.clusterer.openCount)
        val after = when {
            active.size <= 1 -> StopReason.OneLaneLeft
            stableEpochs >= config.stableEpochsToStop -> StopReason.Stable
            epoch >= config.maxEpochs -> StopReason.MaxEpochs
            else -> null
        }
        if (after != null) events += finish(after)
        return events
    }

    private fun finish(reason: StopReason): FuzzEvent.Finished {
        finished = reason
        return FuzzEvent.Finished(reason, state.executions)
    }

    private suspend fun runBatches(epoch: Int, snapshot: EpochSnapshot): List<BatchResult> {
        val n = config.batchesPerEpoch
        val results = arrayOfNulls<BatchResult>(n)
        val dispatcher = workerDispatcher
        if (dispatcher == null) {
            val job = currentCoroutineContext()[Job]
            val worker = worker(0)
            for (b in 0 until n) {
                results[b] = worker.runBatch(epoch, b, snapshot, job)
                yield()
            }
        } else {
            val indices = Channel<Int>(Channel.UNLIMITED)
            for (b in 0 until n) indices.trySend(b)
            indices.close()
            withContext(dispatcher) {
                repeat(minOf(parallelism, n)) { w ->
                    launch {
                        val worker = worker(w)
                        val job = coroutineContext[Job]
                        for (b in indices) results[b] = worker.runBatch(epoch, b, snapshot, job)
                    }
                }
            }
        }
        return results.map { checkNotNull(it) }
    }

    private fun worker(index: Int): FuzzWorker = workers[index] ?: FuzzWorker(case, config, state.space, generator, guardCheck).also { workers[index] = it }
}
