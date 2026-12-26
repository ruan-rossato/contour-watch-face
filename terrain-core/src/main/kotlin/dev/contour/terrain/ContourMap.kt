package dev.contour.terrain

/** Contour lines [interval] metres apart. */
class ContourMap(val interval: Int, val lines: List<ContourLine>)

/** Draws the land inside a view, with the lines as close together as stays readable. */
object ContourMapper {
    private val INTERVALS = intArrayOf(5, 10, 20, 50, 100)

    /** Smallest comfortable mean gap: about 7.5 px on a 450 px face, leaving room for streets. */
    private const val MIN_GAP = 7.5 / 450
    private const val GRID = 181

    /** Null if the elevation data could not be loaded. */
    fun build(terrain: TileSource, view: View): ContourMap? {
        val grid = sampleGrid(terrain, view, zoomFor(view.spanMetres), GRID) ?: return null
        for (interval in INTERVALS) {
            val lines = traceContours(grid, interval)
            if (meanLineGap(lines) >= MIN_GAP || interval == INTERVALS.last()) return ContourMap(interval, lines)
        }
        return null
    }

    /** Finest zoom worth downloading: beyond 14 the 30 m source data holds no more detail. */
    private fun zoomFor(span: Double) = if (span > 2_500) 13 else 14
}
