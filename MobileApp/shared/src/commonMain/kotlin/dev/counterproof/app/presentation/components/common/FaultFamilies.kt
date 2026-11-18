package dev.counterproof.app.presentation.components.common

/**
 * The fourteen canonical fault families of blueprint Section 5.3, in display order, with their labels. The Docket's
 * family filter and the Ledger's family grid both read labels from here, so a family is named the same everywhere.
 * Any other id (an imported or Foundry case) gets a readable label from [format].
 */
object FaultFamilies {
    private val labels: Map<String, String> = linkedMapOf(
        "identity-seed" to "Identity seed",
        "empty-input" to "Empty input",
        "off-by-one" to "Off-by-one",
        "overflow" to "Overflow",
        "rounding" to "Rounding",
        "duplicates" to "Duplicates",
        "greedy" to "Greedy",
        "graph-structure" to "Graph structure",
        "weighted-path" to "Weighted path",
        "hash-collision" to "Hash collision",
        "recursion-depth" to "Recursion depth",
        "quadratic-blowup" to "Quadratic blow-up",
        "spec-ambiguity" to "Spec ambiguity",
        "partial-fix" to "Partial fix",
    )

    /** The canonical ids in display order. */
    val canonical: List<String> = labels.keys.toList()

    fun isCanonical(id: String): Boolean = id in labels

    /** The display label of [id]: the canonical label, else [format]. */
    fun label(id: String): String = labels[id] ?: format(id)

    /** `my_custom-family` -> `My custom family`; blank -> `Unclassified`. */
    fun format(id: String): String {
        val words = id.trim().split('-', '_', ' ', '.').filter { it.isNotEmpty() }.map { it.lowercase() }
        if (words.isEmpty()) return UNCLASSIFIED
        return words.joinToString(" ").replaceFirstChar { it.uppercase() }
    }

    /** [ids] without duplicates: canonical families first in canonical order, then the others by label. */
    fun ordered(ids: Collection<String>): List<String> {
        val distinct = ids.toSet()
        return canonical.filter { it in distinct } + distinct.filterNot { isCanonical(it) }.sortedWith(compareBy({ format(it) }, { it }))
    }

    const val UNCLASSIFIED = "Unclassified"
}
