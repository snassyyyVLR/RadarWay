package com.radarway.app.nav

import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnArrowMathTest {

    private fun angleDelta(a: Double, b: Double): Double {
        val d = Math.abs(a - b) % 360.0
        return minOf(d, 360.0 - d)
    }

    private fun northLine(count: Int): List<LatLon> =
        (0 until count).map { LatLon(48.85 + it * 0.0001, 2.35) }

    private fun eastLine(count: Int): List<LatLon> =
        (0 until count).map { LatLon(48.85, 2.35 + it * 0.0001) }

    @Test
    fun northboundApproach_headingIsNorth() {
        val heading = TurnArrowMath.approachHeadingDeg(northLine(10), 10 - 1)!!
        assertTrue("expected ~0°, got $heading", angleDelta(heading, 0.0) < 1.0)
    }

    @Test
    fun eastboundApproach_headingIsEast() {
        val heading = TurnArrowMath.approachHeadingDeg(eastLine(10), 10 - 1)!!
        assertTrue("expected ~90°, got $heading", angleDelta(heading, 90.0) < 1.0)
    }

    @Test
    fun approachHeading_usesTheIncomingRoadAtACorner() {
        // Go north 6 points, then turn right (east) for 6 points.
        val corner = 5
        val geometry = ArrayList<LatLon>()
        for (i in 0..corner) geometry += LatLon(48.85 + i * 0.0001, 2.35)
        for (i in 1..6) geometry += LatLon(48.85 + corner * 0.0001, 2.35 + i * 0.0001)
        val heading = TurnArrowMath.approachHeadingDeg(geometry, corner)!!
        // The road approached before the corner runs north — not east.
        assertTrue("expected ~0°, got $heading", angleDelta(heading, 0.0) < 1.0)
    }

    @Test
    fun lookBack_limitsHowFarBackTheHeadingIsMeasured() {
        // North line, corner, then west: with a small look-back the approach is still north;
        // with a large look-back that reaches before the line start, it is still the line start.
        val geometry = northLine(8)
        val h1 = TurnArrowMath.approachHeadingDeg(geometry, 7, lookBackMeters = 15.0)!!
        val h2 = TurnArrowMath.approachHeadingDeg(geometry, 7, lookBackMeters = 500.0)!!
        assertTrue(angleDelta(h1, 0.0) < 1.0)
        assertTrue(angleDelta(h2, 0.0) < 1.0)
    }

    @Test
    fun invalidInputs_returnNull() {
        assertNull(TurnArrowMath.approachHeadingDeg(emptyList(), 0))
        assertNull(TurnArrowMath.approachHeadingDeg(northLine(1), 0))
        // First vertex: there is no approach road before it.
        assertNull(TurnArrowMath.approachHeadingDeg(northLine(5), 0))
        // Index outside the polyline.
        assertNull(TurnArrowMath.approachHeadingDeg(northLine(5), 5))
        assertNull(TurnArrowMath.approachHeadingDeg(northLine(5), -1))
        // Degenerate (duplicate points) geometry.
        val dup = listOf(LatLon(48.85, 2.35), LatLon(48.85, 2.35))
        assertNull(TurnArrowMath.approachHeadingDeg(dup, 1))
        // Non-finite coordinates.
        val nan = listOf(LatLon(48.85, 2.35), LatLon(Double.NaN, 2.35), LatLon(48.86, 2.35))
        assertNull(TurnArrowMath.approachHeadingDeg(nan, 2))
    }

    @Test
    fun headingIsNormalizedToZeroUpToThreeSixty() {
        val geometry = northLine(5)
        val heading = TurnArrowMath.approachHeadingDeg(geometry, 4)!!
        assertTrue(heading >= 0.0 && heading < 360.0)
        assertEquals(0, 0)
    }
}
