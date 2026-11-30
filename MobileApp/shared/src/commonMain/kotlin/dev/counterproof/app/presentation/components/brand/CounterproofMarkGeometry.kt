package dev.counterproof.app.presentation.components.brand

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The Counterproof mark in the 1024 px tile space, pure Kotlin so its centring is unit-testable without Compose.
 *
 * Each [Layer]'s path data is the Figma master's ("Icon / Ribbon D", Obsidian & Gold · Mismatch Slice), local to the
 * layer's own top-left. The master draws the ribbon's ring about x = 526, so the mark reads off-centre; [Layer.x] and
 * [Layer.y] add [CENTER_SHIFT_X] / [CENTER_SHIFT_Y], which put the tight bounding-box centre of the whole mark (round
 * caps and the crimson slice included) on the tile centre (512, 512). The Android adaptive foreground and the Desktop
 * icons use the same shift.
 */
internal object CounterproofMarkGeometry {
    const val ARTBOARD = 1024f
    const val CORNER_RADIUS = 224f
    const val EDGE_WIDTH = 2f

    /** Moves the master's mark (tight bounds x 225…786.72, y 211…821) so its centre lands on (512, 512). */
    const val CENTER_SHIFT_X = 6.139f
    const val CENTER_SHIFT_Y = -4f

    /** One filled ribbon piece: [pathData] (absolute M / C / L / Z) drawn at ([x], [y]) in tile space. */
    class Layer(figmaX: Float, figmaY: Float, val width: Float, val height: Float, val pathData: String) {
        val x: Float = figmaX + CENTER_SHIFT_X
        val y: Float = figmaY + CENTER_SHIFT_Y
    }

    /** The lower arc, warm brushed gold (left-to-right gradient), shifted +14 / +8 along the cut. */
    val gold = Layer(
        figmaX = 306.782f,
        figmaY = 600.128f,
        width = 479.939f,
        height = 220.872f,
        pathData = "M358.081 24.648C382.577 -4.543 426.099 -8.35 455.291 16.145C484.483 40.641 488.289 84.163 463.794 113.355" +
            "C424.088 160.673 370.784 194.63 311.118 210.617C251.452 226.603 188.313 223.846 130.268 202.718" +
            "C79.171 184.12 34.203 152.078 0 110.158L122.457 39.458C138.292 54.124 156.969 65.58 177.467 73.041" +
            "C208.9 84.482 243.093 85.975 275.403 77.318C307.714 68.661 336.579 50.272 358.081 24.648Z",
    )

    /** The crimson mismatch slice capping the gold at the 7:30 cut. */
    val band = Layer(
        figmaX = 282.475f,
        figmaY = 606.797f,
        width = 146.766f,
        height = 103.489f,
        pathData = "M119.558 0C120.982 2.264 122.463 4.497 124.003 6.695C130.678 16.228 138.318 24.965 146.766 32.789" +
            "L24.308 103.489C19.656 97.788 15.201 91.906 10.96 85.849C7.111 80.352 3.458 74.741 0 69.027L119.558 0Z",
    )

    /** The upper arc, deep obsidian (top-to-bottom gradient). */
    val obsidian = Layer(
        figmaX = 225f,
        figmaY = 211f,
        width = 547.721f,
        height = 437.594f,
        pathData = "M198.05 18.154C256.095 -2.974 319.235 -5.731 378.9 10.255C438.566 26.242 491.87 60.198 531.576 107.517" +
            "C556.072 136.708 552.265 180.231 523.073 204.727C493.882 229.222 450.359 225.415 425.863 196.224" +
            "C404.361 170.6 375.496 152.211 343.186 143.554C310.875 134.897 276.682 136.39 245.249 147.831" +
            "C213.816 159.272 186.664 180.107 167.478 207.508C148.291 234.909 138 267.55 138 301" +
            "C138 324.372 143.026 347.349 152.598 368.419L32.781 437.594C11.324 395.46 0 348.677 0 301" +
            "C0 239.23 19.005 178.954 54.435 128.355C89.865 77.755 140.005 39.281 198.05 18.154Z",
    )

    /** Bottom to top, the master's layer order. */
    val layers: List<Layer> = listOf(gold, band, obsidian)

    /** An axis-aligned box in tile space. */
    data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f
    }

    /** The tight bounds of the placed mark: curve extrema, not control points (a C's control hull overshoots its arc). */
    fun markBounds(): Bounds = layers.map { tightBounds(it.pathData, it.x, it.y) }.reduce { a, b ->
        Bounds(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))
    }

    /** Tight bounds of an absolute M / C / L / Z path translated by ([dx], [dy]). */
    fun tightBounds(pathData: String, dx: Float = 0f, dy: Float = 0f): Bounds {
        val tokens = TOKEN.findAll(pathData).map { it.value }.toList()
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        fun include(x: Float, y: Float) {
            minX = min(minX, x)
            minY = min(minY, y)
            maxX = max(maxX, x)
            maxY = max(maxY, y)
        }
        var curX = 0f
        var curY = 0f
        var i = 0
        fun num(offset: Int) = tokens[i + offset].toFloat()
        while (i < tokens.size) {
            when (tokens[i]) {
                "M", "L" -> {
                    curX = num(1) + dx
                    curY = num(2) + dy
                    include(curX, curY)
                    i += 3
                }

                "C" -> {
                    val x1 = num(1) + dx
                    val y1 = num(2) + dy
                    val x2 = num(3) + dx
                    val y2 = num(4) + dy
                    val x3 = num(5) + dx
                    val y3 = num(6) + dy
                    include(x3, y3)
                    for (t in extrema(curX, x1, x2, x3) + extrema(curY, y1, y2, y3)) {
                        include(cubic(curX, x1, x2, x3, t), cubic(curY, y1, y2, y3, t))
                    }
                    curX = x3
                    curY = y3
                    i += 7
                }

                "Z" -> i += 1

                else -> error("Unsupported path token ${tokens[i]}")
            }
        }
        return Bounds(minX, minY, maxX, maxY)
    }

    private val TOKEN = Regex("[MCLZ]|-?\\d*\\.?\\d+")

    private fun cubic(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
        val u = 1f - t
        return u * u * u * a + 3f * u * u * t * b + 3f * u * t * t * c + t * t * t * d
    }

    /** Parameters in (0, 1) where the 1-D cubic's derivative is zero. */
    private fun extrema(a: Float, b: Float, c: Float, d: Float): List<Float> {
        val qa = -a + 3f * b - 3f * c + d
        val qb = 2f * (a - 2f * b + c)
        val qc = b - a
        val roots = if (qa == 0f) {
            if (qb == 0f) emptyList() else listOf(-qc / qb)
        } else {
            val disc = qb * qb - 4f * qa * qc
            if (disc < 0f) emptyList() else sqrt(disc).let { r -> listOf((-qb + r) / (2f * qa), (-qb - r) / (2f * qa)) }
        }
        return roots.filter { it > 0f && it < 1f }
    }
}
