package dev.counterproof.app.engine.fuzz.guards

import dev.counterproof.app.engine.casefile.CaseCompiler
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeCodec
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.ResultValue
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.proximity.AtomStats
import dev.counterproof.app.engine.tunnel.ComplexityGuard
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.engine.vm.RecordLevel
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.RunResult
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.VmState

/**
 * The per-probe guard oracle (blueprint Section 4.3). For lane `L` on a valid probe `x` with result `y`:
 *
 * | Guard              | Violated when                                                                                    |
 * | ------------------ | ------------------------------------------------------------------------------------------------ |
 * | Idempotent         | `y` fed back through the one parameter of the return type gives `z != y`, or the second run traps |
 * | OrderInsensitive   | a contract-valid reordering (reversed, rotated by one, seeded shuffle) gives another outcome      |
 * | LengthPreserving   | the element count of `y` differs from the parameter's (or exceeds it, when `allowShorter`)       |
 * | SortedOutput       | the elements of `y` are not non-decreasing                                                       |
 * | PermutationOfInput | the elements of `y` are not the parameter's elements as a multiset                               |
 * | ComplexityBounded  | decided by [complexityCheck] (default [ComplexityGuard], a Wind Tunnel sweep); never by one probe  |
 *
 * A guard holds (null) whenever it cannot be judged: the lane trapped on `x` (except for order, where traps are outcomes),
 * the named parameter or the result has no elements, `y` does not fit the parameter or the contract rejects the derived
 * probe, or a run ran out of fuel (a fuel limit is not behaviour). Lanes run with [RUN] (fuzz fuel, nothing recorded).
 *
 * [check] allocates its VM state per call; [bind] returns a checker that reuses it (one per reduction or worker).
 */
class GuardChecker(private val complexityCheck: ((CompiledCase, Guard.ComplexityBounded, Int) -> GuardViolation?)? = ComplexityGuard.seam) : GuardCheck {
    override fun check(case: CompiledCase, guard: Guard, lane: Int, probe: Probe): GuardViolation? = bind(case).check(guard, lane, probe)

    override fun bind(case: CompiledCase): BoundGuardCheck = Scratch(case, complexityCheck)

    companion object {
        /** Guard runs: the fuzzer's fuel, no atoms, no log, no hash. */
        val RUN = RunConfig(RunConfig.Fuzz.fuelLimit, trackAtoms = false, record = RecordLevel.None, hash = false)

        /**
         * The index of the one `solve` parameter of lane [lane] whose type equals the return type (`List<T>` and
         * `MutableList<T>` match), or -1 when there is none or more than one.
         */
        fun idempotentParam(case: CompiledCase, lane: Int): Int {
            val fn = case.lanes[lane].chunk.function(CaseCompiler.SOLVE) ?: return -1
            val matches = fn.paramTypes.indices.filter { sameType(fn.paramTypes[it], fn.returnType) }
            return matches.singleOrNull() ?: -1
        }

        /**
         * Up to three reorderings of a sequence value, in order: `reversed`, `rotated by one` (the first element moved to
         * the end) and `shuffled` (Fisher-Yates with `Rng(seed)`). Reorderings equal to [value] or to an earlier one are
         * skipped. Arrays, interval lists and a graph's edge list reorder; other values yield none.
         */
        fun reorderings(value: ProbeValue, seed: Long): List<Pair<String, ProbeValue>> {
            val out = ArrayList<Pair<String, ProbeValue>>(3)
            fun <T> add(items: List<T>, wrap: (List<T>) -> ProbeValue) {
                if (items.size < 2) return
                val shuffled = items.toMutableList().also { Rng(seed).shuffle(it) }
                for ((label, order) in listOf("reversed" to items.reversed(), "rotated by one" to items.drop(1) + items.first(), "shuffled" to shuffled)) {
                    val v = wrap(order)
                    if (v != value && out.none { it.second == v }) out += label to v
                }
            }
            when (value) {
                is ProbeValue.IntArrV -> add(value.values) { ProbeValue.IntArrV(it) }
                is ProbeValue.LongArrV -> add(value.values) { ProbeValue.LongArrV(it) }
                is ProbeValue.BoolArrV -> add(value.values) { ProbeValue.BoolArrV(it) }
                is ProbeValue.IntervalsV -> add(value.items) { ProbeValue.IntervalsV(it) }
                is ProbeValue.GraphV -> add(value.edges) { ProbeValue.GraphV(value.n, it, value.directed) }
                else -> Unit
            }
            return out
        }

        private fun sameType(a: KiteType, b: KiteType): Boolean = a == b || (a is KiteType.ListOf && b is KiteType.ListOf && a.element == b.element)
    }
}

