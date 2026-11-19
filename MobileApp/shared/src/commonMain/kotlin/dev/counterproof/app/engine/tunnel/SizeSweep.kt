package dev.counterproof.app.engine.tunnel

import dev.counterproof.app.engine.casefile.Claim
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.probe.ContractResult
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.SchemaValidator
import dev.counterproof.app.engine.probe.defaultProbe
import dev.counterproof.app.engine.vm.RunConfig
import dev.counterproof.app.engine.vm.TrapKind
import dev.counterproof.app.engine.vm.VmState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable

/**
 * One measured size of a Wind Tunnel sweep: the lane spent [fuel] over [steps] on the probe of [n] elements, or
 * trapped with [trap]. [recipeSeed] is the seed of the run kept for the `random` family (the median of three), so
 * `ProbeRecipe(family, n, recipeSeed, defaults)` reproduces that exact probe; structured families leave it null (the
 * sweep seed applies).
 */
@Serializable
data class SweepPoint(val n: Int, val fuel: Long, val steps: Long, val trap: TrapKind? = null, val recipeSeed: Long? = null)

/**
 * The size sweep of the Wind Tunnel (blueprint Section 4.5). At each size the family's brush builds the size
 * parameter through [RecipeExpander] (so every point is a reproducible [ProbeRecipe]); the other parameters come from
 * the manifest's `sweepDefaults`, else the schema default. A size the contract rejects is skipped. The `random`
 * family runs [RANDOM_SEEDS] seeds and keeps the median fuel (finished runs before trapped ones); structured families
 * run once. Lanes run with [RunConfig.Sweep] (50,000,000 fuel, nothing recorded).
 *
 * The sweep stops after a point that used more than [STOP_FUEL] fuel or trapped with a cost trap ([COST_TRAPS]).
 */
object SizeSweep {
    const val START_SIZE = 16
    const val MAX_POINTS = 12
    const val STOP_FUEL = 5_000_000L
    const val RANDOM_FAMILY = "random"
    const val RANDOM_SEEDS = 3

    /** Traps that are a cost, not a behaviour: running out of fuel, stack or heap. */
    val COST_TRAPS: Set<TrapKind> = setOf(TrapKind.OutOfFuel, TrapKind.StackOverflow, TrapKind.HeapLimit)

    fun isCostTrap(kind: TrapKind?): Boolean = kind != null && kind in COST_TRAPS

    /** Doublings from [START_SIZE] (16, 32, 64, ...) up to [maxSize], at most [MAX_POINTS] of them. */
    fun defaultSizes(maxSize: Int): List<Int> {
        val out = ArrayList<Int>(MAX_POINTS)
        var n = START_SIZE
        while (n <= maxSize && out.size < MAX_POINTS) {
            out += n
            if (n > Int.MAX_VALUE / 2) break
            n *= 2
        }
        return out
    }

    /** The default sizes for [case]: doublings up to the schema maximum of its size parameter (empty without one). */
    fun defaultSizes(case: CompiledCase): List<Int> = sizeParamName(case)?.let { case.param(it) }?.type?.let { maxSize(it) }?.let { defaultSizes(it) } ?: emptyList()

    /** The largest element count [type] allows, or null for scalars (which have no size). */
    fun maxSize(type: ParamType): Int? = when (type) {
        is ParamType.IntArrP -> type.maxLength
        is ParamType.LongArrP -> type.maxLength
        is ParamType.StrP -> type.maxLength
        is ParamType.IntervalsP -> type.maxCount
        is ParamType.TreeP -> type.maxNodes
        is ParamType.GraphP -> type.maxNodes
        is ParamType.IntP, is ParamType.LongP, ParamType.BoolP -> null
    }

    /** The parameter a sweep grows: the Stress claim's size parameter, else the manifest's `sizeParam`. */
    fun sizeParamName(case: CompiledCase): String? = (case.claim as? Claim.Stress)?.let { case.schema.params.getOrNull(it.sizeParam)?.name } ?: case.manifest.sizeParam

