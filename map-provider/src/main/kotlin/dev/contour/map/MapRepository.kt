package dev.contour.map

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dev.contour.terrain.ContourMapper
import dev.contour.terrain.Layer
import dev.contour.terrain.View
import dev.contour.terrain.loadStreets
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Finds the watch, draws the land around it and remembers the last drawing. */
class MapRepository(private val context: Context) {
    private val linesFile = File(context.filesDir, "lines.png")
    private val areasFile = File(context.filesDir, "areas.png")
    private val state = context.getSharedPreferences("map", Context.MODE_PRIVATE)

    fun lastImages(): MapImages? =
        if (currentDesign) MapImages(linesFile.readBytes(), areasFile.readBytes()) else null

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

    /** Whether the last map shows what the wearer chose. */
    val matchesSettings get() = state.getString("settings", null) == MapSettings.load(context).key

    /** Redraws if the wearer has moved noticeably or chose other settings. Returns true if there is a new map. */
    suspend fun refresh(gpsWaitMillis: Long): Boolean {
        val started = SystemClock.elapsedRealtime()
        val here = locate(gpsWaitMillis) ?: return false.also { Log.w(TAG, "no position") }
        val located = SystemClock.elapsedRealtime()
        val settings = MapSettings.load(context)
        // Also redrawn if some data was unreachable last time, or an update changed the design.
        val current = currentDesign && state.getString("settings", null) == settings.key && state.getBoolean("complete", false)
        if (current && !hasMoved(here)) return false
        val data = MapData(context)
        val view = View(here.latitude, here.longitude, settings.spanMetres.toDouble())
        val onStreets = settings.layers - Layer.CONTOURS
        val wantsContours = Layer.CONTOURS in settings.layers
        val streets = if (onStreets.isEmpty()) emptyList() else loadStreets(data.streets, view, onStreets)
        val contours = if (wantsContours) ContourMapper.build(data.terrain, view)?.lines else emptyList()
        // Half a map is better than an old one, but nothing at all is not.
        val missing = streets == null || contours == null
        if (missing && streets.isNullOrEmpty() && contours.isNullOrEmpty()) return false.also { Log.w(TAG, "no map data") }
        val images = MapDrawing(streets.orEmpty(), contours.orEmpty(), settings).images()
        replace(linesFile, images.lines)
        replace(areasFile, images.areas)
        data.trim()
        state.edit()
            .putString("lat", view.lat.toString())
            .putString("lon", view.lon.toString())
            .putFloat("span", settings.spanMetres.toFloat())
            .putBoolean("complete", !missing)
            .putString("settings", settings.key)
            .putInt("design", DESIGN)
            .apply()
        Log.i(
            TAG,
            "map ready: position ${located - started} ms, drawing ${SystemClock.elapsedRealtime() - located} ms, " +
                "${(images.lines.size + images.areas.size) / 1024} kB",
        )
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

    private companion object {
        const val TAG = "ContourMap"
        const val DESIGN = 7 // raise when the drawing changes, so saved maps are replaced
    }
}
