package dev.contour.terrain

import java.util.Optional
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

const val TILE_SIZE = 256

/** Supplies one 256x256 Terrarium tile as packed RGB pixels, or null if unavailable. Called from several threads. */
fun interface TileSource {
    fun load(z: Int, x: Int, y: Int): IntArray?
}

/** Terrarium encoding: metres = R * 256 + G + B / 256 - 32768. */
fun decodeTerrarium(rgb: Int): Float {
    val r = rgb shr 16 and 0xff
    val g = rgb shr 8 and 0xff
    val b = rgb and 0xff
    return r * 256f + g + b / 256f - 32768f
}

/** Web-Mercator position in global pixels at zoom [z]. */
fun mercatorX(lon: Double, z: Int): Double = (lon + 180.0) / 360.0 * TILE_SIZE * (1 shl z)

fun mercatorY(lat: Double, z: Int): Double {
    val phi = lat.coerceIn(-85.0, 85.0) * PI / 180.0
    return (1.0 - ln(tan(phi) + 1.0 / cos(phi)) / PI) / 2.0 * TILE_SIZE * (1 shl z)
}

fun metresPerPixel(lat: Double, z: Int): Double =
    40_075_016.686 * cos(lat * PI / 180.0) / (TILE_SIZE * (1 shl z).toDouble())

/** Square grid of elevations covering the view; row 0 is north. */
class HeightGrid(val size: Int, val values: FloatArray) {
    operator fun get(x: Int, y: Int): Float = values[y * size + x]
}

/** A north-up square of ground [spanMetres] wide, centred on a position. */
class View(val lat: Double, val lon: Double, val spanMetres: Double) {
    /** Global pixel bounds at a zoom level. */
    fun span(z: Int) = spanMetres / metresPerPixel(lat, z)
    fun left(z: Int) = mercatorX(lon, z) - span(z) / 2
    fun top(z: Int) = mercatorY(lat, z) - span(z) / 2
}

/** A block of tiles loaded in parallel; columns and rows are unwrapped tile numbers. */
class TileBlock<T : Any>(val columns: IntRange, val rows: IntRange, private val tiles: List<T>) {
    private val width = columns.last - columns.first + 1

    operator fun get(column: Int, row: Int): T = tiles[(row - rows.first) * width + column - columns.first]

    companion object {
        /** Loads every tile touching the view plus [margin] pixels. Null if any tile is unavailable. */
        fun <T : Any> load(view: View, zoom: Int, margin: Int, loadTile: (Int, Int, Int) -> T?): TileBlock<T>? {
            fun range(start: Double) = Math.floorDiv(floor(start).toInt() - margin, TILE_SIZE)..
                Math.floorDiv(floor(start + view.span(zoom)).toInt() + margin, TILE_SIZE)
            val columns = range(view.left(zoom))
            val rows = range(view.top(zoom))
            val count = 1 shl zoom
            val tiles = rows.flatMap { y -> columns.map { x -> x to y } }.parallelStream().map { (x, y) ->
                // Longitude wraps at the antimeridian; latitude stops at the edge of the map.
                Optional.ofNullable(loadTile(zoom, Math.floorMod(x, count), y.coerceIn(0, count - 1)))
            }.toList().map { it.orElse(null) ?: return null }
            return TileBlock(columns, rows, tiles)
        }
    }
}

/** Samples elevations across the view. Null if any tile is missing. */
fun sampleGrid(source: TileSource, view: View, zoom: Int, size: Int): HeightGrid? {
    val tiles = TileBlock.load(view, zoom, margin = 3, source::load) ?: return null
    val spanPx = view.span(zoom)
    // -0.5: tile values sit at pixel centres.
    val left = view.left(zoom) - 0.5
    val top = view.top(zoom) - 0.5

    fun elevation(px: Int, py: Int): Float {
        val tile = tiles[Math.floorDiv(px, TILE_SIZE), Math.floorDiv(py, TILE_SIZE)]
        return decodeTerrarium(tile[Math.floorMod(py, TILE_SIZE) * TILE_SIZE + Math.floorMod(px, TILE_SIZE)])
    }

    val out = FloatArray(size * size)
    val wx = FloatArray(4)
    val wy = FloatArray(4)
    for (gy in 0 until size) {
        val sy = top + spanPx * gy / (size - 1)
        val iy = floor(sy).toInt()
        bSpline((sy - iy).toFloat(), wy)
        for (gx in 0 until size) {
            val sx = left + spanPx * gx / (size - 1)
            val ix = floor(sx).toInt()
            bSpline((sx - ix).toFloat(), wx)
            var sum = 0f
            for (j in 0..3) for (i in 0..3) sum += wx[i] * wy[j] * elevation(ix + i - 1, iy + j - 1)
            out[gy * size + gx] = sum
        }
    }
    return HeightGrid(size, out)
}

/** Cubic B-spline weights: interpolates and lightly smooths, hiding the stair-steps of 30 m source data. */
private fun bSpline(t: Float, w: FloatArray) {
    val u = 1 - t
    w[0] = u * u * u / 6
    w[1] = (3 * t * t * t - 6 * t * t + 4) / 6
    w[2] = (3 * u * u * u - 6 * u * u + 4) / 6
    w[3] = t * t * t / 6
}
