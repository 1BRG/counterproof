package dev.counterproof.app.engine.probe.brush

import dev.counterproof.app.engine.probe.HashHint
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.engine.probe.Repairer
import dev.counterproof.app.engine.probe.Rng

/** What a string brush sees: target length [n], the alphabet and its first two distinct characters. */
class StringContext internal constructor(val n: Int, val type: ParamType.StrP, val rng: Rng) {
    val alphabet: String = type.alphabet.ifEmpty { "a" }
    val c0: Char = alphabet[0]
    val c1: Char = alphabet.firstOrNull { it != c0 } ?: c0

    fun draw(): Char = alphabet[rng.nextInt(alphabet.length)]
}

class StringBrush(
    override val id: String,
    override val label: String,
    private val generate: StringContext.() -> String,
) : Brush {
    override fun appliesTo(type: ParamType): Boolean = type is ParamType.StrP

    override fun apply(current: ProbeValue, type: ParamType, size: Int, rng: Rng): ProbeValue {
        if (type !is ParamType.StrP) return current
        return ProbeValue.StrV(StringContext(size.coerceIn(type.minLength, type.maxLength), type, rng).generate())
    }
}

/**
 * A brush that fills the first two `String` parameters with a pair of colliding strings when the schema has two;
 * with a single string parameter it writes the first string of the pair.
 */
abstract class PairBrush : Brush {
    override fun appliesTo(type: ParamType): Boolean = type is ParamType.StrP

    /** The pair for [type] (the first string parameter's type). */
    abstract fun pair(type: ParamType.StrP, rng: Rng, hashHint: HashHint?): Pair<String, String>

    override fun apply(current: ProbeValue, type: ParamType, size: Int, rng: Rng): ProbeValue {
        if (type !is ParamType.StrP) return current
        return ProbeValue.StrV(pair(type, rng, null).first)
    }

    override fun applyToProbe(probe: Probe, paramIndex: Int, schema: InputSchema, size: Int, rng: Rng, hashHint: HashHint?): Probe {
        val strings = schema.params.indices.filter { schema.params[it].type is ParamType.StrP }
        if (strings.size < 2) return super.applyToProbe(probe, paramIndex, schema, size, rng, hashHint)
        val (i, j) = strings
        val ti = schema.params[i].type
        val tj = schema.params[j].type
        val (a, b) = pair(ti as ParamType.StrP, rng, hashHint)
        return probe
            .withValue(i, Repairer.repairValue(ProbeValue.StrV(a), ti), schema)
            .withValue(j, Repairer.repairValue(ProbeValue.StrV(b), tj), schema)
    }
}

/**
 * `t(0) = c0`, `t(k+1) = t(k) + flip(t(k))` with the largest `k <= 11` that fits `maxLength` (2048 characters at
 * `k = 11`). `t(11)` and `flip(t(11))` collide under every polynomial hash with an odd base modulo 2^64.
 */
object ThueMorseBrush : PairBrush() {
    override val id = "thue-morse"
    override val label = "Thue–Morse"
    const val MAX_K = 11

    override fun pair(type: ParamType.StrP, rng: Rng, hashHint: HashHint?): Pair<String, String> {
        val ctx = StringContext(0, type, rng)
        var k = 0
        while (k < MAX_K && (1 shl (k + 1)) <= type.maxLength) k++
        return Pair(fit(sequence(k, ctx.c0, ctx.c1), type, ctx.c0), fit(sequence(k, ctx.c1, ctx.c0), type, ctx.c0))
    }

    /** `t(k)` over `(a, b)`: position `i` is `b` when `i` has an odd number of set bits. */
    fun sequence(k: Int, a: Char, b: Char): String = CharArray(1 shl k) { if (it.countOneBits() % 2 == 0) a else b }.concatToString()

    /** Padding both strings with the same suffix keeps them colliding: the hash difference only gains a factor. */
    private fun fit(s: String, type: ParamType.StrP, pad: Char): String = when {
        s.length > type.maxLength -> s.take(type.maxLength.coerceAtLeast(0))
        s.length < type.minLength -> s + pad.toString().repeat(type.minLength - s.length)
        else -> s
    }
}

/** Two distinct strings of length `8.coerceIn(minLength, maxLength)` sharing the case's polynomial hash. */
object CollisionPairBrush : PairBrush() {
    override val id = "collision-pair"
    override val label = "Collision pair"
    val DEFAULT_HINT = HashHint(131L, 1_000_000_007L)

    override fun pair(type: ParamType.StrP, rng: Rng, hashHint: HashHint?): Pair<String, String> {
        val hint = hashHint ?: DEFAULT_HINT
        val alphabet = type.alphabet.ifEmpty { "a" }
        return CollisionSearch.findPair(alphabet, 8.coerceIn(type.minLength, type.maxLength), hint.base, hint.modulus, rng)
    }
}

object StringBrushes {
    val all: List<Brush> = listOf(
        StringBrush("all-same", "All same") {
            val c = draw()
            c.toString().repeat(n)
        },
        StringBrush("alternating", "Alternating") { CharArray(n) { if (it % 2 == 0) c0 else c1 }.concatToString() },
        StringBrush("palindrome", "Palindrome") {
            val half = CharArray((n + 1) / 2) { draw() }
            CharArray(n) { i -> half[minOf(i, n - 1 - i)] }.concatToString()
        },
        ThueMorseBrush,
        CollisionPairBrush,
    )

    internal fun random(ctx: StringContext): String = CharArray(ctx.n) { ctx.draw() }.concatToString()
}
