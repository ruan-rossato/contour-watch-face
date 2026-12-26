package dev.contour.terrain

import java.io.File
import java.net.URI
import java.util.zip.GZIPInputStream
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import kotlin.system.measureTimeMillis

/**
 * Runs the real pipeline and writes lines and water as JSON (tenths of a 450-unit face).
 * Arguments: the output file, then places as "Name;lat;lon", optionally followed by ";WIDE" or ";CLOSE" and ";FEET".
 */
fun main(args: Array<String>) {
    val terrain = TileSource { z, x, y ->
        val image = ImageIO.read(URI("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/$z/$x/$y.png").toURL())
        image.getRGB(0, 0, TILE_SIZE, TILE_SIZE, null, 0, TILE_SIZE)
    }
    val template = Regex("https://[^\"]+\\.pbf").find(URI("https://tiles.openfreemap.org/planet").toURL().readText())!!.value
    val water = WaterSource { z, x, y ->
        val url = template.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")
        val raw = URI(url).toURL().readBytes()
        val gzipped = raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()
        extractLayer(if (gzipped) GZIPInputStream(raw.inputStream()).readBytes() else raw, "water")
            .also { println("  water $z/$x/$y: ${raw.size / 1024} kB tile, ${it.size} B kept") }
    }
    fun path(points: FloatArray) = points.joinToString(",", "[", "]") { (it * 4500).roundToInt().toString() }

    val json = args.drop(1).toList().parallelStream().map { place ->
        val (name, lat, lon) = place.split(";")
        val zoom = Zoom.entries.find { it.name in place.split(";") } ?: Zoom.NORMAL
        val units = Units.entries.find { it.name in place.split(";") } ?: Units.METRES
        var built: ContourMap? = null
        val ms = measureTimeMillis { built = ContourMapper.build(terrain, water, lat.toDouble(), lon.toDouble(), zoom, units) }
        val map = built ?: error("no terrain for $name")
        println("$name: ${map.view.spanMetres.toInt()} m wide, ${map.lines.size} lines, " +
            "one every ${map.interval} ${units.symbol}, altitude ${map.altitude}, ${map.water?.size} water shapes, $ms ms")
        val lines = map.lines.joinToString(",", "[", "]") { path(it.points) }
        val heights = map.lines.joinToString(",", "[", "]") { "%.2f".format(java.util.Locale.ROOT, map.relativeHeight(it.elevation)) }
        val shapes = map.water.orEmpty().joinToString(",", "[", "]") { s -> s.rings.joinToString(",", "[", "]") { path(it) } }
        """{"name":"$name","zoom":"$zoom","span":${map.view.spanMetres.toInt()},"interval":"${map.interval} ${units.symbol}","altitude":"${map.altitude} ${units.symbol}","heights":$heights,"lines":$lines,"water":$shapes}"""
    }.toList()
    File(args[0]).writeText(json.joinToString(",", "[", "]"))
}
