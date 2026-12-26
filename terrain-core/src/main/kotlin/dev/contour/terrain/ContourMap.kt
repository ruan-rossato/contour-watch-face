package dev.contour.terrain

import kotlin.math.hypot
import kotlin.math.roundToInt

/** Units for heights: how many go in a metre, and the line spacings that look natural on a map, finest first. */
enum class Units(val perMetre: Float, val symbol: String, internal val intervals: IntArray) {
    METRES(1f, "m", intArrayOf(5, 10, 20, 50, 100, 200, 500, 1000)),
    FEET(3.28084f, "ft", intArrayOf(20, 40, 100, 200, 500, 1000, 2000, 4000)),
}

/** How much ground to show, compared with the width that suits the land. In the order a tap goes through them. */
enum class Zoom(internal val factor: Double) { NORMAL(1.0), WIDE(4.0), CLOSE(0.4) }

/**
 * [interval] is the height between lines, and [altitude] the height at the centre, both in the units asked for.
 * [water] is null when it could not be loaded; the lines are still usable.
 */
class ContourMap(
    val view: View,
    val lines: List<ContourLine>,
    val interval: Int,
    val altitude: Int,
    val water: List<WaterShape>?,
) {
    private val lowest = lines.minOfOrNull { it.elevation } ?: 0
    private val highest = lines.maxOfOrNull { it.elevation } ?: 0

    /** 0 for the lowest line in view, 1 for the highest. Drawn dark to light, it shows which way is up. */
    fun relativeHeight(elevation: Int): Float =
        if (highest == lowest) 1f else (elevation - lowest).toFloat() / (highest - lowest)
}

/**
 * Builds the map for a position. The width of ground shown adapts, so mountains do not fill in solid white
 * and gentle land still shows some lines. Zoomed out, the lines are spaced further apart in height.
 */
object ContourMapper {
    private val SPANS = doubleArrayOf(12_000.0, 8_000.0, 5_000.0, 3_000.0, 2_000.0, 1_200.0)

    /** Smallest comfortable mean gap between lines: about 5.5 px on a 450 px face. */
    private const val MIN_GAP = 5.5 / 450

    /** Zoomed out there is more to take in, so the lines get more room. */
    private const val MIN_GAP_WIDE = 8.0 / 450

    /** Where the land is too steep even for the smallest span, a little less than [MIN_GAP] will do. */
    private const val TOO_DENSE = 5.0 / 450
    private const val GRID = 181

    /** Finest zoom worth downloading: beyond it the 30 m source data holds no more detail. */
    private const val FINEST_TILES = 14

    fun build(
        terrain: TileSource, water: WaterSource, lat: Double, lon: Double,
        zoom: Zoom = Zoom.NORMAL, units: Units = Units.METRES,
    ): ContourMap? {
        fun grid(view: View) = sampleGrid(terrain, view, tileZoom(view.spanMetres), GRID, units.perMetre)

        // Always from the most detailed data, so the altitude stays the same when zooming.
        val here = sampleGrid(terrain, View(lat, lon, 60.0), FINEST_TILES, 3, units.perMetre) ?: return null
        val finest = units.intervals.first()
        var view = View(lat, lon, SPANS.first())
        var grid = grid(view) ?: return null
        for (span in SPANS.drop(1)) {
            if (lineGap(grid, finest) >= MIN_GAP) break
            view = View(lat, lon, span)
            grid = grid(view) ?: return null
        }
        if (zoom != Zoom.NORMAL) {
            view = View(lat, lon, view.spanMetres * zoom.factor)
            grid = grid(view) ?: return null
        }
        val room = if (zoom == Zoom.WIDE) MIN_GAP_WIDE else TOO_DENSE
        val interval = units.intervals.firstOrNull { lineGap(grid, it) >= room } ?: units.intervals.last()
        return ContourMap(
            view, traceContours(grid, interval), interval,
            altitude = here[1, 1].roundToInt(),
            loadWater(water, view, tileZoom(view.spanMetres)),
        )
    }

    private fun tileZoom(span: Double) = when {
        span > 25_000 -> 10
        span > 12_000 -> 11
        span > 6_000 -> 12
        span > 2_500 -> 13
        else -> FINEST_TILES
    }
}

/**
 * Mean gap between neighbouring lines, as a fraction of the view width, if lines were drawn every [interval].
 * It follows from how steep the land is, so nothing needs tracing. Like the lines, it leaves out the sea.
 */
fun lineGap(grid: HeightGrid, interval: Int): Double {
    val cells = grid.size - 1
    var steepness = 0.0
    for (y in 0 until cells) for (x in 0 until cells) {
        val a = grid[x, y]; val b = grid[x + 1, y]; val c = grid[x, y + 1]; val d = grid[x + 1, y + 1]
        if (a + b + c + d <= 0) continue
        steepness += hypot((b - a + d - c) / 2, (c - a + d - b) / 2)
    }
    return if (steepness == 0.0) Double.POSITIVE_INFINITY else interval * cells / steepness
}
