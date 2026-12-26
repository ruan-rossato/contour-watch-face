package dev.contour.terrain

import java.io.File
import java.net.URI
import java.util.zip.GZIPInputStream
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import kotlin.system.measureTimeMillis

/** The widest map the design preview shows; it zooms in for the others. */
private const val SPAN = 3_000.0

/**
 * Runs the real pipeline and writes SVG paths as JSON, in tenths of a 450-unit face with 0,0 in the centre.
 * Arguments: the output file, then places as "Name;lat;lon".
 */
fun main(args: Array<String>) {
    val terrain = TileSource { z, x, y ->
        val image = ImageIO.read(URI("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/$z/$x/$y.png").toURL())
        image.getRGB(0, 0, TILE_SIZE, TILE_SIZE, null, 0, TILE_SIZE)
    }
    val template = Regex("https://[^\"]+\\.pbf").find(URI("https://tiles.openfreemap.org/planet").toURL().readText())!!.value
    val streets = StreetSource { z, x, y ->
        val raw = URI(template.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")).toURL().readBytes()
        val gzipped = raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()
        extractLayers(if (gzipped) GZIPInputStream(raw.inputStream()).readBytes() else raw, STREET_LAYERS)
            .also { println("  tile $z/$x/$y: ${raw.size / 1024} kB, ${it.size / 1024} kB kept") }
    }
    fun unit(v: Float) = ((v - .5f) * 4500).roundToInt()
    fun path(p: FloatArray, closed: Boolean) = buildString {
        var x = unit(p[0]); var y = unit(p[1])
        append("M$x $y")
        for (i in 2 until p.size step 2) {
            val nx = unit(p[i]); val ny = unit(p[i + 1])
            if (nx != x || ny != y) append("l${nx - x} ${ny - y}")
            x = nx; y = ny
        }
        if (closed) append('Z')
    }

    val json = args.drop(1).toList().parallelStream().map { place ->
        val (name, lat, lon) = place.split(";")
        val view = View(lat.toDouble(), lon.toDouble(), SPAN)
        val out = StringBuilder()
        val ms = measureTimeMillis {
            val shapes = loadStreets(streets, view, Layer.entries.toSet()) ?: error("no streets for $name")
            val land = ContourMapper.build(terrain, view) ?: error("no terrain for $name")
            out.append("{\"name\":\"$name\",\"step\":${land.interval},\"d\":{")
            for ((kind, group) in shapes.groupBy { it.kind }) {
                out.append("\"$kind\":\"")
                group.forEach { shape -> shape.parts.forEach { out.append(path(it, kind.isArea)) } }
                out.append("\",")
            }
            out.append("\"CONTOUR\":\"")
            land.lines.forEach { out.append(path(it.points, false)) }
            out.append("\"}}")
        }
        println("$name: $ms ms, ${out.length / 1024} kB")
        out.toString()
    }.toList()
    File(args[0]).writeText(json.joinToString(",", "[", "]"))
}
