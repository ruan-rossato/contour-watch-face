package dev.contour.terrain

import kotlin.math.IEEErem
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeadingTest {
    /** A watch whose wearer faces [heading], with the top edge raised by [tilt] towards their eyes. */
    private fun watch(heading: Double, tilt: Double): FloatArray {
        val (h, t) = Math.toRadians(heading) to Math.toRadians(tilt)
        val x = doubleArrayOf(cos(h), -sin(h), 0.0)
        val y = doubleArrayOf(sin(h) * cos(t), cos(h) * cos(t), sin(t))
        val z = doubleArrayOf(-sin(h) * sin(t), -cos(h) * sin(t), cos(t))
        return FloatArray(9) { listOf(x, y, z)[it % 3][it / 3].toFloat() }
    }

    @Test
    fun `heading is the wearer's direction at every usual tilt`() {
        for (heading in 0 until 360 step 15) for (tilt in -30..90 step 10) {
            val found = headingDegrees(watch(heading.toDouble(), tilt.toDouble()))
            assertTrue(abs((found - heading).IEEErem(360.0)) < 0.01, "heading $heading tilt $tilt gave $found")
        }
    }

    @Test
    fun `turning past north takes the short way`() {
        assertEquals(370.0, nearestTurn(350.0, 10.0), 1e-9)
        assertEquals(-10.0, nearestTurn(10.0, 350.0), 1e-9)
        assertEquals(725.0, nearestTurn(715.0, 5.0), 1e-9)
    }
}
