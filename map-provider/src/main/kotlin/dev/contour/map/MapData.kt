package dev.contour.map

import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.util.Log
import dev.contour.terrain.TILE_SIZE
import dev.contour.terrain.TileSource
import dev.contour.terrain.WaterSource
import dev.contour.terrain.extractLayer
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Map data kept on disk: land barely changes, so places already visited work offline. */
class MapData(context: Context) {
    private val network = context.getSystemService(ConnectivityManager::class.java)
    private val folder = File(context.cacheDir, "tiles").apply { mkdirs() }

    /** Elevation from AWS Open Data. */
    val terrain = TileSource { z, x, y ->
        cached("terrain-$z-$x-$y.png") { download("$TERRAIN_URL/$z/$x/$y.png") }?.let { png ->
            val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size)
            if (bitmap?.width != TILE_SIZE || bitmap.height != TILE_SIZE) return@let null
            IntArray(TILE_SIZE * TILE_SIZE).also { bitmap.getPixels(it, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE) }
        }
    }

    /** OpenStreetMap water from OpenFreeMap. Only the water layer is stored, 1-3 kB instead of several hundred. */
    val water = WaterSource { z, x, y ->
        cached("water-$z-$x-$y.pbf") {
            waterUrl?.replace("{z}", "$z")?.replace("{x}", "$x")?.replace("{y}", "$y")
                ?.let { download(it) }
                ?.let { extractLayer(it, "water") }
        }
    }

    /** The tile address contains a weekly data version, so it is looked up when first needed. */
    private val waterUrl: String? by lazy {
        download(WATER_INDEX_URL)?.let { Regex("https://[^\"]+\\.pbf").find(String(it))?.value }
    }

    private fun cached(name: String, fetch: () -> ByteArray?): ByteArray? {
        val file = File(folder, name)
        if (file.exists()) return file.readBytes()
        val bytes = fetch() ?: return null
        val partial = File.createTempFile("tile", null, folder)
        partial.writeBytes(bytes)
        partial.renameTo(file)
        return bytes
    }

    private fun download(url: String): ByteArray? {
        if (network.activeNetwork == null) return null // rather than waiting for a timeout
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 25_000
        return try {
            connection.inputStream.use { it.readBytes() }
        } catch (e: IOException) {
            // Host only: the full address would put the wearer's rough position in the log.
            Log.w("ContourMap", "download from ${connection.url.host} failed: ${e.javaClass.simpleName}")
            null
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TERRAIN_URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium"
        const val WATER_INDEX_URL = "https://tiles.openfreemap.org/planet"
    }
}
