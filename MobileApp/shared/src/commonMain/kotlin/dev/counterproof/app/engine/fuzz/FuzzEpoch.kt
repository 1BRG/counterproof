package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.guards.BoundGuardCheck
import dev.counterproof.app.engine.fuzz.guards.GuardCheck
import dev.counterproof.app.engine.fuzz.guards.GuardViolation
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.IntervalV
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Repairer
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.probe.brush.Brush
import dev.counterproof.app.engine.probe.brush.BrushRegistry
import dev.counterproof.app.engine.probe.defaultProbe
import dev.counterproof.app.engine.probe.extremeValues
import dev.counterproof.app.engine.probe.mutate.Mutator
import dev.counterproof.app.engine.proximity.AtomStats
import dev.counterproof.app.engine.run.LaneRun
import dev.counterproof.app.engine.run.Partition
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.VmState
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive

/**
 * What every batch of one epoch sees (blueprint Section 4.3, step 2): the queue as it stood at the epoch start, the
 * coverage bits, the active lanes (ascending) and the guards already reported broken. Immutable while the epoch runs.
 */
internal class EpochSnapshot(
    val queue: List<QueueEntry>,
    val coverage: LongArray,
    val activeLanes: IntArray,
    val probeGuards: List<Guard>,
    val brokenGuards: List<Guard>,
) {
    val queueProbes: List<Probe> = queue.map { it.probe }
}

/** A probe whose coverage triples (sorted) were new to its batch. */
internal class Candidate(val probe: Probe, val triples: IntArray)

/** Everything one batch produced, applied later by [FuzzEpoch.merge]. [picks] counts picks per snapshot entry. */
internal class BatchResult(
    val index: Int,
    val candidates: List<Candidate>,
    val disagreements: List<Disagreement>,
    val guardViolations: List<GuardViolation>,
    val picks: IntArray,
    val executions: Long,
    val rejected: Long,
)

/** The mutable state of a fuzzing session that only the epoch merge (and rulings between epochs) touch. */
internal class FuzzState(case: CompiledCase, config: FuzzConfig, guardCheck: GuardCheck) {
    val space = CoverageSpace(case.lanes.map { it.chunk.atoms.size })
    val coverage = LongArray((space.total + 63) ushr 6)
    var covered = 0
    val queue = FuzzQueue(space.total)
    val clusterer = DisagreementClusterer(case, config.guards, guardCheck)
    val brokenGuards = ArrayList<Guard>()
    var executions = 0L
    var rejected = 0L

    /** Marks [triples] covered; returns how many were new. */
    fun absorb(triples: IntArray): Int {
        var gain = 0
        for (t in triples) {
            val word = t ushr 6
            val bit = 1L shl (t and 63)
            if ((coverage[word] and bit) == 0L) {
                coverage[word] = coverage[word] or bit
                gain++
            }
        }
        covered += gain
        return gain
    }
}

/** What one merge changed. */
internal class MergeOutcome(val events: List<FuzzEvent>, val coverageGain: Int, val newClasses: Int)

/**
 * One finished epoch: its batch results, indexed by batch. [merge] applies them strictly in ascending batch index, in
 * three passes (picks and queue additions, then disagreements, then guard violations), so the order in which workers
 * finished never shows: the worker count changes speed only.
 */
internal class FuzzEpoch(val index: Int, private val results: List<BatchResult>) {
    init {
        require(results.indices.all { results[it].index == it }) { "batch results out of order" }
    }

    fun merge(state: FuzzState): MergeOutcome {
        // Picks refer to the epoch-start snapshot, which is the queue as it stands before any addition.
        for (r in results) state.queue.addPicks(r.picks)
        var gained = 0
        for (r in results) {
            for (c in r.candidates) {
                val gain = state.absorb(c.triples)
                if (gain > 0) {
                    gained += gain
                    state.queue.insert(c.probe, c.triples, index)
                }
            }
        }
        val created = state.clusterer.created
        for (r in results) for (d in r.disagreements) state.clusterer.add(d, index)
        val events = ArrayList<FuzzEvent>(state.clusterer.drainEvents())
        for (r in results) {
            for (v in r.guardViolations) {
                if (v.guard in state.brokenGuards) continue
                state.brokenGuards += v.guard
                events += FuzzEvent.GuardBroken(v)
            }
            state.executions += r.executions
            state.rejected += r.rejected
        }
        return MergeOutcome(events, gained, state.clusterer.created - created)
    }
}

