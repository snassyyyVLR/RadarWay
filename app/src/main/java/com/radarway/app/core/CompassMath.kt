package com.radarway.app.core

import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Pure heading math for the phone compass. Kept free of Android imports so it can be unit-tested
 * on the JVM.
 *
 * Matrix convention (the one used by `SensorManager.getRotationMatrixFromVector`,
 * `SensorManager.getRotationMatrix`, `SensorManager.getOrientation` and
 * `SensorManager.remapCoordinateSystem`): a row-major 3x3 rotation matrix whose columns are the
 * device X, Y and Z axes expressed in the world frame, where world X points east, world Y points
 * north and world Z points up. A phone lying flat with its top pointing north gives the identity
 * matrix, and `getOrientation`'s azimuth is `atan2(R[1], R[4])`.
 */
object CompassMath {

    /** Horizontal vector lengths below this are treated as "no direction" (matrix entries are cosines). */
    private const val MIN_HORIZONTAL_NORM = 1e-6

    /**
     * Heading in degrees clockwise from true north, in [0, 360), for a 9-element row-major
     * device→world rotation matrix as returned by the platform sensor helpers.
     *
     * A handheld phone is rarely perfectly flat, so the pointing direction blends the two
     * device axes that can mean "forward":
     *  - device +Y (the top of the phone) when the phone is nearly flat, and
     *  - device −Z (the back of the phone, i.e. the rear camera) when the phone is held upright
     *    in front of the user with the screen facing them.
     * Each axis is weighted by the length of its horizontal projection, the two horizontal vectors
     * are summed, and the heading is `atan2(east, north)`. When flat this reduces to the familiar
     * `atan2(R[1], R[4])`; when upright `R[1]` and `R[4]` are both ~0 and only the −Z term
     * contributes.
     *
     * [declinationDeg] is the magnetic declination (east positive) added to the magnetic heading
     * to obtain true north; a non-finite value is treated as 0.
     *
     * @return the heading in [0, 360), or null when [rotation] has fewer than 9 elements, any of
     *   its first 9 values is NaN or infinite, or the combined horizontal vector is ~0 (for
     *   example an all-zero matrix).
     */
    fun headingFromRotationMatrix(rotation: FloatArray, declinationDeg: Double = 0.0): Double? {
        if (rotation.size < 9) return null
        for (i in 0 until 9) {
            if (!rotation[i].isFinite()) return null
        }

        // Row 0 is east and row 1 is north; column 1 is device +Y and column 2 is device Z.
        val yEast = rotation[1].toDouble()
        val zEast = rotation[2].toDouble()
        val yNorth = rotation[4].toDouble()
        val zNorth = rotation[5].toDouble()

        // Horizontal projection lengths: weights for "top of the phone" (+Y) and "back" (−Z).
        val yWeight = hypot(yEast, yNorth)
        val zWeight = hypot(zEast, zNorth)

        // The back of the phone is −Z, hence the minus signs on the Z contributions.
        val east = yEast * yWeight - zEast * zWeight
        val north = yNorth * yWeight - zNorth * zWeight
        if (hypot(east, north) < MIN_HORIZONTAL_NORM) return null

        val declination = if (declinationDeg.isFinite()) declinationDeg else 0.0
        return wrapDeg(Math.toDegrees(atan2(east, north)) + declination)
    }

    /**
     * Shortest-arc exponential smoothing of [current] towards [target], both in degrees.
     *
     * A null or non-finite [current] snaps to the normalized [target]. A non-finite [target]
     * keeps the normalized [current] (or 0.0 when both are unusable). [alpha] is clamped to
     * [0, 1] (a NaN alpha holds the current heading) and the step follows [Geo.angleDeltaDeg]
     * so smoothing across 0°/360° moves the short way round.
     */
    fun lowPass(current: Double?, target: Double, alpha: Double): Double {
        val validCurrent = if (current != null && current.isFinite()) current else null
        if (!target.isFinite()) return validCurrent?.let { wrapDeg(it) } ?: 0.0
        val normalizedTarget = wrapDeg(target)
        if (validCurrent == null) return normalizedTarget
        val k = if (alpha.isNaN()) 0.0 else alpha.coerceIn(0.0, 1.0)
        return wrapDeg(validCurrent + Geo.angleDeltaDeg(validCurrent, target) * k)
    }

    /** [Geo.normalizeDeg] with a 360.0 rounding result and −0.0 folded back to 0.0, keeping [0, 360). */
    private fun wrapDeg(deg: Double): Double {
        val normalized = Geo.normalizeDeg(deg)
        return if (normalized >= 360.0 || normalized == 0.0) 0.0 else normalized
    }
}
