package dev.contour.terrain

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContourTest {
    private fun grid(n: Int, f: (Int, Int) -> Float) = HeightGrid(n, FloatArray(n * n) { f(it % n, it / n) })
    private val dry = WaterSource { _, _, _ -> ByteArray(0) }
    private fun encode(metres: Float): Int {
        val v = ((metres + 32768f) * 256f).toInt()
        return v and 0xffffff
    }

    @Test fun `terrarium decoding`() {
        assertEquals(0f, decodeTerrarium(0x800000))
        assertEquals(8848.5f, decodeTerrarium(encode(8848.5f)))
        assertEquals(-86f, decodeTerrarium(encode(-86f)))
    }

    @Test fun `mercator matches known tile`() {
        assertEquals(128.0 * 4096, mercatorX(0.0, 12), 1e-6)
        assertEquals(128.0 * 4096, mercatorY(0.0, 12), 1e-6)
        // OSM's documented example: Tokyo 35.6590699, 139.7006793 at z18 is tile 232798/103246
        assertEquals(232798, (mercatorX(139.7006793, 18) / 256).toInt())
        assertEquals(103246, (mercatorY(35.6590699, 18) / 256).toInt())
    }

    @Test fun `cone gives one closed circle per 10 m at the right radius`() {
        val lines = traceContours(grid(101) { x, y -> 55f - hypot(x - 50f, y - 50f) }, 10)
        assertEquals(listOf(10, 20, 30, 40, 50), lines.map { it.elevation })
        for (line in lines) {
            val p = line.points
            assertEquals(p[0], p[p.size - 2]); assertEquals(p[1], p[p.size - 1])
            for (i in p.indices step 2) {
                val r = hypot(p[i] * 100 - 50, p[i + 1] * 100 - 50)
                assertTrue(abs(r - (55 - line.elevation)) < 0.15f, "radius $r at ${line.elevation}")
            }
        }
    }

    @Test fun `slope gives one unbroken line per level`() {
        val lines = traceContours(grid(50) { x, _ -> x + 0.5f }, 10)
        assertEquals(listOf(10, 20, 30, 40), lines.map { it.elevation })
        lines.forEach { assertEquals(50 * 2, it.points.size) }
    }

    @Test fun `saddles and values exactly on a level stay finite`() {
        val lines = traceContours(grid(40) { x, y -> if ((x / 2 + y / 2) % 2 == 0) 20f else 10f }, 10)
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.all { l -> l.points.all { it in 0f..1f } })
    }

    @Test fun `flat land and sea floor give no lines`() {
        assertTrue(traceContours(grid(20) { _, _ -> 3f }, 10).isEmpty())
        assertTrue(traceContours(grid(20) { x, _ -> -5f * x }, 10).isEmpty())
    }

    // Ramp rising eastward by a fixed grade, whatever zoom is asked for.
    fun ramp(grade: Double) = TileSource { z, x, _ ->
        IntArray(TILE_SIZE * TILE_SIZE) {
            val px = (x - (1 shl z) / 2) * TILE_SIZE + it % TILE_SIZE
            encode((2000 + px * metresPerPixel(0.0, z) * grade).toFloat())
        }
    }

    @Test fun `steep land zooms in and flat land zooms out`() {
        assertEquals(12_000.0, assertNotNull(ContourMapper.build(ramp(0.01), dry, 0.0, 0.01)).view.spanMetres)
        assertEquals(1_200.0, assertNotNull(ContourMapper.build(ramp(0.4), dry, 0.0, 0.01)).view.spanMetres)
    }

    @Test fun `lines are 5 m apart, or more where that would fill in`() {
        fun steps(grade: Double) = assertNotNull(ContourMapper.build(ramp(grade), dry, 0.0, 0.01)).lines
            .map { it.elevation }.distinct().sorted().zipWithNext { a, b -> b - a }.toSet()
        assertEquals(setOf(5), steps(0.01))
        assertEquals(setOf(5), steps(0.3))
        assertEquals(setOf(10), steps(0.5))
        assertEquals(setOf(20), steps(0.8))
    }

    @Test fun `the gap worked out from steepness matches the lines drawn`() {
        val hills = grid(181) { x, y -> 300f + 80 * kotlin.math.sin(x / 9f) * kotlin.math.cos(y / 13f) + x / 2f }
        val drawn = traceContours(hills, 5).sumOf { l ->
            (2 until l.points.size step 2).sumOf { hypot(l.points[it] - l.points[it - 2], l.points[it + 1] - l.points[it - 1]).toDouble() }
        }
        assertEquals(1 / drawn, lineGap(hills, 5), 0.03 / drawn)
        assertEquals(Double.POSITIVE_INFINITY, lineGap(grid(20) { x, _ -> -5f * x }, 5))
    }

    @Test fun `zooming out shows more ground with lines further apart in height`() {
        fun map(zoom: Zoom, units: Units = Units.METRES) =
            assertNotNull(ContourMapper.build(ramp(0.05), dry, 0.0, 0.01, zoom, units))
        val normal = map(Zoom.NORMAL); val wide = map(Zoom.WIDE); val close = map(Zoom.CLOSE)
        assertEquals(normal.view.spanMetres * 4, wide.view.spanMetres)
        assertEquals(normal.view.spanMetres * 0.4, close.view.spanMetres, 1e-6)
        assertEquals(5, normal.interval)
        assertTrue(wide.interval > normal.interval)
        assertEquals(5, close.interval)
        assertEquals(setOf(normal.altitude), setOf(wide.altitude, close.altitude))
        for (m in listOf(normal, wide, close)) assertTrue(m.lines.all { it.elevation % m.interval == 0 })
    }

    @Test fun `heights and lines come in feet when asked`() {
        val metres = assertNotNull(ContourMapper.build(ramp(0.05), dry, 0.0, 0.01))
        val feet = assertNotNull(ContourMapper.build(ramp(0.05), dry, 0.0, 0.01, units = Units.FEET))
        assertEquals(metres.altitude * 3.28084, feet.altitude.toDouble(), 2.0)
        assertEquals(20, feet.interval)
        assertTrue(feet.lines.all { it.elevation % 20 == 0 })
    }

    @Test fun `relative height runs from lowest to highest line`() {
        fun map(vararg levels: Int) = ContourMap(View(0.0, 0.0, 1000.0), levels.map { ContourLine(it, FloatArray(4)) }, 10, 730, null)
        val hills = map(730, 780, 830)
        assertEquals(listOf(0f, .5f, 1f), listOf(730, 780, 830).map(hills::relativeHeight))
        assertEquals(1f, map(10).relativeHeight(10))
    }

    @Test fun `missing tile gives no map`() = assertNull(ContourMapper.build({ _, _, _ -> null }, dry, 0.0, 0.0))
}
