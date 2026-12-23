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
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** PNG images of the same map, apart so that the face can dim the lines behind the clock without darkening lakes. */
class MapImages(val lines: ByteArray, val water: ByteArray)

/** Finds the watch, draws the land around it and remembers the last drawing. */
class MapRepository(private val context: Context) {
    private val linesFile = File(context.filesDir, "lines.png")
    private val waterFile = File(context.filesDir, "water.png")
    private val state = context.getSharedPreferences("map", Context.MODE_PRIVATE)

    fun lastImages(): MapImages? =
        if (currentDesign) MapImages(linesFile.readBytes(), waterFile.readBytes()) else null

    /** False before the first map, and after an update that changed how maps are drawn. */
    private val currentDesign get() = state.getInt("design", 0) == DESIGN

    /** Whether the face showing this map is the one in use. */
    var faceInUse: Boolean
        get() = state.getBoolean("in use", true)
        set(value) = state.edit().putBoolean("in use", value).apply()

    /** Latitude and longitude of the last map. */
    fun lastPosition(): Pair<Double, Double>? {
        val lat = state.getString("lat", null)?.toDouble() ?: return null
        val lon = state.getString("lon", null)?.toDouble() ?: return null
        return lat to lon
    }

    /** Redraws if the wearer has moved noticeably. Returns true if there is a new map. */
    suspend fun refresh(gpsWaitMillis: Long): Boolean {
        val started = SystemClock.elapsedRealtime()
        val here = locate(gpsWaitMillis) ?: return false.also { Log.w(TAG, "no position") }
        val located = SystemClock.elapsedRealtime()
        // Also redrawn if the water data was unreachable last time, or an update changed the design.
        val current = currentDesign && state.getBoolean("complete", false)
        if (current && !hasMoved(here)) return false
        val data = MapData(context)
        val map = ContourMapper.build(data.terrain, data.water, here.latitude, here.longitude)
            ?: return false.also { Log.w(TAG, "no elevation data") }
        replace(linesFile, drawLines(map))
        replace(waterFile, drawWater(map))
        state.edit()
            .putString("lat", map.view.lat.toString())
            .putString("lon", map.view.lon.toString())
            .putFloat("span", map.view.spanMetres.toFloat())
            .putBoolean("complete", map.water != null)
            .putInt("design", DESIGN)
            .apply()
        Log.i(TAG, "map ready: position ${located - started} ms, drawing ${SystemClock.elapsedRealtime() - located} ms")
        return true
    }

    /** Swaps the file in one step, so a reader never sees half an image. */
    private fun replace(file: File, bytes: ByteArray) {
        val partial = File(file.path + ".tmp")
        partial.writeBytes(bytes)
        partial.renameTo(file)
    }

    /** Moved by more than 5% of the width shown. */
    private fun hasMoved(here: Location): Boolean {
        val (lat, lon) = lastPosition() ?: return true
        val distance = FloatArray(1)
        Location.distanceBetween(lat, lon, here.latitude, here.longitude, distance)
        return distance[0] > state.getFloat("span", 0f) * 0.05f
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
        const val DESIGN = 6 // raise when the drawing changes, so saved maps are replaced
        const val DARKEST = .26f // opacity of the lowest line
        const val SIZE = 480 // the 44 mm panel; the 40 mm one scales down
        val WATER = Color.rgb(0x0a, 0x24, 0x50)
    }
}
