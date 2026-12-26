package dev.contour.terrain

import kotlin.math.hypot

/** What the wearer can switch on and off. */
enum class Layer { MAIN_ROADS, SIDE_STREETS, PATHS, RAILWAYS, WATER, PARKS, BUILDINGS, CONTOURS }

/** The kinds of shape on the map, in drawing order: areas first, then lines from least to most important. */
enum class Kind(val layer: Layer, val isArea: Boolean = false) {
    PARK(Layer.PARKS, isArea = true),
    BUILDING(Layer.BUILDINGS, isArea = true),
    WATER(Layer.WATER, isArea = true),
    STREAM(Layer.WATER),
    RAILWAY(Layer.RAILWAYS),
    PATH(Layer.PATHS),
    SERVICE(Layer.SIDE_STREETS),
    MINOR(Layer.SIDE_STREETS),
    TERTIARY(Layer.SIDE_STREETS),
    SECONDARY(Layer.MAIN_ROADS),
    PRIMARY(Layer.MAIN_ROADS),
    MOTORWAY(Layer.MAIN_ROADS),
}

/** A line, or an area with holes wound the other way; each part is x0,y0,x1,y1... in 0..1 view coordinates. */
class Shape(val kind: Kind, val parts: List<FloatArray>)

/** Supplies one vector tile holding at least the [STREET_LAYERS] it has, or null if unavailable. */
fun interface StreetSource {
    fun load(z: Int, x: Int, y: Int): ByteArray?
}

/** The layers of an OpenMapTiles tile that the map uses. */
val STREET_LAYERS = setOf("transportation", "water", "waterway", "landcover", "building")

/** The finest zoom there is, and the only one with every street. */
private const val STREET_ZOOM = 14

/** Buildings smaller than this part of the view are specks. */
private const val SMALLEST_BUILDING = 1f / 450

/** Shapes of the chosen [layers] inside the view, or null if the data could not be loaded. */
fun loadStreets(source: StreetSource, view: View, layers: Set<Layer>): List<Shape>? {
    val tiles = TileBlock.load(view, STREET_ZOOM, margin = 0, source::load) ?: return null
    val needed = Kind.entries.filter { it.layer in layers }.map(::sourceLayer).toSet()
    val span = view.span(STREET_ZOOM)
    val left = view.left(STREET_ZOOM)
    val top = view.top(STREET_ZOOM)
    return tiles.rows.flatMap { row ->
        tiles.columns.flatMap { column ->
            decodeTile(tiles[column, row]) { it in needed }.mapNotNull { (name, feature) ->
                val kind = kindOf(name, feature)?.takeIf { it.layer in layers } ?: return@mapNotNull null
                val parts = feature.parts.map { part ->
                    FloatArray(part.size) {
                        if (it % 2 == 0) (((column + part[it]) * TILE_SIZE - left) / span).toFloat()
                        else (((row + part[it]) * TILE_SIZE - top) / span).toFloat()
                    }
                }
                if (isWorthDrawing(kind, parts)) Shape(kind, parts) else null
            }
        }
    }
}

/** Whether any shape of [layer] comes inside the round face. */
fun List<Shape>.shows(layer: Layer): Boolean = any { shape ->
    shape.kind.layer == layer && shape.parts.any { p ->
        (p.indices step 2).any { hypot(p[it] - .5f, p[it + 1] - .5f) < .49f }
    }
}

private fun isWorthDrawing(kind: Kind, parts: List<FloatArray>): Boolean {
    var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
    for (p in parts) for (i in p.indices step 2) {
        minX = minOf(minX, p[i]); maxX = maxOf(maxX, p[i])
        minY = minOf(minY, p[i + 1]); maxY = maxOf(maxY, p[i + 1])
    }
    // A little beyond the edge still matters: lines have a width.
    if (maxX < -.02f || minX > 1.02f || maxY < -.02f || minY > 1.02f) return false
    return kind != Kind.BUILDING || maxOf(maxX - minX, maxY - minY) >= SMALLEST_BUILDING
}

private fun sourceLayer(kind: Kind) = when (kind) {
    Kind.PARK -> "landcover"
    Kind.BUILDING -> "building"
    Kind.WATER -> "water"
    Kind.STREAM -> "waterway"
    else -> "transportation"
}

private fun kindOf(layer: String, feature: TileFeature): Kind? {
    val type = feature.tags["class"]
    val tunnel = feature.tags["brunnel"] == "tunnel"
    val line = feature.type == TileFeature.LINE
    val area = feature.type == TileFeature.POLYGON
    return when (layer) {
        "transportation" -> if (!line) null else when (type) {
            "motorway", "trunk" -> Kind.MOTORWAY
            "primary" -> Kind.PRIMARY
            "secondary" -> Kind.SECONDARY
            "tertiary" -> Kind.TERTIARY
            "minor", "busway" -> Kind.MINOR
            "service", "track" -> Kind.SERVICE
            "path" -> Kind.PATH.takeIf { !tunnel }
            "rail" -> Kind.RAILWAY.takeIf { !tunnel }
            else -> null
        }
        "water" -> Kind.WATER.takeIf { area && !tunnel && type != "swimming_pool" }
        "waterway" -> Kind.STREAM.takeIf { line && !tunnel }
        "landcover" -> Kind.PARK.takeIf { area && (type == "grass" || type == "wood") }
        "building" -> Kind.BUILDING.takeIf { area }
        else -> null
    }
}
