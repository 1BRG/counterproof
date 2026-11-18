package dev.counterproof.app.engine.debrief

import kotlin.math.abs

/**
 * Grades a session's committed probes in order (blueprint Section 4.5). `best` is the highest proximity among earlier
 * valid probes (0 if none), `prev` the proximity of the previous valid probe; the first matching rule wins:
 *
 * 1. not valid: [AttemptGrade.OutOfContract]
 * 2. split and `reducedSize == size`: [AttemptGrade.MinimalWitness]
 * 3. split: [AttemptGrade.Witness]
 * 4. `proximity >= 0.90` and `best < 0.90`: [AttemptGrade.NearMiss]
 * 5. `proximity > best + eps`: [AttemptGrade.Advance]
 * 6. an earlier valid probe has the same path signature and a proximity within `eps`: [AttemptGrade.Echo]
 * 7. `prev` exists and `proximity < prev - eps`: [AttemptGrade.Drift]
 * 8. otherwise: [AttemptGrade.Hold]
 *
 * Out-of-Contract probes never set `best` or `prev`. Deterministic and allocation-light; safe to re-run on every
 * commit and after every reduction.
 */
object AttemptClassifier {
    const val EPS: Float = 0.02f
    const val NEAR_MISS: Float = 0.90f

    /** Grades [attempts], taken in ascending ordinal order; the result is in that order too. */
    fun classify(attempts: List<AttemptFacts>): List<GradedAttempt> {
        val ordered = attempts.sortedBy { it.ordinal }
        val out = ArrayList<GradedAttempt>(ordered.size)
        val earlier = ArrayList<AttemptFacts>(ordered.size) // earlier valid probes
        var best = 0f
        var prev: Float? = null
        for (a in ordered) {
            val p = a.proximity
            val grade = when {
                !a.valid -> AttemptGrade.OutOfContract
                a.split && a.reducedSize != null && a.reducedSize == a.size -> AttemptGrade.MinimalWitness
                a.split -> AttemptGrade.Witness
                p >= NEAR_MISS && best < NEAR_MISS -> AttemptGrade.NearMiss
                p > best + EPS -> AttemptGrade.Advance
                earlier.any { it.pathSignature == a.pathSignature && abs(it.proximity - p) <= EPS } -> AttemptGrade.Echo
                prev != null && p < prev - EPS -> AttemptGrade.Drift
                else -> AttemptGrade.Hold
            }
            out += GradedAttempt(a, grade, if (grade == AttemptGrade.Witness) reducibleBy(a) else null)
            if (a.valid) {
                if (p > best) best = p
                prev = p
                earlier += a
            }
        }
        return out
    }

    /** `1 - reducedElements / elements` once Reduce has run; null before. An empty witness is not reducible (0). */
    fun reducibleBy(facts: AttemptFacts): Float? {
        val reduced = facts.reducedSize ?: return null
        val elements = facts.size.elements
        if (elements <= 0) return 0f
        return (1f - reduced.elements.toFloat() / elements).coerceIn(0f, 1f)
    }
}
