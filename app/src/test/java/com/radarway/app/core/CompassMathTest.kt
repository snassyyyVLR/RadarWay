package com.radarway.app.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [CompassMath]. */
class CompassMathTest {

    // --- headingFromRotationMatrix: flat phone, top of the phone pointing at a cardinal --------

    @Test
    fun headingFromRotationMatrix_flatPhoneTopPointingNorth_returns0() {
        val r = rotationMatrix(
            xAxis = doubleArrayOf(1.0, 0.0, 0.0),
            yAxis = doubleArrayOf(0.0, 1.0, 0.0),
            zAxis = doubleArrayOf(0.0, 0.0, 1.0)
        )
        assertProperRotation(r)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), r, 0f)
        assertHeading(0.0, r)
    }

    @Test
    fun headingFromRotationMatrix_flatPhoneTopPointingEast_returns90() {
        // Top of the phone (+Y) points east, right side (+X) points south, screen (+Z) faces up.
        val r = rotationMatrix(
            xAxis = doubleArrayOf(0.0, -1.0, 0.0),
            yAxis = doubleArrayOf(1.0, 0.0, 0.0),
            zAxis = doubleArrayOf(0.0, 0.0, 1.0)
        )
        assertProperRotation(r)
        // Row-major, columns are the device axes: row 0 = (X_e, Y_e, Z_e), row 1 = (X_n, Y_n, Z_n).
        assertArrayEquals(floatArrayOf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f), r, 0f)
        // Matches SensorManager.getOrientation's azimuth = atan2(R[1], R[4]) when flat.
        assertEquals(90.0, Math.toDegrees(atan2(r[1].toDouble(), r[4].toDouble())), 1e-4)
        assertHeading(90.0, r)
    }

    @Test
    fun headingFromRotationMatrix_flatPhoneTopPointingSouth_returns180() {
        // Top of the phone (+Y) points south, right side (+X) points west, screen (+Z) faces up.
        val r = rotationMatrix(
            xAxis = doubleArrayOf(-1.0, 0.0, 0.0),
            yAxis = doubleArrayOf(0.0, -1.0, 0.0),
            zAxis = doubleArrayOf(0.0, 0.0, 1.0)
        )
        assertProperRotation(r)
        assertHeading(180.0, r)
    }

    @Test
    fun headingFromRotationMatrix_flatPhoneTopPointingWest_returns270() {
        // Top of the phone (+Y) points west, right side (+X) points north, screen (+Z) faces up.
        val r = rotationMatrix(
            xAxis = doubleArrayOf(0.0, 1.0, 0.0),
            yAxis = doubleArrayOf(-1.0, 0.0, 0.0),
            zAxis = doubleArrayOf(0.0, 0.0, 1.0)
        )
        assertProperRotation(r)
        assertArrayEquals(floatArrayOf(0f, -1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f), r, 0f)
        assertHeading(270.0, r)
    }

    // --- headingFromRotationMatrix: upright phone, back camera pointing at a cardinal -----------

    @Test
    fun headingFromRotationMatrix_uprightBackCameraPointingNorth_returns0() {
        // Screen faces the user, phone vertical: device +Y (top) points up, device +Z points
        // south, so the back of the phone (−Z, the rear camera) points north.
        val r = rotationMatrix(
            xAxis = doubleArrayOf(1.0, 0.0, 0.0),
            yAxis = doubleArrayOf(0.0, 0.0, 1.0),
            zAxis = doubleArrayOf(0.0, -1.0, 0.0)
        )
        assertProperRotation(r)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f), r, 0f)
        // getOrientation-style atan2(R[1], R[4]) is atan2(0, 0) here: it carries no direction.
        assertEquals(0f, r[1], 0f)
        assertEquals(0f, r[4], 0f)
        assertHeading(0.0, r)
    }

    @Test
    fun headingFromRotationMatrix_uprightBackCameraPointingEast_returns90() {
        // Back camera (−Z) points east, top of the phone (+Y) points up.
        val r = rotationMatrix(
            xAxis = doubleArrayOf(0.0, -1.0, 0.0),
            yAxis = doubleArrayOf(0.0, 0.0, 1.0),
            zAxis = doubleArrayOf(-1.0, 0.0, 0.0)
        )
        assertProperRotation(r)
        assertArrayEquals(floatArrayOf(0f, 0f, -1f, -1f, 0f, 0f, 0f, 1f, 0f), r, 0f)
        // atan2(R[1], R[4]) alone reads atan2(0, 0) = 0 here, so the −Z term is what gives 90°.
        assertEquals(0.0, Math.toDegrees(atan2(r[1].toDouble(), r[4].toDouble())), 1e-9)
        assertHeading(90.0, r)
    }

    @Test
    fun headingFromRotationMatrix_uprightBackCameraPointingSouth_returns180() {
        // Back camera (−Z) points south, top of the phone (+Y) points up.
        val r = rotationMatrix(
            xAxis = doubleArrayOf(-1.0, 0.0, 0.0),
            yAxis = doubleArrayOf(0.0, 0.0, 1.0),
            zAxis = doubleArrayOf(0.0, 1.0, 0.0)
        )
        assertProperRotation(r)
        assertHeading(180.0, r)
    }

    // --- headingFromRotationMatrix: blended tilt, declination, degenerate inputs ----------------

    @Test
    fun headingFromRotationMatrix_tiltedHalfwayBack_keepsBackCameraHeading() {
        // Tilted 45° back from flat while facing east: +Y has east+up components, −Z has east
        // components too. Weighting each axis by its horizontal projection keeps the heading at 90°.
        val half = Math.toRadians(45.0)
        val c = cos(half)
        val s = sin(half)
        val r = rotationMatrix(
            xAxis = doubleArrayOf(0.0, -1.0, 0.0),
            yAxis = doubleArrayOf(c, 0.0, s),
            zAxis = doubleArrayOf(-s, 0.0, c)
        )
        assertProperRotation(r)
        assertHeading(90.0, r)
    }

    @Test
    fun headingFromRotationMatrix_declinationEastPositive_addsToHeadingModulo360() {
        val north = rotationMatrix(
            doubleArrayOf(1.0, 0.0, 0.0),
            doubleArrayOf(0.0, 1.0, 0.0),
            doubleArrayOf(0.0, 0.0, 1.0)
        )
        assertHeading(2.0, north, 2.0)
        assertHeading(358.0, north, -2.0)

        val west = rotationMatrix(
            doubleArrayOf(0.0, 1.0, 0.0),
            doubleArrayOf(-1.0, 0.0, 0.0),
            doubleArrayOf(0.0, 0.0, 1.0)
        )
        assertHeading(272.0, west, 2.0)
    }

    @Test
    fun headingFromRotationMatrix_declinationWrap_throughNorth() {
        val oneDeg = Math.toRadians(1.0)
        val c = cos(oneDeg)
        val s = sin(oneDeg)
        // Flat phone turned 1° west of north: heading ≈ 359°.
        val r = rotationMatrix(
            xAxis = doubleArrayOf(c, s, 0.0),
            yAxis = doubleArrayOf(-s, c, 0.0),
            zAxis = doubleArrayOf(0.0, 0.0, 1.0)
        )
        assertProperRotation(r)
        assertHeading(359.0, r)
        // 359° + 2° = 361° → 1°.
        assertHeading(1.0, r, 2.0)
    }

    @Test
    fun headingFromRotationMatrix_nonFiniteDeclination_isIgnored() {
        val north = rotationMatrix(
            doubleArrayOf(1.0, 0.0, 0.0),
            doubleArrayOf(0.0, 1.0, 0.0),
            doubleArrayOf(0.0, 0.0, 1.0)
        )
        assertHeading(0.0, north, Double.NaN)
        assertHeading(0.0, north, Double.POSITIVE_INFINITY)
    }

    @Test
    fun headingFromRotationMatrix_arrayShorterThanNine_returnsNull() {
        assertNull(CompassMath.headingFromRotationMatrix(FloatArray(0)))
        assertNull(CompassMath.headingFromRotationMatrix(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f)))
    }

    @Test
    fun headingFromRotationMatrix_nonFiniteValues_returnsNull() {
        val nan = identityMatrix().also { it[0] = Float.NaN }
        assertNull(CompassMath.headingFromRotationMatrix(nan))
        val positiveInfinity = identityMatrix().also { it[4] = Float.POSITIVE_INFINITY }
        assertNull(CompassMath.headingFromRotationMatrix(positiveInfinity))
        val negativeInfinity = identityMatrix().also { it[8] = Float.NEGATIVE_INFINITY }
        assertNull(CompassMath.headingFromRotationMatrix(negativeInfinity))
    }

    @Test
    fun headingFromRotationMatrix_zeroMatrixOrNoHorizontalProjection_returnsNull() {
        assertNull(CompassMath.headingFromRotationMatrix(FloatArray(9)))
        // Neither device +Y nor device Z has a horizontal component: no direction to report.
        val noHorizontal = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f)
        assertNull(CompassMath.headingFromRotationMatrix(noHorizontal))
    }

    @Test
    fun headingFromRotationMatrix_extraElementsBeyondNine_areIgnored() {
        val r = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, Float.NaN, 42f, -7f)
        assertEquals(0.0, CompassMath.headingFromRotationMatrix(r)!!, 1e-9)
    }

    // --- lowPass --------------------------------------------------------------------------------

    @Test
    fun lowPass_nullCurrent_returnsNormalizedTarget() {
        assertEquals(10.0, CompassMath.lowPass(null, 370.0, 0.25), 1e-9)
        assertEquals(350.0, CompassMath.lowPass(null, -10.0, 0.25), 1e-9)
        assertEquals(0.0, CompassMath.lowPass(null, 360.0, 0.25), 1e-9)
    }

    @Test
    fun lowPass_movesAlongTheShortestArcAcrossNorth() {
        // 350° → 10° is +20°, not −340°.
        assertEquals(355.0, CompassMath.lowPass(350.0, 10.0, 0.25), 1e-9)
        assertEquals(0.0, CompassMath.lowPass(350.0, 10.0, 0.5), 1e-9)
        assertEquals(5.0, CompassMath.lowPass(10.0, 350.0, 0.25), 1e-9)
        assertEquals(10.0, CompassMath.lowPass(350.0, 10.0, 1.0), 1e-9)
        // 170° → −170° (= 190°) crosses south the short way.
        assertEquals(180.0, CompassMath.lowPass(170.0, -170.0, 0.5), 1e-9)
    }

    @Test
    fun lowPass_normalizesAnOutOfRangeCurrent() {
        // 370° is 10°; a half-way step towards 20° lands on 15°.
        assertEquals(15.0, CompassMath.lowPass(370.0, 20.0, 0.5), 1e-9)
    }

    @Test
    fun lowPass_alphaIsClampedToZeroOneRange() {
        assertEquals(350.0, CompassMath.lowPass(350.0, 10.0, 0.0), 1e-9)
        assertEquals(350.0, CompassMath.lowPass(350.0, 10.0, -1.0), 1e-9)
        assertEquals(10.0, CompassMath.lowPass(350.0, 10.0, 2.0), 1e-9)
        assertEquals(350.0, CompassMath.lowPass(350.0, 10.0, Double.NaN), 1e-9)
    }

    @Test
    fun lowPass_nonFiniteInputs_areSanitized() {
        assertEquals(45.0, CompassMath.lowPass(Double.NaN, 45.0, 0.25), 1e-9)
        assertEquals(45.0, CompassMath.lowPass(Double.POSITIVE_INFINITY, 45.0, 0.25), 1e-9)
        assertEquals(10.0, CompassMath.lowPass(370.0, Double.NaN, 0.25), 1e-9)
        assertEquals(180.0, CompassMath.lowPass(180.0, Double.NEGATIVE_INFINITY, 0.25), 1e-9)
        assertEquals(0.0, CompassMath.lowPass(null, Double.NaN, 0.25), 1e-9)
        assertEquals(0.0, CompassMath.lowPass(Double.NaN, Double.NaN, 0.25), 1e-9)
    }

    // --- helpers --------------------------------------------------------------------------------

    /**
     * Builds the row-major 3x3 rotation matrix Android returns from
     * `getRotationMatrixFromVector` / `getRotationMatrix`: the columns are the device X, Y and Z
     * axes expressed in world coordinates (X = east, Y = north, Z = up).
     */
    private fun rotationMatrix(xAxis: DoubleArray, yAxis: DoubleArray, zAxis: DoubleArray): FloatArray {
        require(xAxis.size == 3 && yAxis.size == 3 && zAxis.size == 3)
        return floatArrayOf(
            xAxis[0].toFloat(), yAxis[0].toFloat(), zAxis[0].toFloat(),
            xAxis[1].toFloat(), yAxis[1].toFloat(), zAxis[1].toFloat(),
            xAxis[2].toFloat(), yAxis[2].toFloat(), zAxis[2].toFloat()
        )
    }

    private fun identityMatrix(): FloatArray = rotationMatrix(
        xAxis = doubleArrayOf(1.0, 0.0, 0.0),
        yAxis = doubleArrayOf(0.0, 1.0, 0.0),
        zAxis = doubleArrayOf(0.0, 0.0, 1.0)
    )

    /** Asserts [r] is a proper rotation: orthonormal columns and determinant +1. */
    private fun assertProperRotation(r: FloatArray) {
        assertEquals(9, r.size)
        for (i in 0 until 3) {
            for (j in 0 until 3) {
                val dot = r[i] * r[j] + r[3 + i] * r[3 + j] + r[6 + i] * r[6 + j]
                val expected = if (i == j) 1.0 else 0.0
                assertEquals("column $i · column $j", expected, dot.toDouble(), 1e-4)
            }
        }
        val det =
            r[0] * (r[4] * r[8] - r[5] * r[7]) -
                r[1] * (r[3] * r[8] - r[5] * r[6]) +
                r[2] * (r[3] * r[7] - r[4] * r[6])
        assertEquals("determinant must be +1", 1.0, det.toDouble(), 1e-4)
    }

    private fun assertHeading(expectedDeg: Double, matrix: FloatArray, declinationDeg: Double = 0.0) {
        val actual = CompassMath.headingFromRotationMatrix(matrix, declinationDeg)
        assertNotNull("expected a heading", actual)
        val heading = actual!!
        assertTrue("heading $heading must be in [0, 360)", heading >= 0.0 && heading < 360.0)
        val error = abs(Geo.angleDeltaDeg(heading, expectedDeg))
        assertTrue("expected $expectedDeg° but was $heading°", error < 1e-3)
    }
}
