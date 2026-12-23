package dev.contour.terrain

/** [water] is null when it could not be loaded; the lines are still usable. */
class ContourMap(val view: View, val lines: List<ContourLine>, val water: List<WaterShape>?) {
    private val lowest = lines.minOfOrNull { it.elevation } ?: 0
    private val highest = lines.maxOfOrNull { it.elevation } ?: 0

    /** 0 for the lowest line in view, 1 for the highest. Drawn dark to light, it shows which way is up. */
    fun relativeHeight(elevation: Int): Float =
        if (highest == lowest) 1f else (elevation - lowest).toFloat() / (highest - lowest)
}

/**
 * Builds the map for a position, with a line every 5 m. The width of ground shown adapts, so mountains
 * do not fill in solid white and gentle land still shows some lines.
 */
object ContourMapper {
    private val SPANS = doubleArrayOf(12_000.0, 8_000.0, 5_000.0, 3_000.0, 2_000.0, 1_200.0)
    private const val INTERVAL = 5

    /** Smallest comfortable mean gap: about 5.5 px on a 450 px face. */
    private const val MIN_GAP = 5.5 / 450

    /** Land too steep even for the smallest span gets every other line. */
    private const val TOO_DENSE = 5.0 / 450
    private const val GRID = 181

    fun build(terrain: TileSource, water: WaterSource, lat: Double, lon: Double): ContourMap? {
        for (span in SPANS) {
            val view = View(lat, lon, span)
            val zoom = zoomFor(span)
            val grid = sampleGrid(terrain, view, zoom, GRID) ?: return null
            var lines = traceContours(grid, INTERVAL)
            val gap = meanLineGap(lines)
            if (gap >= MIN_GAP || span == SPANS.last()) {
                if (gap < TOO_DENSE) lines = lines.filter { it.elevation % (2 * INTERVAL) == 0 }
                return ContourMap(view, lines, loadWater(water, view, zoom))
            }
        }
        return null
    }

    /** Finest zoom worth downloading: beyond 14 the 30 m source data holds no more detail. */
    private fun zoomFor(span: Double) = when {
        span > 6_000 -> 12
        span > 2_500 -> 13
        else -> 14
    }
}
