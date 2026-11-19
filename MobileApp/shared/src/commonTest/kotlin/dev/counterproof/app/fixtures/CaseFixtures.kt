package dev.counterproof.app.fixtures

import dev.counterproof.app.engine.casefile.Budget
import dev.counterproof.app.engine.casefile.CaseJson
import dev.counterproof.app.engine.casefile.CaseManifest
import dev.counterproof.app.engine.casefile.CaseSpec
import dev.counterproof.app.engine.casefile.ClaimKind
import dev.counterproof.app.engine.casefile.CompileOutcome
import dev.counterproof.app.engine.casefile.CompiledCase
import dev.counterproof.app.engine.casefile.Guard
import dev.counterproof.app.engine.casefile.LaneManifest
import dev.counterproof.app.engine.casefile.LaneRole
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamSpec
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.run.BenchEngine
import dev.counterproof.app.engine.tunnel.ComplexityClass
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.fail

/** Bundled-corpus loading and small inline cases for engine tests. */
object CaseFixtures {
    const val CORPUS_DIR = "files/corpus"

    /** R21: its witnesses are 1024- and 2048-character Thue-Morse pairs (see [BUDGET_CAPPED]). */
    const val HASH_OVERFLOW_ID = "hash-overflow-64"

    /**
     * Cases whose raw witness cannot be certified 1-minimal within `ShrinkBudget.Default`: no smaller probe fails, but
     * `drop-chunks` alone has 4,095 candidates per 2,048-character string, so the default 2,000 evaluations run out
     * first and the reduction honestly reports `minimal = false`. They get dedicated tests instead of the generic loops.
     */
    val BUDGET_CAPPED: Set<String> = setOf(HASH_OVERFLOW_ID)

    val engine = BenchEngine()

    /** The case ids of `files/corpus/index.json`, in display order. */
    suspend fun corpusIds(): List<String> {
        val index = Json.parseToJsonElement(readBundledBytes("$CORPUS_DIR/index.json").decodeToString()).jsonObject
        return index.getValue("cases").jsonArray.map { it.jsonPrimitive.content }
    }

    suspend fun corpusVersion(): Int {
        val index = Json.parseToJsonElement(readBundledBytes("$CORPUS_DIR/index.json").decodeToString()).jsonObject
        return index.getValue("corpusVersion").jsonPrimitive.content.toInt()
    }

    suspend fun loadSpec(id: String): CaseSpec {
        val dir = "$CORPUS_DIR/$id"
        val caseJson = readBundledBytes("$dir/case.json").decodeToString()
        val manifest = CaseJson.decodeManifest(caseJson)
        val contract = readBundledBytes("$dir/${CaseSpec.CONTRACT_FILE}").decodeToString()
        val lanes = manifest.lanes.map { readBundledBytes("$dir/${it.file}").decodeToString() }
        return CaseSpec(manifest, contract, lanes)
    }

    suspend fun loadCorpus(): List<CaseSpec> = corpusIds().map { loadSpec(it) }

    fun compile(spec: CaseSpec): CompiledCase = when (val r = engine.compile(spec)) {
        is CompileOutcome.Success -> r.case
        is CompileOutcome.Failure -> fail("Case ${spec.id} does not compile:\n${r.diagnostics.joinToString("\n")}")
    }

    /** An inline two-lane Refute case over one `a: IntArray` parameter. */
    fun refute(
        id: String,
        suspect: String,
        reference: String,
        contract: String = INT_ARRAY_CONTRACT,
        schema: InputSchema = intArraySchema(),
    ): CaseSpec = CaseSpec(
        CaseManifest(
            id = id,
            title = id,
            claim = ClaimKind.REFUTE,
            family = "test",
            statement = "test case",
            schema = schema,
            lanes = listOf(
                LaneManifest("lane_0.kite", "Suspect", LaneRole.SUSPECT),
                LaneManifest("lane_1.kite", "Reference", LaneRole.REFERENCE, sealed = true),
            ),
        ),
        contract.trimIndent(),
        listOf(suspect.trimIndent(), reference.trimIndent()),
    )

    fun intArraySchema(minLength: Int = 1, maxLength: Int = 64, min: Int = -1000, max: Int = 1000, magnitude: Long = 2000): InputSchema = InputSchema(listOf(ParamSpec("a", ParamType.IntArrP(minLength, maxLength, min, max))), magnitude)

    val INT_ARRAY_CONTRACT = """
        fun contract(a: IntArray) {
            require(a.size in 1..64) { "length must be 1 to 64" }
            for (x in a) require(x in -1000..1000) { "values must be within -1000..1000" }
        }
    """

    /** The blueprint's `longest-run` Suspect with its authored target (Sections 3.1 and 4.1). */
    val LONGEST_RUN_SUSPECT = """
        fun solve(a: IntArray): Int {
            var best = 1
            var run = 1
            for (i in 1 until a.size) {
                //@target a[i] == a[i - 1]
                if (a[i] >= a[i - 1]) {
                    run++
                } else {
                    run = 1
                }
                best = maxOf(best, run)
            }
            return best
        }
    """

