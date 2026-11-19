package dev.counterproof.app.engine.fuzz

import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.fuzz.guards.GuardCheck
import dev.counterproof.app.engine.fuzz.guards.GuardChecker
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeSize
import dev.counterproof.app.engine.proximity.AtomStats
import dev.counterproof.app.engine.run.BehaviourSignature
import dev.counterproof.app.engine.run.LaneRun
import dev.counterproof.app.engine.run.Partition
import dev.counterproof.app.engine.shrink.FailurePredicate
import dev.counterproof.app.engine.shrink.FailureSignature
import dev.counterproof.app.engine.shrink.ShrinkBudget
import dev.counterproof.app.engine.shrink.ShrinkPasses
import dev.counterproof.app.engine.shrink.Shrinker
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.VmState

/**
 * Groups disagreements into [EquivalenceClass]es (blueprint Section 4.3). For each disagreement `d`, in merge order:
 *
 * 1. If a class with the same partition already has `count >= 3` and `d.probe` is not smaller than its representative,
 *    the count goes up and nothing else happens (no reduction for duplicates).
 * 2. Otherwise `d.probe` is reduced under `FailureSignature.SamePartition(d.partition)` with a budget of [budget]
 *    predicate runs (default 300), giving `m`.
 * 3. The key is `partition signature + "#" + hex(pathSignature(runs on m))`. A class with that key gains a count and
 *    takes `m` if it is smaller; a new key opens a class (count 1, guard flags from one lane per block).
 * 4. At most [maxOpen] classes stay [ClassStatus.Open]; past that, the open class with the largest representative is
 *    dropped (ties: the newest).
 *
 * [applyStrike] re-runs each live representative on the surviving lanes, closes classes that became unanimous and
 * merges classes whose keys now coincide. [setStatus] records a ruling. [drainEvents] reports what changed since the
 * last drain. Deterministic; not thread-safe (the fuzzer calls it from its epoch merge only).
 */