    /** The values of every parameter but the size one: the manifest's `sweepDefaults`, else the schema default. */
    fun defaults(case: CompiledCase): Probe = case.manifest.sweepDefaults ?: case.schema.defaultProbe()

    /** The recipe of one sweep run. */
    fun recipe(case: CompiledCase, family: String, n: Int, seed: Long): ProbeRecipe = ProbeRecipe(family, n, seed, defaults(case))

    /** The probe of one sweep run, or null when the recipe does not expand on [case] (see [RecipeExpander]). */
    fun expand(case: CompiledCase, family: String, n: Int, seed: Long, sizeParam: String? = sizeParamName(case)): Probe? = RecipeExpander.expand(recipe(case, family, n, seed), case.schema, sizeParam, case.manifest.hashHint)

    /**
     * A cold flow of the sweep of [lane] on [family] over [sizes] (default [defaultSizes] of the case), checking for
     * cancellation before every run.
     */
    fun sweep(
        case: CompiledCase,
        lane: Int,
        family: String,
        sizes: List<Int> = defaultSizes(case),
        seed: Long,
        sizeParam: String? = sizeParamName(case),
    ): Flow<SweepPoint> = flow {
        val scratch = Scratch()
        for (n in sizes) {
            val point = measure(case, lane, family, n, seed, sizeParam, scratch) { currentCoroutineContext().ensureActive() } ?: continue
            emit(point)
            if (stopsAfter(point)) break
        }
    }

    /**
     * The same sweep as [sweep], run to completion on the calling thread. [checkCancel] is called before every run
     * (throw from it to abandon the sweep).
     */
    fun points(
        case: CompiledCase,
        lane: Int,
        family: String,
        sizes: List<Int> = defaultSizes(case),
        seed: Long,
        sizeParam: String? = sizeParamName(case),
        checkCancel: () -> Unit = {},
    ): List<SweepPoint> {
        val scratch = Scratch()
        val out = ArrayList<SweepPoint>(sizes.size)
        for (n in sizes) {
            val point = measure(case, lane, family, n, seed, sizeParam, scratch, checkCancel) ?: continue
            out += point
            if (stopsAfter(point)) break
        }
        return out
    }

    /** Whether the sweep stops after [point]: more than [STOP_FUEL] fuel, or a cost trap. */
    fun stopsAfter(point: SweepPoint): Boolean = point.fuel > STOP_FUEL || isCostTrap(point.trap)

    /** Reusable VM state for one sweep. */
    private class Scratch {
        val contract = VmState()
        val lane = VmState()
    }

    private inline fun measure(case: CompiledCase, lane: Int, family: String, n: Int, seed: Long, sizeParam: String?, scratch: Scratch, beforeRun: () -> Unit): SweepPoint? {
        val seeds = if (family == RANDOM_FAMILY) List(RANDOM_SEEDS) { seed + it } else listOf(seed)
        val runs = ArrayList<SweepPoint>(seeds.size)
        for (s in seeds) {
            beforeRun()
            val probe = expand(case, family, n, s, sizeParam) ?: continue
            if (!SchemaValidator.isValid(probe, case.schema)) continue
            if (case.contractRunner.run(probe, scratch.contract) !is ContractResult.Ok) continue
            val r = case.lanes[lane].vm.run(probe, RunConfig.Sweep, state = scratch.lane)
            runs += SweepPoint(n, r.fuel, r.steps, r.trap?.kind, if (family == RANDOM_FAMILY) s else null)
        }
        if (runs.isEmpty()) return null
        if (runs.size == 1) return runs[0]
        // Median fuel; finished runs order before trapped ones, ties keep seed order (sortedWith is stable).
        val ordered = runs.sortedWith(compareBy<SweepPoint> { it.trap != null }.thenBy { it.fuel })
        return ordered[(ordered.size - 1) / 2]
    }
}