/**
 * Builds probes for the fuzzer from one draw `r = rng.nextInt(100)`: `r < 40` mutates a queue entry chosen with weight
 * `1 / (1 + picks)`; `r < 65` applies a random applicable brush to one parameter of a uniform probe (size uniform in
 * `0..maxProbeElements`); `r < 85` takes the boundary lattice (each parameter independently one of its boundary values);
 * otherwise draws uniformly within the schema with sizes skewed small (`floor(max * u * u)`). Sequences never exceed
 * `maxProbeElements` (or a larger schema minimum). Every probe is repaired. Immutable; shared by the workers.
 */
internal class ProbeGenerator(case: CompiledCase, config: FuzzConfig) {
    private val schema = case.schema
    private val hashHint = case.manifest.hashHint
    private val cap = config.maxProbeElements
    private val types: List<ParamType> = schema.params.map { it.type }
    private val boundaries: List<List<ProbeValue>> = types.map { it.cappedTo(cap).extremeValues() }
    private val brushes: List<List<Brush>> = types.map { BrushRegistry.forType(it) }
    private val default: Probe = schema.defaultProbe()

    fun next(rng: Rng, snapshot: EpochSnapshot, picks: IntArray): Probe {
        val r = rng.nextInt(100)
        return when {
            r < 40 -> mutateQueue(rng, snapshot, picks)
            r < 65 -> brush(rng)
            r < 85 -> boundary(rng)
            else -> uniform(rng)
        }
    }

    /** A mutation of a weighted queue pick (of the schema default while the queue is empty); counts the pick. */
    fun mutateQueue(rng: Rng, snapshot: EpochSnapshot, picks: IntArray): Probe {
        if (snapshot.queue.isEmpty()) return Mutator.mutate(default, schema, rng)
        val i = FuzzQueue.select(snapshot.queue, rng, picks)
        picks[i]++
        return Mutator.mutate(snapshot.queue[i].probe, schema, rng, snapshot.queueProbes)
    }

    fun brush(rng: Rng): Probe {
        val base = uniform(rng)
        if (types.isEmpty()) return base
        val param = rng.nextInt(types.size)
        val options = brushes[param]
        if (options.isEmpty()) return base
        val brush = options[rng.nextInt(options.size)]
        val size = rng.nextInt(0, cap)
        return Repairer.repair(brush.applyToProbe(base, param, schema, size, rng, hashHint), schema)
    }

    fun boundary(rng: Rng): Probe = Repairer.repair(Probe(boundaries.map { it[rng.nextInt(it.size)] }), schema)

    fun uniform(rng: Rng): Probe = Repairer.repair(Probe(types.map { uniformValue(it, rng) }), schema)