class DisagreementClusterer(
    private val case: CompiledCase,
    guards: List<Guard>,
    private val guardCheck: GuardCheck = GuardChecker(),
    private val budget: ShrinkBudget = REDUCE_BUDGET,
    private val maxOpen: Int = MAX_OPEN_CLASSES,
) {
    private class Slot(var cls: EquivalenceClass, var size: ProbeSize)

    private val probeGuards = guards.filter { it !is Guard.ComplexityBounded }
    private val bound = guardCheck.bind(case)
    private val slots = ArrayList<Slot>()
    private val laneStates = arrayOfNulls<VmState>(case.lanes.size)
    private val laneStats = arrayOfNulls<AtomStats>(case.lanes.size)
    private val touched = HashSet<Int>() // membership only
    private var reported: List<Pair<Int, String>> = emptyList()
    private var nextId = 0

    /** Number of reductions run so far (step 2); duplicates on the fast path do not count. */
    var reductions: Int = 0
        private set

    /** Every class, oldest first (ascending id). */
    val classes: List<EquivalenceClass> get() = slots.map { it.cls }

    val openCount: Int get() = slots.count { it.cls.isOpen }

    /** Number of classes ever opened (the next class id). */
    val created: Int get() = nextId

    fun byId(id: Int): EquivalenceClass? = slots.firstOrNull { it.cls.id == id }?.cls

    /** Files [d], found in epoch [epoch], under its class (see the class documentation). */
    fun add(d: Disagreement, epoch: Int) {
        if (d.partition.isUnanimous) return
        val signature = d.partition.signature
        val size = ProbeSize.of(d.probe)
        val duplicate = slots.firstOrNull { it.cls.status != ClassStatus.Closed && it.cls.count >= 3 && it.cls.partition.signature == signature && size >= it.size }
        if (duplicate != null) {
            duplicate.cls = duplicate.cls.copy(count = duplicate.cls.count + 1)
            touched += duplicate.cls.id
            return
        }
        reductions++
        val predicate = FailurePredicate(case, FailureSignature.SamePartition(d.partition), guardCheck)
        val m = if (predicate.holds(d.probe)) Shrinker(ShrinkPasses.default, case.schema, predicate::holds).minimize(d.probe, budget).probe else d.probe
        val runs = runLanes(m, d.partition.lanes)
        val partition = partitionOf(runs)
        if (partition.isUnanimous) return // only when the disagreement does not reproduce
        val key = keyOf(partition, runs)
        val mSize = ProbeSize.of(m)
        val existing = slots.firstOrNull { it.cls.status != ClassStatus.Closed && it.cls.key == key }
        if (existing != null) {
            val c = existing.cls
            existing.cls = if (mSize < existing.size) {
                existing.size = mSize
                c.copy(count = c.count + 1, representative = m, outputsByBlock = outputs(partition, runs), guardFlags = flags(partition, m))
            } else {
                c.copy(count = c.count + 1)
            }
            touched += c.id
            return
        }
        val cls = EquivalenceClass(
            id = nextId++,
            key = key,
            partition = partition,
            representative = m,
            outputsByBlock = outputs(partition, runs),
            count = 1,
            firstEpoch = epoch,
            guardFlags = flags(partition, m),
            status = ClassStatus.Open,
        )
        slots += Slot(cls, mSize)
        touched += cls.id
        enforceCap()
    }

    /**
     * After a ruling struck lanes: each class not yet closed re-runs its representative on its lanes that are still in
     * [activeLanes]. A class whose surviving lanes agree becomes [ClassStatus.Closed]; the others take the restricted
     * partition, fresh outputs, flags and key. Classes whose keys now coincide merge into the oldest one (counts add up,
     * the smaller representative wins, the earliest epoch is kept; status Open if either was open, else OpenClause if
     * either was, else Ruled).
     */
    fun applyStrike(activeLanes: Set<Int>) {
        for (slot in slots) {
            val c = slot.cls
            if (c.status == ClassStatus.Closed) continue
            val lanes = c.partition.lanes.filter { it in activeLanes }
            val runs = runLanes(c.representative, lanes)
            val partition = partitionOf(runs)
            if (partition.isUnanimous) {
                slot.cls = c.copy(partition = partition, outputsByBlock = outputs(partition, runs), guardFlags = emptyList(), status = ClassStatus.Closed)
                touched += c.id
                continue
            }
            val key = keyOf(partition, runs)
            if (key != c.key || partition != c.partition) {
                slot.cls = c.copy(key = key, partition = partition, outputsByBlock = outputs(partition, runs), guardFlags = flags(partition, c.representative))
                touched += c.id
            }
        }
        var i = 0
        while (i < slots.size) {
            val keep = slots[i]
            if (keep.cls.status != ClassStatus.Closed) {
                var j = i + 1
                while (j < slots.size) {
                    val other = slots[j]
                    if (other.cls.status != ClassStatus.Closed && other.cls.key == keep.cls.key) {
                        merge(keep, other)
                        slots.removeAt(j)
                    } else {
                        j++
                    }
                }
            }
            i++
        }
    }

    /** Records a ruling on class [id]; returns the updated class, or null when there is no such class. */
    fun setStatus(id: Int, status: ClassStatus): EquivalenceClass? {
        val slot = slots.firstOrNull { it.cls.id == id } ?: return null
        if (slot.cls.status != status) {
            slot.cls = slot.cls.copy(status = status)
            touched += id
        }
        enforceCap()
        return slot.cls
    }

    /**
     * The class events since the last drain, in ascending class id: [FuzzEvent.ClassFound] for a class not reported yet,
     * [FuzzEvent.ClassUpdated] for a reported class that changed, [FuzzEvent.ClassDropped] for a reported class that is
     * gone. Each carries the class as it stands now.
     */
    fun drainEvents(): List<FuzzEvent> {
        val out = ArrayList<Pair<Int, FuzzEvent>>()
        val known = HashSet<Int>().also { s -> reported.forEach { s += it.first } }
        for (slot in slots) {
            val c = slot.cls
            if (c.id !in known) {
                out += c.id to FuzzEvent.ClassFound(c)
            } else if (c.id in touched) {
                out += c.id to FuzzEvent.ClassUpdated(c)
            }
        }
        for ((id, key) in reported) {
            if (slots.none { it.cls.id == id }) out += id to FuzzEvent.ClassDropped(id, key)
        }
        reported = slots.map { it.cls.id to it.cls.key }
        touched.clear()
        return out.sortedBy { it.first }.map { it.second }
    }

    private fun merge(keep: Slot, other: Slot) {
        val a = keep.cls
        val b = other.cls
        val status = when {
            a.status == ClassStatus.Open || b.status == ClassStatus.Open -> ClassStatus.Open
            a.status == ClassStatus.OpenClause || b.status == ClassStatus.OpenClause -> ClassStatus.OpenClause
            else -> ClassStatus.Ruled
        }
        val smaller = other.size < keep.size
        keep.cls = a.copy(
            count = a.count + b.count,
            firstEpoch = minOf(a.firstEpoch, b.firstEpoch),
            representative = if (smaller) b.representative else a.representative,
            outputsByBlock = if (smaller) b.outputsByBlock else a.outputsByBlock,
            guardFlags = if (smaller) b.guardFlags else a.guardFlags,
            status = status,
        )
        if (smaller) keep.size = other.size
        touched += a.id
    }

    private fun enforceCap() {
        while (slots.count { it.cls.isOpen } > maxOpen) {
            var victim: Slot? = null
            for (s in slots) {
                if (!s.cls.isOpen) continue
                val v = victim
                if (v == null || s.size > v.size || (s.size == v.size && s.cls.id > v.cls.id)) victim = s
            }
            slots.remove(checkNotNull(victim))
        }
    }

    /** Guard flags of [partition]'s blocks on [probe]: each enabled per-probe guard, checked on each block's first lane. */
    private fun flags(partition: Partition, probe: Probe): List<GuardFlag> {
        if (probeGuards.isEmpty()) return emptyList()
        val out = ArrayList<GuardFlag>()
        partition.blocks.forEachIndexed { index, block ->
            for (guard in probeGuards) if (bound.check(guard, block[0], probe) != null) out += GuardFlag(index, guard)
        }
        return out
    }

    private fun outputs(partition: Partition, runs: List<LaneRun>): List<String> = partition.blocks.map { block -> runs.first { it.lane == block[0] }.valueText }

    private fun keyOf(partition: Partition, runs: List<LaneRun>): String = partition.signature + "#" + StableHash.hex(BehaviourSignature.pathSignature(runs))

    private fun partitionOf(runs: List<LaneRun>): Partition = Partition.of(runs.filterNot { it.trappedWith(TrapKind.ContractViolation) })

    /** Runs [lanes] (ascending) on [probe] with [RunConfig.Fuzz], keeping atoms for the path signature. */
    private fun runLanes(probe: Probe, lanes: List<Int>): List<LaneRun> = lanes.sorted().map { lane ->
        val compiled = case.lanes[lane]
        val state = laneStates[lane] ?: VmState().also { laneStates[lane] = it }
        val stats = laneStats[lane] ?: AtomStats(compiled.chunk.atoms.size).also { laneStats[lane] = it }
        LaneRun.of(lane, compiled.vm.run(probe, RunConfig.Fuzz, state = state, atoms = stats))
    }

    companion object {
        const val MAX_OPEN_CLASSES = 24

        /** Step 2's budget: 300 predicate runs per reduction. */
        val REDUCE_BUDGET = ShrinkBudget(300)
    }
}