/** A [BoundGuardCheck] that reuses one contract state and one VM state per lane. */
private class Scratch(
    private val case: CompiledCase,
    private val complexityCheck: ((CompiledCase, Guard.ComplexityBounded, Int) -> GuardViolation?)?,
) : BoundGuardCheck {
    private var contractState: VmState? = null
    private val contractStats = AtomStats(case.contract.atoms.size)
    private val laneStates = arrayOfNulls<VmState>(case.lanes.size)

    override fun check(guard: Guard, lane: Int, probe: Probe): GuardViolation? {
        if (lane !in case.lanes.indices) return null
        return when (guard) {
            Guard.Idempotent -> idempotent(guard, lane, probe)
            is Guard.OrderInsensitive -> orderInsensitive(guard, lane, probe)
            is Guard.LengthPreserving -> lengthPreserving(guard, lane, probe)
            Guard.SortedOutput -> sortedOutput(guard, lane, probe)
            is Guard.PermutationOfInput -> permutation(guard, lane, probe)
            is Guard.ComplexityBounded -> complexityCheck?.invoke(case, guard, lane)
        }
    }

    private fun idempotent(guard: Guard, lane: Int, probe: Probe): GuardViolation? {
        val index = GuardChecker.idempotentParam(case, lane)
        if (index < 0 || index >= probe.values.size) return null
        val y = run(lane, probe).value ?: return null
        val fed = ResultValue.decode(y).toProbeValue(case.schema.params[index].type) ?: return null
        val next = probe.with(index, fed)
        if (!admits(next)) return null
        val second = run(lane, next)
        val trap = second.trap
        val shown = ProbeCodec.render(y)
        return when {
            trap != null -> if (trap.kind == TrapKind.OutOfFuel) null else violation(guard, lane, probe, "f(x) = $shown, but f(f(x)) traps with ${trap.kind}")
            !second.value!!.contentEquals(y) -> violation(guard, lane, probe, "f(x) = $shown, but f(f(x)) = ${second.valueText}")
            else -> null
        }
    }

    private fun orderInsensitive(guard: Guard.OrderInsensitive, lane: Int, probe: Probe): GuardViolation? {
        val index = case.paramIndex(guard.param)
        if (index < 0 || index >= probe.values.size) return null
        val base = run(lane, probe)
        if (inconclusive(base) || base.trap?.kind == TrapKind.ContractViolation) return null
        val seed = StableHash.fnv64(ProbeCodec.encode(probe))
        for ((label, value) in GuardChecker.reorderings(probe.values[index], seed)) {
            val reordered = probe.with(index, value)
            if (!admits(reordered)) continue
            val r = run(lane, reordered)
            if (inconclusive(r) || r.trap?.kind == TrapKind.ContractViolation) continue
            if (!base.sameOutcome(r)) {
                return violation(guard, lane, probe, "${guard.param} $label gives ${r.valueText}, but ${guard.param} as given gives ${base.valueText}")
            }
        }
        return null
    }

    private fun lengthPreserving(guard: Guard.LengthPreserving, lane: Int, probe: Probe): GuardViolation? {
        val index = case.paramIndex(guard.param)
        val input = probe.values.getOrNull(index)?.let { ResultValue.of(it).count() } ?: return null
        val y = run(lane, probe).value ?: return null
        val output = ResultValue.decode(y).count() ?: return null
        val broken = if (guard.allowShorter) output > input else output != input
        if (!broken) return null
        val what = if (guard.allowShorter) "is longer than" else "differs in length from"
        return violation(guard, lane, probe, "The result has $output element(s) and $what ${guard.param}, which has $input")
    }

    private fun sortedOutput(guard: Guard, lane: Int, probe: Probe): GuardViolation? {
        val y = run(lane, probe).value ?: return null
        val elements = ResultValue.decode(y).elements() ?: return null
        val keys = elements.map { it.key() ?: return null }
        for (i in 1 until keys.size) {
            if (ResultValue.compareKeys(keys[i - 1], keys[i]) > 0) {
                return violation(guard, lane, probe, "The result is not sorted: ${elements[i - 1].render()} comes before ${elements[i].render()} at index $i")
            }
        }
        return null
    }

    private fun permutation(guard: Guard.PermutationOfInput, lane: Int, probe: Probe): GuardViolation? {
        val index = case.paramIndex(guard.param)
        val input = probe.values.getOrNull(index)?.let { ResultValue.of(it).elements() } ?: return null
        val y = run(lane, probe).value ?: return null
        val output = ResultValue.decode(y).elements() ?: return null
        if (ResultValue.sameMultiset(input, output)) return null
        return violation(guard, lane, probe, "The result ${ProbeCodec.render(y)} is not a permutation of ${guard.param}")
    }

    private fun violation(guard: Guard, lane: Int, probe: Probe, detail: String) = GuardViolation(guard, lane, probe, detail)

    /** A fuel limit is not behaviour: a run that ran out of fuel decides nothing. */
    private fun inconclusive(r: RunResult): Boolean = r.trap?.kind == TrapKind.OutOfFuel

    private fun run(lane: Int, probe: Probe): RunResult {
        val state = laneStates[lane] ?: VmState().also { laneStates[lane] = it }
        return case.lanes[lane].vm.run(probe, GuardChecker.RUN, state = state)
    }

    /** Schema valid and accepted by the contract. */
    private fun admits(probe: Probe): Boolean {
        if (!SchemaValidator.isValid(probe, case.schema)) return false
        val state = contractState ?: VmState().also { contractState = it }
        return case.contractRunner.run(probe, state, contractStats) is ContractResult.Ok
    }

    private fun Probe.with(index: Int, value: ProbeValue): Probe = Probe(values.toMutableList().also { it[index] = value })
}
