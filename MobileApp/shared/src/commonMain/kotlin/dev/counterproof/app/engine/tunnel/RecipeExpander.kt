package dev.counterproof.app.engine.tunnel

import dev.counterproof.app.engine.probe.HashHint
import dev.counterproof.app.engine.probe.InputSchema
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.Repairer
import dev.counterproof.app.engine.probe.Rng
import dev.counterproof.app.engine.probe.brush.BrushRegistry

/**
 * Expands a [ProbeRecipe] into its probe, identically on every device (blueprint Section 4.5): the recipe's `defaults`
 * repaired to the schema, then the family's brush builds the size parameter with `size` elements and an [Rng] seeded
 * from `(seed, size)`, i.e. `Rng(seed).fork(size)`. The Wind Tunnel's size sweep (Epic 9) must expand recipes through
 * this object so a sealed Stress capsule reproduces.
 */
object RecipeExpander {
    /** The generator for a recipe: `Rng(seed).fork(size)`. */
    fun rngFor(recipe: ProbeRecipe): Rng = Rng(recipe.seed).fork(recipe.size.toLong())

    /**
     * The probe [recipe] stands for, or null when its family is not a known brush, the size is negative, or the brush
     * does not apply to the size parameter. [sizeParam] names the parameter the size applies to; when null, the first
     * parameter the brush applies to is used.
     */
    fun expand(recipe: ProbeRecipe, schema: InputSchema, sizeParam: String? = null, hashHint: HashHint? = null): Probe? {
        if (recipe.size < 0) return null
        val brush = BrushRegistry.byId(recipe.family) ?: return null
        val index = if (sizeParam != null) {
            schema.params.indexOfFirst { it.name == sizeParam }
        } else {
            schema.params.indexOfFirst { brush.appliesTo(it.type) }
        }
        if (index < 0 || !brush.appliesTo(schema.params[index].type)) return null
        val base = Repairer.repair(recipe.defaults, schema)
        return brush.applyToProbe(base, index, schema, recipe.size, rngFor(recipe), hashHint)
    }
}
