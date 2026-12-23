package dev.contour.terrain

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WaterTest {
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

    /** A square from 1/4 to 3/4 of the tile, tagged class=[kind]. */
    private fun square(tag: Int) = block(2, packed(2, 0, tag) + number(3, 3) + packed(4,
        9, zz(1024), zz(1024), 26, zz(2048), zz(0), zz(0), zz(2048), zz(-2048), zz(0), 15))
    private fun text(s: String) = block(4, block(1, s.toByteArray()))
    private val layer = block(1, "water".toByteArray()) + square(0) + square(1) +
        block(3, "class".toByteArray()) + text("lake") + text("swimming_pool") + number(5, 4096)

    @Test fun `finds the water layer among others`() {
        val tile = block(3, block(1, "roads".toByteArray()) + number(15, 2)) + block(3, layer)
        assertContentEquals(layer, extractLayer(tile, "water"))
        assertEquals(0, extractLayer(tile, "missing").size)
    }

    @Test fun `decodes polygons and leaves out pools`() {
        val shapes = decodeWater(layer)
        assertEquals(1, shapes.size)
        assertContentEquals(floatArrayOf(.25f, .25f, .75f, .25f, .75f, .75f, .25f, .75f), shapes[0].rings.single())
    }

    @Test fun `places a lake where it is on the ground`() {
        // Centre of tile 8192/8192 at z14, with the view exactly one tile wide.
        val lon = 0.5 / 16384 * 360
        val lat = -lon
        val view = View(lat, lon, 256 * metresPerPixel(lat, 14))
        val shapes = assertNotNull(loadWater({ _, x, y -> if (x == 8192 && y == 8192) layer else ByteArray(0) }, view, 14))
        val ring = shapes.single().rings.single()
        listOf(.25f, .25f, .75f, .25f, .75f, .75f, .25f, .75f).forEachIndexed { i, v -> assertEquals(v, ring[i], 1e-3f) }
    }

    @Test fun `unavailable water is reported`() = assertNull(loadWater({ _, _, _ -> null }, View(0.0, 0.0, 1000.0), 14))
}
