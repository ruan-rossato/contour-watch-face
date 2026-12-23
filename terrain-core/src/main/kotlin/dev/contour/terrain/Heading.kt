package dev.contour.terrain

import kotlin.math.IEEErem
import kotlin.math.atan2

/**
 * Compass direction the wearer faces, in degrees clockwise from north, from Android's 3x3 rotation matrix
 * (its columns are the watch's axes in east/north/up terms).
 *
 * Uses the "12 o'clock" axis plus the axis into the screen: the first is right for a watch held flat,
 * the second for one held upright, and at the usual angles in between both point away from the wearer.
 */
fun headingDegrees(rotation: FloatArray): Double =
    Math.toDegrees(atan2((rotation[1] - rotation[2]).toDouble(), (rotation[4] - rotation[5]).toDouble()))

/** The angle equal to [target] that is nearest to [from], so that turning past north doesn't spin the long way round. */
fun nearestTurn(from: Double, target: Double): Double = from + (target - from).IEEErem(360.0)
