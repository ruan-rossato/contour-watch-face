package dev.contour.map

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.location.Location
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dev.contour.terrain.ContourMap
import dev.contour.terrain.ContourMapper
import dev.contour.terrain.Units
import dev.contour.terrain.Zoom
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** PNG images of the same map, apart so that the face can dim the lines behind the clock without darkening lakes. */
class MapImages(val lines: ByteArray, val water: ByteArray, val altitude: String, val scale: String)

/** Finds the watch, draws the land around it and remembers the last drawing at each zoom. */
class MapRepository(private val context: Context) {
    private val state = context.getSharedPreferences("map", Context.MODE_PRIVATE)

    /** Whether the face showing this map is the one in use. */
    var faceInUse: Boolean
        get() = state.getBoolean("in use", true)
        set(value) = state.edit().putBoolean("in use", value).apply()

    var zoom: Zoom
        get() = Zoom.entries[state.getInt("zoom", 0)]
        private set(value) = state.edit().putInt("zoom", value.ordinal).apply()

    /** Feet where people use them, until the wearer chooses. */
    var units: Units
        get() = Units.entries[state.getInt("units", if (Locale.getDefault().country in FEET_COUNTRIES) 1 else 0)]
        set(value) = state.edit().putInt("units", value.ordinal).apply()

    fun lastImages(): MapImages? = Drawing(zoom).images()

    /** Latitude and longitude of the last map. */
    fun lastPosition(): Pair<Double, Double>? = Drawing(zoom).position()

    /** Redraws if the wearer has moved noticeably. Returns true if there is a new map. */
    suspend fun refresh(gpsWaitMillis: Long): Boolean {
        val started = SystemClock.elapsedRealtime()
        val here = locate(gpsWaitMillis) ?: return false.also { Log.w(TAG, "no position") }
        Log.i(TAG, "position ${SystemClock.elapsedRealtime() - started} ms")
        return drawing.withLock { draw(zoom, here.latitude, here.longitude) }
    }

    /**
     * Goes to the next zoom level, around the last known position: finding it again would only add a wait.
     * Without internet some levels may be missing, so it skips those. Returns false if there is no other.
     */
    suspend fun zoomNext(): Boolean = drawing.withLock {
        val (lat, lon) = lastPosition() ?: return false
        val levels = Zoom.entries
        val next = (1 until levels.size).map { levels[(zoom.ordinal + it) % levels.size] }
            .firstOrNull { Drawing(it).stillFits(lat, lon) || draw(it, lat, lon) } ?: return false
        zoom = next
        true
    }

    /** Draws the map again after the units changed. */
    suspend fun redraw(): Boolean = drawing.withLock {
        val (lat, lon) = lastPosition() ?: return false
        draw(zoom, lat, lon)
    }

    /** Returns false if the last drawing at this zoom will still do. */
    private fun draw(zoom: Zoom, lat: Double, lon: Double): Boolean {
        val target = Drawing(zoom)
        if (target.stillFits(lat, lon)) return false
        val started = SystemClock.elapsedRealtime()
        val data = MapData(context)
        val units = units
        val map = ContourMapper.build(data.terrain, data.water, lat, lon, zoom, units)
            ?: return false.also { Log.w(TAG, "no elevation data") }
        target.save(map, units)
        Log.i(TAG, "map ready: $zoom, drawing ${SystemClock.elapsedRealtime() - started} ms")
        return true
    }