    private fun uniformValue(type: ParamType, rng: Rng): ProbeValue = when (type) {
        is ParamType.IntP -> ProbeValue.IntV(rng.nextInt(type.min, type.max))

        is ParamType.LongP -> ProbeValue.LongV(rng.nextLong(type.min, type.max))

        ParamType.BoolP -> ProbeValue.BoolV(rng.nextBoolean())

        is ParamType.StrP -> {
            val n = length(type.minLength, type.maxLength, rng)
            val alphabet = type.alphabet.ifEmpty { "a" }
            ProbeValue.StrV(buildString(n) { repeat(n) { append(alphabet[rng.nextInt(alphabet.length)]) } })
        }

        is ParamType.IntArrP -> ProbeValue.IntArrV(List(length(type.minLength, type.maxLength, rng)) { rng.nextInt(type.min, type.max) })

        is ParamType.LongArrP -> ProbeValue.LongArrV(List(length(type.minLength, type.maxLength, rng)) { rng.nextLong(type.min, type.max) })

        is ParamType.IntervalsP -> ProbeValue.IntervalsV(
            List(length(type.minCount, type.maxCount, rng)) {
                val a = rng.nextInt(type.min, type.max)
                val b = rng.nextInt(type.min, type.max)
                IntervalV(minOf(a, b), maxOf(a, b))
            },
        )

        is ParamType.TreeP -> ProbeValue.TreeV(List(length(type.minNodes, type.maxNodes, rng)) { if (it == 0) -1 else rng.nextInt(it) })

        is ParamType.GraphP -> {
            val n = length(type.minNodes, type.maxNodes, rng)
            val m = if (n == 0) 0 else skewed(minOf(type.maxEdges, cap), rng)
            ProbeValue.GraphV(n, List(m) { EdgeV(rng.nextInt(n), rng.nextInt(n), rng.nextInt(type.weightMin, type.weightMax)) }, type.directed)
        }
    }

    /** A sequence length in `lo..hi`, skewed small, never above `max(lo, cap)`. */
    private fun length(lo: Int, hi: Int, rng: Rng): Int {
        val low = lo.coerceAtLeast(0)
        val high = minOf(hi, maxOf(low, cap)).coerceAtLeast(low)
        return skewed(high, rng).coerceIn(low, high)
    }

    companion object {
        /** `floor(max * u * u)` for `u = k / 1024`, `k` uniform in `0..1024`: integer arithmetic, small sizes favoured. */
        fun skewed(max: Int, rng: Rng): Int {
            if (max <= 0) return 0
            val k = rng.nextInt(0, 1024).toLong()
            return (max.toLong() * k * k / (1024L * 1024L)).toInt()
        }

        /** [this] with its sequence bounds lowered to [cap] (never below the minimum), so boundary values stay small. */
        fun ParamType.cappedTo(cap: Int): ParamType {
            fun top(lo: Int, hi: Int): Int = minOf(hi, maxOf(lo, cap))
            return when (this) {
                is ParamType.StrP -> copy(maxLength = top(minLength, maxLength))
                is ParamType.IntArrP -> copy(maxLength = top(minLength, maxLength))
                is ParamType.LongArrP -> copy(maxLength = top(minLength, maxLength))
                is ParamType.IntervalsP -> copy(maxCount = top(minCount, maxCount))
                is ParamType.TreeP -> copy(maxNodes = top(minNodes, maxNodes))
                is ParamType.GraphP -> copy(maxNodes = top(minNodes, maxNodes), maxEdges = top(0, maxEdges))
                else -> this
            }
        }
    }
}

/**
 * One fuzz worker: owns a contract state, one `VmState` and `AtomStats` per lane, and a bound guard checker, so
 * workers never share mutable state. A batch's output depends only on the epoch, the batch index and the snapshot.
 */
