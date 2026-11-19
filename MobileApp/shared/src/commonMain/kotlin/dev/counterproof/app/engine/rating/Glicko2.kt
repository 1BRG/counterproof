package dev.counterproof.app.engine.rating

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Glickman's Glicko-2 rating system, step for step as published (blueprint Section 4.5). Each finished session is one
 * rating period with one opponent: the falsifier updates with score `s` against the case, the case with `1 - s`
 * against the falsifier. With [Efficiency][dev.counterproof.app.engine.debrief.Efficiency]'s scores in `0.0..1.0`.
 *
 * This is one of the two engines allowed to use `Double`; nothing here feeds a trace hash.
 *
 * @param tau the system constant that limits volatility change.
 * @param epsilon the convergence tolerance of the Illinois iteration.
 */
class Glicko2(private val tau: Double = DEFAULT_TAU, private val epsilon: Double = DEFAULT_EPSILON) {
    init {
        require(tau > 0.0) { "tau must be positive" }
        require(epsilon > 0.0) { "epsilon must be positive" }
    }

    /**
     * One rating period for [player] on epoch day [today]. Each result is an opponent (its pre-period state) and the
     * player's score against it in `0.0..1.0` (clamped).
     *
     * - Inactivity first: `phi = sqrt(phi^2 + t * sigma^2)` with `t` the whole days since `lastPlayedDay`, capped at
     *   [MAX_INACTIVE_DAYS] (0 when `today` is not after it).
     * - With no results only the inactivity growth applies: rating and volatility are unchanged and `lastPlayedDay`
     *   stays, because no game was played. Otherwise `lastPlayedDay` becomes [today].
     * - The new deviation is clamped to `minDeviation..`[MAX_DEVIATION]. Bundled cases pass
     *   [BUNDLED_CASE_MIN_DEVIATION] so one device's results cannot freeze a case's rating.
     */
    fun update(player: RatingState, results: List<Pair<RatingState, Double>>, today: Long, minDeviation: Double = MIN_DEVIATION): RatingState {
        require(minDeviation in 0.0..MAX_DEVIATION) { "minDeviation must be in 0..$MAX_DEVIATION" }
        val player = sanitize(player)
        // A result that cannot be scored (non-finite opponent, NaN score) is not a game: it would turn the rating into NaN.
        val results = results.filter { (opponent, score) -> !score.isNaN() && opponent.rating.isFinite() && opponent.deviation.isFinite() && opponent.deviation >= 0.0 }
        val mu = (player.rating - BASE_RATING) / SCALE
        val sigma = player.volatility
        val days = (today - player.lastPlayedDay).coerceIn(0L, MAX_INACTIVE_DAYS)
        val phiBase = player.deviation / SCALE
        val phi = sqrt(phiBase * phiBase + days * sigma * sigma)

        // Step 3 and 4: the estimated variance v and the improvement Delta.
        var vInv = 0.0
        var sumScore = 0.0
        for ((opponent, rawScore) in results) {
            val s = rawScore.coerceIn(0.0, 1.0)
            val muJ = (opponent.rating - BASE_RATING) / SCALE
            val gJ = g(opponent.deviation / SCALE)
            val e = expected(mu, muJ, gJ)
            vInv += gJ * gJ * e * (1.0 - e)
            sumScore += gJ * (s - e)
        }
        if (results.isEmpty() || !(vInv > 0.0)) {
            return player.copy(deviation = clampDeviation(SCALE * phi, minDeviation))
        }
        val v = 1.0 / vInv
        val delta = v * sumScore

        // Step 5: the new volatility by the Illinois algorithm.
        val sigmaPrime = newVolatility(phi, sigma, v, delta)

        // Steps 6 to 8.
        val phiStar = sqrt(phi * phi + sigmaPrime * sigmaPrime)
        val phiPrime = 1.0 / sqrt(1.0 / (phiStar * phiStar) + 1.0 / v)
        val muPrime = mu + phiPrime * phiPrime * sumScore
        return RatingState(
            rating = SCALE * muPrime + BASE_RATING,
            deviation = clampDeviation(SCALE * phiPrime, minDeviation),
            volatility = sigmaPrime,
            lastPlayedDay = maxOf(today, player.lastPlayedDay),
        )
    }

    /** Convenience for the one-opponent periods the app plays. */
    fun update(player: RatingState, opponent: RatingState, score: Double, today: Long, minDeviation: Double = MIN_DEVIATION): RatingState = update(player, listOf(opponent to score), today, minDeviation)

    private fun newVolatility(phi: Double, sigma: Double, v: Double, delta: Double): Double {
        val a = ln(sigma * sigma)
        val phi2 = phi * phi
        val tau2 = tau * tau
        fun f(x: Double): Double {
            val ex = exp(x)
            val d = phi2 + v + ex
            return ex * (delta * delta - phi2 - v - ex) / (2.0 * d * d) - (x - a) / tau2
        }
        var bigA = a
        var bigB: Double
        if (delta * delta > phi2 + v) {
            bigB = ln(delta * delta - phi2 - v)
        } else {
            var k = 1
            while (f(a - k * tau) < 0.0 && k < MAX_ITERATIONS) k++
            bigB = a - k * tau
        }
        var fA = f(bigA)
        var fB = f(bigB)
        var iterations = 0
        while (abs(bigB - bigA) > epsilon && iterations < MAX_ITERATIONS) {
            val c = bigA + (bigA - bigB) * fA / (fB - fA)
            val fC = f(c)
            if (fC * fB <= 0.0) {
                bigA = bigB
                fA = fB
            } else {
                fA /= 2.0
            }
            bigB = c
            fB = fC
            iterations++
        }
        return exp(bigA / 2.0)
    }

    private fun clampDeviation(rd: Double, minDeviation: Double): Double = if (rd.isNaN()) MAX_DEVIATION else rd.coerceIn(minDeviation, MAX_DEVIATION)

    /**
     * A damaged stored triple (NaN or infinite rating, deviation or volatility, or a volatility that is not positive)
     * would poison every later period; its broken parts restart from the defaults (rating 1500, RD 350, volatility 0.06).
     */
    private fun sanitize(state: RatingState): RatingState = RatingState(
        rating = state.rating.takeIf { it.isFinite() } ?: BASE_RATING,
        deviation = state.deviation.takeIf { it.isFinite() && it >= 0.0 } ?: MAX_DEVIATION,
        volatility = state.volatility.takeIf { it.isFinite() && it > 0.0 } ?: RatingState.DEFAULT_VOLATILITY,
        lastPlayedDay = state.lastPlayedDay,
    )

    companion object {
        const val DEFAULT_TAU: Double = 0.5
        const val DEFAULT_EPSILON: Double = 1e-6

        /** Glicko-2's conversion factor between the Glicko and Glicko-2 scales. */
        const val SCALE: Double = 173.7178
        const val BASE_RATING: Double = 1500.0
        const val MIN_DEVIATION: Double = 30.0
        const val MAX_DEVIATION: Double = 350.0

        /** A bundled case's deviation floor (and its shipped deviation is above it). */
        const val BUNDLED_CASE_MIN_DEVIATION: Double = 60.0
        const val MAX_INACTIVE_DAYS: Long = 365L
        private const val MAX_ITERATIONS = 1_000

        fun g(phi: Double): Double = 1.0 / sqrt(1.0 + 3.0 * phi * phi / (PI * PI))

        fun expected(mu: Double, muJ: Double, gJ: Double): Double = 1.0 / (1.0 + exp(-gJ * (mu - muJ)))
    }
}