    val LONGEST_RUN_REFERENCE = """
        fun solve(a: IntArray): Int {
            var best = 1
            var run = 1
            for (i in 1 until a.size) {
                if (a[i] > a[i - 1]) {
                    run++
                } else {
                    run = 1
                }
                best = maxOf(best, run)
            }
            return best
        }
    """

    fun longestRun(): CompiledCase = compile(refute("longest-run", LONGEST_RUN_SUSPECT, LONGEST_RUN_REFERENCE))

    /** An inline Arbitrate case: one VARIANT lane per source, over one `a: IntArray` parameter by default. */
    fun arbitrate(
        id: String,
        lanes: List<String>,
        guards: List<Guard> = emptyList(),
        contract: String = INT_ARRAY_CONTRACT,
        schema: InputSchema = intArraySchema(),
        title: String = id,
    ): CaseSpec = CaseSpec(
        CaseManifest(
            id = id,
            title = title,
            claim = ClaimKind.ARBITRATE,
            family = "test",
            statement = "test case",
            schema = schema,
            lanes = lanes.indices.map { LaneManifest("lane_$it.kite", "V$it", LaneRole.VARIANT) },
            guards = guards,
        ),
        contract.trimIndent(),
        lanes.map { it.trimIndent() },
    )

    /** A contract for `a: IntArray` with 0..2,048 elements in -1000..1000 (Wind Tunnel sweeps). */
    val SWEEP_CONTRACT = """
        fun contract(a: IntArray) {
            require(a.size in 0..2048) { "length must be 0 to 2048" }
            for (x in a) require(x in -1000..1000) { "values must be within -1000..1000" }
        }
    """

    /** A one-lane Stress case over `a: IntArray` (0..[maxLength] elements) with [budget] on `a`. */
    fun stress(
        id: String,
        lane: String,
        budget: Budget = Budget(ComplexityClass.N, 100.0, "a"),
        contract: String = SWEEP_CONTRACT,
        maxLength: Int = 2048,
    ): CaseSpec = CaseSpec(
        CaseManifest(
            id = id,
            title = id,
            claim = ClaimKind.STRESS,
            family = "test",
            statement = "test case",
            schema = intArraySchema(minLength = 0, maxLength = maxLength),
            lanes = listOf(LaneManifest("lane_0.kite", "Suspect", LaneRole.SUSPECT)),
            budget = budget,
            sizeParam = "a",
        ),
        contract.trimIndent(),
        listOf(lane.trimIndent()),
    )

    /** Maximum of an array: two correct variants, then a zero seed (wrong when every value is negative), then one that skips the last element. */
    val MAX_LANES = listOf(
        """
        fun solve(a: IntArray): Int {
            var m = a[0]
            for (x in a) {
                if (x > m) {
                    m = x
                }
            }
            return m
        }
        """,
        """
        fun solve(a: IntArray): Int {
            var m = a[0]
            for (i in 1 until a.size) {
                m = maxOf(m, a[i])
            }
            return m
        }
        """,
        """
        fun solve(a: IntArray): Int {
            var m = 0
            for (x in a) {
                if (x > m) {
                    m = x
                }
            }
            return m
        }
        """,
        """
        fun solve(a: IntArray): Int {
            var m = a[0]
            for (i in 1 until a.size - 1) {
                if (a[i] > m) {
                    m = a[i]
                }
            }
            return m
        }
        """,
    )

    fun maxCase(): CompiledCase = compile(arbitrate("array-max", MAX_LANES, title = "Array max"))

    /** A correct sort (copy, then sort). */
    val SORT_CORRECT = """
        fun solve(a: IntArray): IntArray {
            val b = a.copyOf()
            b.sort()
            return b
        }
    """

    /** Orders only the first two elements: a permutation of the input, but unsorted from three elements on. */
    val SORT_FIRST_TWO = """
        fun solve(a: IntArray): IntArray {
            val b = a.copyOf()
            if (b.size >= 2 && b[0] > b[1]) {
                val t = b[0]
                b[0] = b[1]
                b[1] = t
            }
            return b
        }
    """

    /** [SORT_FIRST_TWO] written differently (same behaviour). */
    val SORT_FIRST_TWO_ALT = """
        fun solve(a: IntArray): IntArray {
            val c = a.copyOf()
            if (c.size > 1) {
                if (c[1] < c[0]) {
                    val tmp = c[1]
                    c[1] = c[0]
                    c[0] = tmp
                }
            }
            return c
        }
    """

    /** Drops the last element (shorter, not a permutation). */
    val DROP_LAST = """
        fun solve(a: IntArray): IntArray {
            val b = IntArray(a.size - 1)
            for (i in 0 until a.size - 1) {
                b[i] = a[i]
            }
            return b
        }
    """

    /** Appends a zero (longer). */
    val APPEND_ZERO = """
        fun solve(a: IntArray): IntArray {
            val b = IntArray(a.size + 1)
            for (i in 0 until a.size) {
                b[i] = a[i]
            }
            return b
        }
    """

    /** Reverses (order-sensitive and not idempotent). */
    val REVERSE = """
        fun solve(a: IntArray): IntArray {
            val b = a.copyOf()
            b.reverse()
            return b
        }
    """
}