internal class FuzzWorker(
    private val case: CompiledCase,
    private val config: FuzzConfig,
    private val space: CoverageSpace,
    private val generator: ProbeGenerator,
    guardCheck: GuardCheck,
) {
    private val contractState = VmState()
    private val contractStats = AtomStats(case.contract.atoms.size)
    private val laneStates = arrayOfNulls<VmState>(case.lanes.size)
    private val laneStats = arrayOfNulls<AtomStats>(case.lanes.size)
    private val guards: BoundGuardCheck = guardCheck.bind(case)
    private var buffer = IntArray(64)

    fun runBatch(epoch: Int, batch: Int, snapshot: EpochSnapshot, job: Job?): BatchResult {
        val rng = Rng(config.batchSeed(epoch, batch))
        val seen = snapshot.coverage.copyOf()
        val picks = IntArray(snapshot.queue.size)
        val candidates = ArrayList<Candidate>()
        val disagreements = ArrayList<Disagreement>()
        val violations = ArrayList<GuardViolation>()
        val brokenHere = ArrayList<Guard>()
        var executions = 0L
        var rejected = 0L
        val lanes = snapshot.activeLanes
        val runs = ArrayList<LaneRun>(lanes.size)
        for (i in 0 until config.batchSize) {
            job?.ensureActive()
            var probe = generator.next(rng, snapshot, picks)
            if (!admits(probe)) {
                rejected++
                probe = generator.mutateQueue(rng, snapshot, picks)
                if (!admits(probe)) {
                    rejected++
                    continue
                }
            }
            executions++
            runs.clear()
            var count = 0
            for (lane in lanes) {
                val compiled = case.lanes[lane]
                val state = laneStates[lane] ?: VmState().also { laneStates[lane] = it }
                val stats = laneStats[lane] ?: AtomStats(compiled.chunk.atoms.size).also { laneStats[lane] = it }
                runs += LaneRun.of(lane, compiled.vm.run(probe, RunConfig.Fuzz, state = state, atoms = stats), keepAtoms = false)
                count = collectTriples(lane, stats, count)
            }
            if (markNew(seen, count)) candidates += Candidate(probe, buffer.copyOf(count).also { it.sort() })
            val partition = Partition.of(runs.filterNot { it.trappedWith(TrapKind.ContractViolation) })
            if (partition.blocks.size >= 2) {
                disagreements += Disagreement(probe, partition, partition.blocks.map { block -> runs.first { it.lane == block[0] }.valueText })
            } else if (partition.blocks.size == 1 && partition.blocks[0].size == lanes.size) {
                unanimousViolation(probe, lanes, snapshot, brokenHere)?.let {
                    violations += it
                    brokenHere += it.guard
                }
            }
        }
        return BatchResult(batch, candidates, disagreements, violations, picks, executions, rejected)
    }

    /**
     * The first enabled guard, not yet reported broken, that every active lane violates on [probe] (all lanes agreeing):
     * the variants are wrong together and no vote would show it. The lowest lane is checked first, so a guard that holds
     * there costs one check.
     */
    private fun unanimousViolation(probe: Probe, lanes: IntArray, snapshot: EpochSnapshot, brokenHere: List<Guard>): GuardViolation? {
        for (guard in snapshot.probeGuards) {
            if (guard in snapshot.brokenGuards || guard in brokenHere) continue
            val first = guards.check(guard, lanes[0], probe) ?: continue
            var all = true
            for (k in 1 until lanes.size) {
                if (guards.check(guard, lanes[k], probe) == null) {
                    all = false
                    break
                }
            }
            if (all) return first.copy(detail = "All ${lanes.size} active lanes agree and break it. ${first.detail}")
        }
        return null
    }

    /** Appends lane [lane]'s observed `(atom, outcome)` triples to [buffer] from index [from]; returns the new length. */
    private fun collectTriples(lane: Int, stats: AtomStats, from: Int): Int {
        var n = from
        for (a in 0 until stats.atomCount) {
            if (stats.wasFalse(a)) n = put(n, space.id(lane, a, false))
            if (stats.wasTrue(a)) n = put(n, space.id(lane, a, true))
        }
        return n
    }

    private fun put(n: Int, id: Int): Int {
        if (n == buffer.size) buffer = buffer.copyOf(buffer.size * 2)
        buffer[n] = id
        return n + 1
    }

    /** Marks the first [count] buffered triples in [seen]; true when any was new to the batch. */
    private fun markNew(seen: LongArray, count: Int): Boolean {
        var gained = false
        for (i in 0 until count) {
            val t = buffer[i]
            val bit = 1L shl (t and 63)
            if ((seen[t ushr 6] and bit) == 0L) {
                seen[t ushr 6] = seen[t ushr 6] or bit
                gained = true
            }
        }
        return gained
    }

    private fun admits(probe: Probe): Boolean = SchemaValidator.isValid(probe, case.schema) &&
        case.contractRunner.run(probe, contractState, contractStats) is ContractResult.Ok
}
