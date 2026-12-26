package dev.contour.map

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import dev.contour.terrain.TILE_SIZE
import dev.contour.terrain.TileSource
import dev.contour.terrain.STREET_LAYERS
import dev.contour.terrain.StreetSource
import dev.contour.terrain.extractLayers
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Map data kept on disk: land barely changes, so places already visited work offline. */
class MapData(context: Context) {
    private val folder = File(context.cacheDir, "tiles").apply { mkdirs() }

    /** Elevation from AWS Open Data. */
    val terrain = TileSource { z, x, y ->
        cached("terrain-$z-$x-$y.png") { download("$TERRAIN_URL/$z/$x/$y.png") }?.let { png ->
            val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size)
            if (bitmap?.width != TILE_SIZE || bitmap.height != TILE_SIZE) return@let null
            IntArray(TILE_SIZE * TILE_SIZE).also { bitmap.getPixels(it, 0, TILE_SIZE, 0, 0, TILE_SIZE, TILE_SIZE) }
        }
    }

    /** OpenStreetMap streets, water, parks and buildings from OpenFreeMap. Place names and the like are not stored. */
    val streets = StreetSource { z, x, y ->
        cached("streets-$z-$x-$y.pbf.gz") {
            streetsUrl?.replace("{z}", "$z")?.replace("{x}", "$x")?.replace("{y}", "$y")
                ?.let { download(it) }
                ?.let { zip(extractLayers(it, STREET_LAYERS)) }
        }?.let { GZIPInputStream(it.inputStream()).use { zip -> zip.readBytes() } }
    }

    /** The tile address contains a weekly data version, so it is looked up when first needed. */
    private val streetsUrl: String? by lazy {
        download(STREETS_INDEX_URL)?.let { Regex("https://[^\"]+\\.pbf").find(String(it))?.value }
    }

    private fun cached(name: String, fetch: () -> ByteArray?): ByteArray? {
        val file = File(folder, name)
        if (file.exists()) return file.readBytes().also { file.setLastModified(System.currentTimeMillis()) }
        val bytes = fetch() ?: return null
        val partial = File.createTempFile("tile", null, folder)
        partial.writeBytes(bytes)
        partial.renameTo(file)
        return bytes
    }

    /** Forgets the places not visited for longest once the tiles take up too much room. */
    fun trim() {
        val files = folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }
        var total = 0L
        for (file in files) {
            total += file.length()
            if (total > MOST_STORED) file.delete()
        }
    }

    private fun zip(bytes: ByteArray) =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    private fun download(url: String): ByteArray? {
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
        const val MOST_STORED = 60_000_000L // bytes
        const val TERRAIN_URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium"
        const val STREETS_INDEX_URL = "https://tiles.openfreemap.org/planet"
    }
}
