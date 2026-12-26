package dev.contour.terrain

/** One feature of a vector tile: polygons as rings with holes wound the other way, or lines. In 0..1 tile coordinates. */
internal class TileFeature(val type: Int, val tags: Map<String, String?>, val parts: List<FloatArray>) {
    companion object {
        const val LINE = 2
        const val POLYGON = 3
    }
}

/** Keeps only the named layers of a Mapbox Vector Tile, so that the rest need not be stored. */
fun extractLayers(tile: ByteArray, names: Set<String>): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    forEachLayer(tile) { name, layer ->
        if (name in names) {
            val bytes = layer.bytes()
            out.write(LAYER shl 3 or 2)
            var length = bytes.size
            while (length ushr 7 != 0) { out.write(length and 0x7f or 0x80); length = length ushr 7 }
            out.write(length)
            out.write(bytes)
        }
    }
    return out.toByteArray()
}

/** Decodes the features of the layers for which [wanted] is true. */
internal fun decodeTile(tile: ByteArray, wanted: (String) -> Boolean): List<Pair<String, TileFeature>> {
    val out = ArrayList<Pair<String, TileFeature>>()
    forEachLayer(tile) { name, layer -> if (wanted(name)) decodeLayer(layer).mapTo(out) { name to it } }
    return out
}

private const val LAYER = 3

private fun forEachLayer(tile: ByteArray, action: (String, Protobuf) -> Unit) {
    val reader = Protobuf(tile)
    while (reader.next()) {
        if (reader.field != LAYER) { reader.skip(); continue }
        val layer = reader.message()
        val probe = layer.copy()
        while (probe.next()) if (probe.field == 1) { action(probe.string(), layer); break } else probe.skip()
    }
}

private fun decodeLayer(reader: Protobuf): List<TileFeature> {
    val features = ArrayList<Protobuf>()
    val keys = ArrayList<String>()
    val values = ArrayList<String?>()
    var extent = 4096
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
    return features.map { feature ->
        var type = 0
        var tags = IntArray(0)
        var geometry = IntArray(0)
        while (feature.next()) when (feature.field) {
            2 -> tags = feature.packed()
            3 -> type = feature.varint()
            4 -> geometry = feature.packed()
            else -> feature.skip()
        }
        val named = HashMap<String, String?>()
        for (i in 0 until tags.size - 1 step 2) named[keys[tags[i]]] = values[tags[i + 1]]
        TileFeature(type, named, decodeParts(geometry, extent.toFloat()))
    }
}

/** Geometry commands: 1 = move, 2 = line, 7 = close; coordinates are zigzag deltas. */
private fun decodeParts(commands: IntArray, extent: Float): List<FloatArray> {
    val parts = ArrayList<FloatArray>()
    var part = FloatArray(32)
    var size = 0
    var i = 0
    var x = 0
    var y = 0
    fun finish() {
        if (size > 0) parts += part.copyOf(size)
        size = 0
    }
    while (i < commands.size) {
        val command = commands[i] and 7
        val count = commands[i++] ushr 3
        if (command == 7) { finish(); continue }
        repeat(count) {
            if (command == 1) finish()
            x += unzigzag(commands[i++])
            y += unzigzag(commands[i++])
            if (size == part.size) part = part.copyOf(size * 2)
            part[size++] = x / extent
            part[size++] = y / extent
        }
    }
    finish()
    return parts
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
        var out = IntArray(16)
        var size = 0
        while (body.position < body.end) {
            if (size == out.size) out = out.copyOf(size * 2)
            out[size++] = body.varint()
        }
        return out.copyOf(size)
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