    /** The last map drawn at one zoom level. */
    private inner class Drawing(private val zoom: Zoom) {
        private val linesFile = File(context.filesDir, "lines-$zoom.png")
        private val waterFile = File(context.filesDir, "water-$zoom.png")
        private val about = context.getSharedPreferences("map-$zoom", Context.MODE_PRIVATE)

        /** False before the first map, and after an update that changed how maps are drawn. */
        private val exists get() = about.getInt("design", 0) == DESIGN

        fun images() = if (!exists) null else MapImages(
            linesFile.readBytes(), waterFile.readBytes(), about.getString("altitude", "")!!, about.getString("scale", "")!!,
        )

        fun position(): Pair<Double, Double>? {
            if (!exists) return null
            return about.getString("lat", null)!!.toDouble() to about.getString("lon", null)!!.toDouble()
        }

        /** Moved by less than 5% of the width shown. Not if the water data was unreachable last time. */
        fun stillFits(lat: Double, lon: Double): Boolean {
            val (oldLat, oldLon) = position() ?: return false
            if (!about.getBoolean("complete", false) || about.getString("units", null) != units.name) return false
            val distance = FloatArray(1)
            Location.distanceBetween(oldLat, oldLon, lat, lon, distance)
            return distance[0] <= about.getFloat("span", 0f) * 0.05f
        }

        fun save(map: ContourMap, units: Units) {
            replace(linesFile, drawLines(map))
            replace(waterFile, drawWater(map))
            val numbers = NumberFormat.getInstance()
            about.edit()
                .putString("lat", map.view.lat.toString())
                .putString("lon", map.view.lon.toString())
                .putFloat("span", map.view.spanMetres.toFloat())
                .putBoolean("complete", map.water != null)
                .putString("units", units.name)
                .putString("altitude", "${numbers.format(map.altitude)} ${units.symbol}")
                .putString("scale", scale(map, units, numbers))
                .putInt("design", DESIGN)
                .commit() // before anyone is told there is a new map
        }

        private fun scale(map: ContourMap, units: Units, numbers: NumberFormat): String {
            val miles = units == Units.FEET
            numbers.maximumFractionDigits = if (map.view.spanMetres < 10_000) 1 else 0
            val width = numbers.format(map.view.spanMetres / if (miles) 1609.344 else 1000.0)
            val name = context.getString(when (zoom) {
                Zoom.NORMAL -> R.string.zoom_normal
                Zoom.WIDE -> R.string.zoom_wide
                Zoom.CLOSE -> R.string.zoom_close
            })
            return context.getString(
                R.string.scale, name, "$width ${if (miles) "mi" else "km"}", "${numbers.format(map.interval)} ${units.symbol}",
            )
        }
    }

    /** Swaps the file in one step, so a reader never sees half an image. */
    private fun replace(file: File, bytes: ByteArray) {
        val partial = File(file.path + ".tmp")
        partial.writeBytes(bytes)
        partial.renameTo(file)
    }

    /** Cheap fix first (phone or Wi-Fi), the watch's own GPS second, last known position third. */
    @SuppressLint("MissingPermission") // a missing permission surfaces as SecurityException below
    private suspend fun locate(gpsWaitMillis: Long): Location? = try {
        val client = LocationServices.getFusedLocationProviderClient(context)
        // Timed here too: Play services sometimes never answers, despite the duration given.
        suspend fun fix(priority: Int, waitMillis: Long) = withTimeoutOrNull(waitMillis + 500) {
            client.getCurrentLocation(
                CurrentLocationRequest.Builder()
                    .setPriority(priority)
                    .setDurationMillis(waitMillis)
                    .setMaxUpdateAgeMillis(20_000)
                    .build(),
                null,
            ).await()
        }
        fix(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 3_000)
            ?: fix(Priority.PRIORITY_HIGH_ACCURACY, gpsWaitMillis)
            ?: withTimeoutOrNull(1_000) { client.lastLocation.await() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun drawWater(map: ContourMap) = png { canvas ->
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WATER }
        for (shape in map.water.orEmpty()) {
            val path = Path()
            shape.rings.forEach { path.addPoints(it); path.close() }
            canvas.drawPath(path, fill)
        }
    }

    /** The higher the line, the lighter. */
    private fun drawLines(map: ContourMap) = png { canvas ->
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = SIZE / 450f
            strokeJoin = Paint.Join.ROUND
        }
        for ((elevation, lines) in map.lines.groupBy { it.elevation }) {
            val path = Path()
            lines.forEach { path.addPoints(it.points) }
            pen.alpha = (255 * (DARKEST + (1 - DARKEST) * map.relativeHeight(elevation))).toInt()
            canvas.drawPath(path, pen)
        }
    }

    /** PNG rather than a raw bitmap, which would exceed the 1 MB limit for passing data between apps. */
    private fun png(draw: (Canvas) -> Unit): ByteArray {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun Path.addPoints(p: FloatArray) {
        moveTo(p[0] * SIZE, p[1] * SIZE)
        for (i in 2 until p.size step 2) lineTo(p[i] * SIZE, p[i + 1] * SIZE)
    }

    private companion object {
        const val TAG = "ContourMap"
        const val DESIGN = 8 // raise when the drawing changes, so saved maps are replaced
        const val DARKEST = .26f // opacity of the lowest line
        const val SIZE = 480 // the 44 mm panel; the 40 mm one scales down
        const val WATER = Color.WHITE // the face multiplies it by its own colour, like the lines
        val FEET_COUNTRIES = setOf("US", "LR", "MM")
        val drawing = Mutex() // one at a time, whoever asks
    }
}
