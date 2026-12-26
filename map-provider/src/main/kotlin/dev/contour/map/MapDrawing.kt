package dev.contour.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import dev.contour.terrain.ContourLine
import dev.contour.terrain.Kind
import dev.contour.terrain.Layer
import dev.contour.terrain.Shape
import dev.contour.terrain.shows
import java.io.ByteArrayOutputStream

/** PNG images of the same map: apart, so that the always-on screen can show the lines alone. */
class MapImages(val lines: ByteArray, val areas: ByteArray)

/** Draws the map. Widths are in pixels of a 450 px face showing 2 km. */
class MapDrawing(private val streets: List<Shape>, private val contours: List<ContourLine>, private val settings: MapSettings) {

    /** Where there are no main roads to compete with, smaller lines may be brighter. */
    private val quiet = !streets.shows(Layer.MAIN_ROADS)
    private val byKind = streets.groupBy { it.kind }
    private val widthFactor = when {
        settings.spanMetres < 1_500 -> 1.25f
        settings.spanMetres < 2_500 -> 1f
        else -> .8f
    }

    fun images() = MapImages(png(::drawLines), png(::drawAreas))

    private fun drawAreas(canvas: Canvas) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        for ((kind, color) in listOf(Kind.PARK to PARK, Kind.BUILDING to BUILDING, Kind.WATER to WATER)) {
            fill.color = color
            canvas.drawPath(path(kind), fill)
        }
        canvas.drawPath(path(Kind.STREAM), pen(WATER, 1.2f, 1f))
    }

    private fun drawLines(canvas: Canvas) {
        val dim = settings.brightness.factor
        val up = if (quiet) 2.2f else 1f

        val land = Path()
        contours.forEach { land.addPoints(it.points) }
        canvas.drawPath(land, pen(CONTOUR, 1f, (if (quiet) 1f else .8f) * dim))

        val rails = pen(Color.WHITE, if (quiet) 1.3f else .9f, .38f * up * dim)
        rails.pathEffect = DashPathEffect(floatArrayOf(4 * PIXEL, 2.5f * PIXEL), 0f)
        canvas.drawPath(path(Kind.RAILWAY), rails)

        for ((kind, width, opacity) in ROADS) {
            // The smallest would fill in solid on the widest map.
            if (settings.spanMetres > 2_500 && (kind == Kind.PATH || kind == Kind.SERVICE)) continue
            val wider = if (quiet && kind == Kind.PATH) 1.6f else 1f
            canvas.drawPath(path(kind), pen(Color.WHITE, width * widthFactor * wider, minOf(.88f, opacity * up) * dim))
        }
    }

    private fun pen(shade: Int, width: Float, opacity: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = shade
        alpha = (255 * opacity).toInt()
        style = Paint.Style.STROKE
        strokeWidth = width * PIXEL
        strokeJoin = Paint.Join.ROUND
    }

    /** All shapes of a kind in one path, so that overlaps between tiles don't show. */
    private fun path(kind: Kind) = Path().apply {
        for (shape in byKind[kind].orEmpty()) for (part in shape.parts) {
            addPoints(part)
            if (kind.isArea) close()
        }
    }

    private fun Path.addPoints(p: FloatArray) {
        moveTo(p[0] * SIZE, p[1] * SIZE)
        for (i in 2 until p.size step 2) lineTo(p[i] * SIZE, p[i + 1] * SIZE)
    }

    /** PNG rather than a raw bitmap, which would exceed the 1 MB limit for passing data between apps. */
    private fun png(draw: (Canvas) -> Unit): ByteArray {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private data class Road(val kind: Kind, val width: Float, val opacity: Float)

    private companion object {
        const val SIZE = 480 // the 44 mm panel; the 40 mm one scales down
        const val PIXEL = SIZE / 450f
        val PARK = Color.rgb(0x0d, 0x24, 0x14)
        val BUILDING = Color.rgb(0x20, 0x20, 0x20)
        val WATER = Color.rgb(0x0a, 0x24, 0x50)
        val CONTOUR = Color.rgb(0xd9, 0xa5, 0x66)
        val ROADS = listOf(
            Road(Kind.PATH, .5f, .22f), Road(Kind.SERVICE, .5f, .25f), Road(Kind.MINOR, .9f, .42f),
            Road(Kind.TERTIARY, 1.3f, .58f), Road(Kind.SECONDARY, 1.6f, .7f), Road(Kind.PRIMARY, 1.9f, .8f),
            Road(Kind.MOTORWAY, 2.2f, .88f),
        )
    }
}
