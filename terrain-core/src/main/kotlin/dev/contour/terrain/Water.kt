package dev.contour.terrain

/** One body of water: outer rings and holes with opposite winding, as x0,y0,x1,y1... in view coordinates. */
class WaterShape(val rings: List<FloatArray>)

/** Supplies the encoded "water" layer of one vector tile: empty if the tile has none, null if unavailable. */
fun interface WaterSource {
    fun load(z: Int, x: Int, y: Int): ByteArray?
}

/** Water inside the view, or null if the data could not be loaded. */
fun loadWater(source: WaterSource, view: View, zoom: Int): List<WaterShape>? {
    val tiles = TileBlock.load(view, zoom, margin = 0, source::load) ?: return null
    val span = view.span(zoom)
    val left = view.left(zoom)
    val top = view.top(zoom)
    return tiles.rows.flatMap { row ->
        tiles.columns.flatMap { column ->
            decodeWater(tiles[column, row]).map { shape ->
                WaterShape(shape.rings.map { ring ->
                    FloatArray(ring.size) {
                        if (it % 2 == 0) (((column + ring[it]) * TILE_SIZE - left) / span).toFloat()
                        else (((row + ring[it]) * TILE_SIZE - top) / span).toFloat()
                    }
                })
            }
        }
    }
}

/** Cuts one named layer out of a Mapbox Vector Tile, so only that part needs storing. */
fun extractLayer(tile: ByteArray, name: String): ByteArray {
    val reader = Protobuf(tile)
    while (reader.next()) {
        if (reader.field != 3) { reader.skip(); continue }
        val layer = reader.message()
        val probe = layer.copy()
        while (probe.next()) if (probe.field == 1) { if (probe.string() == name) return layer.bytes() } else probe.skip()
    }
    return ByteArray(0)
}

private const val POLYGON = 3

/** Decodes a vector-tile layer into polygons in 0..1 tile coordinates, leaving out pools and covered water. */
internal fun decodeWater(layer: ByteArray): List<WaterShape> {
    val features = ArrayList<Protobuf>()
    val keys = ArrayList<String>()
    val values = ArrayList<String?>()
    var extent = 4096
    val reader = Protobuf(layer)
    while (reader.next()) when (reader.field) {
        2 -> features += reader.message()
        3 -> keys += reader.string()
        4 -> {
            var text: String? = null
            val value = reader.message()
            while (value.next()) if (value.field == 1) text = value.string() else value.skip()
            values += text
        }
        5 -> extent = reader.varint()
        else -> reader.skip()
    }
    return features.mapNotNull { feature ->
        var type = 0
        var tags = IntArray(0)
        var geometry = IntArray(0)
        while (feature.next()) when (feature.field) {
            2 -> tags = feature.packed()
            3 -> type = feature.varint()
            4 -> geometry = feature.packed()
            else -> feature.skip()
        }
        val hidden = tags.toList().chunked(2).any { (key, value) ->
            keys[key] == "class" && values[value] == "swimming_pool" || keys[key] == "brunnel" && values[value] == "tunnel"
        }
        if (type != POLYGON || hidden) null else WaterShape(decodeRings(geometry, extent.toFloat()))
    }
}

/** Geometry commands: 1 = move, 2 = line, 7 = close; coordinates are zigzag deltas. */
private fun decodeRings(commands: IntArray, extent: Float): List<FloatArray> {
    val rings = ArrayList<FloatArray>()
    val ring = ArrayList<Float>()
    var i = 0
    var x = 0
    var y = 0
    while (i < commands.size) {
        val command = commands[i] and 7
        val count = commands[i++] ushr 3
        if (command == 7) {
            rings += ring.toFloatArray()
            ring.clear()
        } else repeat(count) {
            x += unzigzag(commands[i++])
            y += unzigzag(commands[i++])
            ring += x / extent
            ring += y / extent
        }
    }
    return rings
}

private fun unzigzag(n: Int) = (n ushr 1) xor -(n and 1)

/** The small part of the protobuf wire format that vector tiles use. */
private class Protobuf(private val data: ByteArray, private val start: Int = 0, private val end: Int = data.size) {
    private var position = start
    private var wireType = 0
    var field = 0
        private set

    fun next(): Boolean {
        if (position >= end) return false
        val tag = varint()
        field = tag ushr 3
        wireType = tag and 7
        return true
    }

    fun varint(): Int {
        var result = 0L
        var shift = 0
        while (true) {
            val b = data[position++].toInt()
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b >= 0) return result.toInt()
            shift += 7
        }
    }

    fun message(): Protobuf {
        val length = varint()
        position += length
        return Protobuf(data, position - length, position)
    }

    fun packed(): IntArray {
        val body = message()
        val out = ArrayList<Int>()
        while (body.position < body.end) out += body.varint()
        return out.toIntArray()
    }

    fun string() = String(message().bytes(), Charsets.UTF_8)
    fun bytes() = data.copyOfRange(start, end)
    fun copy() = Protobuf(data, start, end)

    fun skip() {
        when (wireType) {
            0 -> varint()
            1 -> position += 8
            2 -> message()
            5 -> position += 4
            else -> error("unsupported wire type $wireType")
        }
    }
}
