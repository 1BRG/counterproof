package dev.counterproof.app.engine.capsule

import dev.counterproof.app.engine.vm.trace.TraceHash

/**
 * A deterministic glyph derived from a trace hash (blueprint Section 4.5). Same hash, same picture, on every device.
 *
 * - [cells]: 15 bits for a 5 by 5 grid mirrored left to right (3 columns of 5 rows are free).
 * - [rings]: 2 to 4 concentric rings.
 * - [hue]: 0 to 6, an index into the lane palette.
 */
data class SealGlyphBits(val cells: Int, val rings: Int, val hue: Int) {
    /** Whether the free cell at [column] (0..2) and [row] (0..4) is filled; bit `column * 5 + row` of [cells]. */
    fun filled(column: Int, row: Int): Boolean {
        require(column in 0 until FREE_COLUMNS && row in 0 until ROWS) { "cell ($column, $row) is outside the 3 by 5 free half" }
        return (cells ushr (column * ROWS + row)) and 1 == 1
    }

    companion object {
        const val ROWS: Int = 5
        const val FREE_COLUMNS: Int = 3

        fun of(hash: TraceHash): SealGlyphBits = of(hash.hi)

        /** From the high hash word alone (a capsule row stores `hashHi` / `hashLo`). */
        fun of(hashHi: Long): SealGlyphBits = SealGlyphBits(
            cells = (hashHi and 0x7FFF).toInt(),
            rings = 2 + ((hashHi ushr 15) and 0x3).toInt().coerceAtMost(2),
            hue = ((hashHi ushr 17) and 0x7).toInt() % 7,
        )
    }
}
