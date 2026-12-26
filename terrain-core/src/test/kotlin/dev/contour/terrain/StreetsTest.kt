package dev.contour.terrain

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreetsTest {
    private fun varint(n: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var v = n
        while (v ushr 7 != 0) { out.write(v and 0x7f or 0x80); v = v ushr 7 }
        out.write(v)
        return out.toByteArray()
    }
    private fun number(field: Int, n: Int) = varint(field shl 3) + varint(n)
    private fun block(field: Int, body: ByteArray) = varint(field shl 3 or 2) + varint(body.size) + body
    private fun packed(field: Int, vararg n: Int) = block(field, n.fold(ByteArray(0)) { a, v -> a + varint(v) })
    private fun zz(n: Int) = (n shl 1) xor (n shr 31)

    /** A square of [size] units with its corner at 1/4 of the tile. */
    private fun square(vararg tags: Int, size: Int = 2048) = block(2, packed(2, *tags) + number(3, 3) + packed(4,
        9, zz(1024), zz(1024), 26, zz(size), zz(0), zz(0), zz(size), zz(-size), zz(0), 15))

    /** Two separate lines in one feature, both across the middle of the tile. */
    private fun lines(vararg tags: Int) = block(2, packed(2, *tags) + number(3, 2) + packed(4,
        9, zz(0), zz(2048), 10, zz(4096), zz(0), 9, zz(-2048), zz(-2048), 10, zz(0), zz(4096)))
    private fun key(s: String) = block(3, s.toByteArray())
    private fun value(s: String) = block(4, block(1, s.toByteArray()))
    private fun layer(name: String, vararg parts: ByteArray) =
        block(3, block(1, name.toByteArray()) + parts.fold(ByteArray(0)) { a, b -> a + b } + number(5, 4096))

    private val roads = layer("transportation", lines(0, 0), lines(0, 1), lines(0, 2), lines(0, 2, 1, 3), square(0, 0),
        key("class"), key("brunnel"), value("motorway"), value("minor"), value("rail"), value("tunnel"))
    private val water = layer("water", square(0, 0), square(0, 1), key("class"), value("lake"), value("swimming_pool"))
    private val buildings = layer("building", square(), square(size = 2))
    private val names = layer("place", key("name"), value("Somewhere"))
    private val tile = roads + names + water + buildings

    // Centre of tile 8192/8192 at z14, with the view exactly one tile wide.
    private val lon = 0.5 / 16384 * 360
    private val view = View(-lon, lon, 256 * metresPerPixel(-lon, 14))
    private val source = StreetSource { _, x, y -> if (x == 8192 && y == 8192) tile else ByteArray(0) }
    private fun load(vararg layers: Layer) = assertNotNull(loadStreets(source, view, layers.toSet()))

    @Test fun `stores only the layers asked for`() {
        assertEquals((roads + water).toList(), extractLayers(tile, setOf("transportation", "water")).toList())
        assertEquals(0, extractLayers(tile, setOf("missing")).size)
        assertEquals((roads + water + buildings).toList(), extractLayers(tile, STREET_LAYERS).toList())
    }

    @Test fun `gives only the chosen layers`() {
        assertEquals(listOf(Kind.MOTORWAY), load(Layer.MAIN_ROADS).map { it.kind })
        assertEquals(listOf(Kind.MINOR), load(Layer.SIDE_STREETS).map { it.kind })
        assertEquals(setOf(Kind.MOTORWAY, Kind.WATER), load(Layer.MAIN_ROADS, Layer.WATER).map { it.kind }.toSet())
        assertTrue(load().isEmpty())
    }

    @Test fun `leaves out pools, tunnels and specks`() {
        assertEquals(1, load(Layer.WATER).size)
        assertEquals(1, load(Layer.RAILWAYS).size)
        assertEquals(1, load(Layer.BUILDINGS).size)
    }

    @Test fun `places a lake where it is on the ground`() {
        val ring = load(Layer.WATER).single().parts.single()
        listOf(.25f, .25f, .75f, .25f, .75f, .75f, .25f, .75f).forEachIndexed { i, v -> assertEquals(v, ring[i], 1e-3f) }
    }

    @Test fun `keeps separate lines of one road apart`() {
        val parts = load(Layer.MAIN_ROADS).single().parts
        assertEquals(2, parts.size)
        listOf(0f, .5f, 1f, .5f).forEachIndexed { i, v -> assertEquals(v, parts[0][i], 1e-3f) }
        listOf(.5f, 0f, .5f, 1f).forEachIndexed { i, v -> assertEquals(v, parts[1][i], 1e-3f) }
    }

    @Test fun `knows what comes inside the round face`() {
        val lake = load(Layer.WATER)
        assertTrue(lake.shows(Layer.WATER))
        assertFalse(lake.shows(Layer.MAIN_ROADS))
        assertFalse(listOf(Shape(Kind.WATER, listOf(floatArrayOf(.01f, .01f, .05f, .01f)))).shows(Layer.WATER))
    }

    @Test fun `unavailable data is reported`() = assertNull(loadStreets({ _, _, _ -> null }, view, Layer.entries.toSet()))
}
