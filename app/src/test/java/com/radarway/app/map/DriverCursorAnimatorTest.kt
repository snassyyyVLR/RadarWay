package com.radarway.app.map

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [DriverCursorAnimator]. */
class DriverCursorAnimatorTest {

    // --- basic positioning ---------------------------------------------------------------------

    @Test
    fun firstFixPositionsInstantly() {
        val a = DriverCursorAnimator()
        assertFalse(a.hasPosition)
        val before = a.sample(1_234L)
        assertFalse(before.hasPosition)
        assertFalse(before.isMoving)
        assertNull(before.headingDeg)
        assertNull(a.currentTarget)
        assertNull(a.currentHeading)

        val p = north(12.0)
        a.onFix(p, 45.0, 5_000L)

        assertTrue(a.hasPosition)
        val s = a.sample(5_000L)
        assertTrue(s.hasPosition)
        assertEquals(0.0, Geo.distanceMeters(p, s.latLon), 1e-9)
        assertEquals(45.0, s.headingDeg!!, 1e-9)
        assertFalse(s.isMoving)
        assertEquals(p, a.currentTarget)
        assertEquals(45.0, a.currentHeading!!, 1e-9)
        // Nothing to extrapolate from with a single fix: the cursor stays put.
        assertEquals(0.0, Geo.distanceMeters(p, a.positionAt(9_000L)), 1e-9)
    }

    @Test
    fun constructorInitialPositionAndHeading() {
        val p = north(5.0)
        val a = DriverCursorAnimator(initial = p, initialHeading = 90.0)
        assertTrue(a.hasPosition)
        val s = a.sample(0L)
        assertEquals(0.0, Geo.distanceMeters(p, s.latLon), 1e-9)
        assertEquals(90.0, s.headingDeg!!, 1e-9)
        assertFalse(s.isMoving)
    }

    // --- continuous constant-velocity motion ---------------------------------------------------

    @Test
    fun cursorMovesContinuouslyAcrossFixBoundary() {
        // 1 Hz fixes at 15 m/s: 0 m, 15 m, 30 m north.
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 0.0, 0L)
        a.onFix(north(15.0), 0.0, 1_000L)

        var prev = a.positionAt(1_000L)
        val steps = mutableListOf<Double>()
        for (t in 1_050L..2_400L step 50L) {
            if (t == 2_000L) a.onFix(north(30.0), 0.0, 2_000L)
            val pos = a.positionAt(t)
            val step = Geo.distanceMeters(prev, pos)
            steps.add(step)
            assertTrue(
                "cursor must advance northwards at t=$t",
                Geo.distanceMeters(base, pos) > Geo.distanceMeters(base, prev)
            )
            prev = pos
        }

        val minStep = steps.minOrNull()!!
        val maxStep = steps.maxOrNull()!!
        assertTrue("min step $minStep must not collapse compared to max step $maxStep", minStep > 0.5 * maxStep)
        assertTrue("every 50 ms step must be visible (min=$minStep)", minStep > 0.5)

        // Steps are indexed from t=1050 (index 0 = 1000->1050). The fix at t=2000 spans the step
        // 1950->2000 (index 19); the next step 2000->2050 is index 20.
        val beforeBoundary = steps[18] // 1900 -> 1950
        val boundaryStep = steps[19] // 1950 -> 2000 (fix applied at 2000)
        val afterBoundary = steps[20] // 2000 -> 2050
        val steadyStep = steps[0] // 1000 -> 1050
        assertTrue("step into the fix boundary must not dwell (was $boundaryStep)", boundaryStep > 0.8 * steadyStep)
        assertTrue("step out of the fix boundary must not dwell (was $afterBoundary)", afterBoundary > 0.5 * steadyStep)
        assertTrue("step before the fix boundary must not dwell (was $beforeBoundary)", beforeBoundary > 0.8 * steadyStep)
        assertTrue("no acceleration spike at the fix boundary", maxStep < 1.5 * minStep)
    }

    @Test
    fun newFixStartsFromExactInterpolatedPosition() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 0.0, 0L)
        a.onFix(north(15.0), 0.0, 1_000L)

        // Just before the next fix arrives the cursor has extrapolated slightly past 15 m.
        val before = a.positionAt(2_000L)
        assertTrue(distFromBase(before) > 15.0)
        assertTrue(distFromBase(before) < 17.0)

        a.onFix(north(30.0), 0.0, 2_000L)
        val after = a.positionAt(2_000L)
        assertEquals("fix must start from the current interpolated position", 0.0, Geo.distanceMeters(before, after), 1e-6)
        // ...and the cursor then glides linearly toward 30 m without jumping.
        val shortlyAfter = a.positionAt(2_050L)
        assertTrue(distFromBase(shortlyAfter) > distFromBase(after))
        assertTrue(distFromBase(shortlyAfter) < distFromBase(after) + 1.5)
        assertEquals(30.0, distFromBase(a.positionAt(2_900L)), 0.01)
    }

    // --- dead-reckoning extrapolation ----------------------------------------------------------

    @Test
    fun extrapolationContinuesPastSegmentEndThenStopsAtCap() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 0.0, 0L)
        // Reported speed 15 m/s; cadence 1000 ms -> 900 ms segment ending at t=1900 at 15 m.
        a.onFix(north(15.0), 0.0, 15.0, 1_000L)

        assertEquals(15.0, distFromBase(a.positionAt(1_900L)), 0.01)
        assertTrue("segment must be moving", a.isMovingAt(1_850L))
        assertTrue("extrapolation must be moving at segment end", a.isMovingAt(1_900L))
        assertTrue("extrapolation must keep moving after segment end", a.isMovingAt(2_900L))

        // 1.0 s past the segment end at 15 m/s -> +15 m.
        assertEquals(30.0, distFromBase(a.positionAt(2_900L)), 0.01)

        // Full dead-reckoning window from the 15 m target: 1.7 s full speed + 0.4 s linear taper
        // = 2.1 s of travel -> 15 + 15 * 2.1 = 46.5 m.
        val capped = 15.0 + 15.0 * 2.1
        val nearEnd = distFromBase(a.positionAt(4_399L))
        val atEnd = distFromBase(a.positionAt(4_400L))
        val longAfter = distFromBase(a.positionAt(6_000L))
        assertTrue("cursor must still be moving just before the cap", a.isMovingAt(4_399L))
        assertTrue("cursor must have advanced between 2900 and 4399", nearEnd > 30.0)
        assertEquals(capped, atEnd, 0.05)
        assertEquals("extrapolation must stop at the cap", capped, longAfter, 0.05)
        assertFalse("not moving at the cap", a.isMovingAt(4_400L))
        assertFalse("not moving after the cap", a.isMovingAt(6_000L))
    }

    @Test
    fun extrapolationNeverExceedsSaneDistance() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 0.0, 0L)
        // Maximum plausible speed (45 m/s) reported on the second fix.
        a.onFix(north(30.0), 0.0, 45.0, 1_000L)

        val bound = 30.0 + 45.0 * 2.1 + 0.05 // target + max speed * (straight + taper area)
        var prevDist = 0.0
        for (t in 1_000L..12_000L step 100L) {
            val d = distFromBase(a.positionAt(t))
            assertTrue("distance $d at t=$t must stay bounded by $bound", d <= bound)
            assertTrue("distance must not go backwards at t=$t ($d < $prevDist)", d >= prevDist - 1e-6)
            prevDist = d
        }
        assertEquals(bound - 0.05, prevDist, 0.1)
    }

    @Test
    fun implausibleReportedSpeedIsIgnoredForExtrapolation() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 0.0, 0L)
        // 200 m/s is implausible (above MAX_PLAUSIBLE_SPEED_MPS = 45): fall back to the implied
        // segment speed 30 m / 0.9 s = 33.33 m/s instead of flinging the cursor ~420 m ahead.
        a.onFix(north(30.0), 0.0, 200.0, 1_000L)

        val expected = 30.0 + (30.0 / 0.9) * 2.1
        val d = distFromBase(a.positionAt(5_000L))
        assertEquals(expected, d, 0.2)
        assertTrue("must stay well below what 200 m/s would produce", d < 30.0 + 200.0 * 2.1)
    }

    @Test
    fun reportedSpeedDrivesExtrapolation() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 0.0, 0L)
        // Position implies 16.67 m/s over the 900 ms segment, but the reported speed is 10 m/s.
        a.onFix(north(15.0), 0.0, 10.0, 1_000L)

        assertEquals(15.0, distFromBase(a.positionAt(1_900L)), 0.01)
        // 0.5 s of extrapolation at the reported 10 m/s -> 5 m past the target.
        assertEquals(20.0, distFromBase(a.positionAt(2_400L)), 0.01)
    }

    @Test
    fun impliedSpeedAboveFiftyCapsDurationAtMax() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 0.0, 0L)
        // 50 m in 500 ms is 100 m/s implied (> 50): animate, but cap duration at maxDurationMs (900).
        a.onFix(north(50.0), 0.0, 500L)

        // Halfway through the 900 ms segment at t = 500 + 450 = 950 -> 25 m.
        assertEquals(25.0, distFromBase(a.positionAt(950L)), 0.05)
        assertTrue(a.isMovingAt(949L))
        assertEquals(50.0, distFromBase(a.positionAt(1_400L)), 0.05)
    }

    // --- stationary jitter and jumps -----------------------------------------------------------

    @Test
    fun stationaryJitterDoesNotMoveCursor() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 90.0, 0L)
        // All fixes stay within STATIONARY_EPSILON_M (0.75 m) of the cursor.
        a.onFix(north(0.4), 90.0, 1_000L)
        a.onFix(north(0.6), 90.0, 2_000L)
        a.onFix(north(0.7), 90.0, 3_000L)

        for (t in listOf(500L, 1_000L, 1_500L, 2_000L, 2_500L, 3_000L, 4_000L, 6_000L)) {
            assertEquals(
                "cursor must not wiggle at t=$t",
                0.0,
                Geo.distanceMeters(north(0.0), a.positionAt(t)),
                1e-9
            )
        }
        assertEquals(0.0, Geo.distanceMeters(north(0.0), a.currentTarget!!), 1e-9)
        assertFalse("stationary jitter must not count as moving", a.isMovingAt(4_000L))
        assertFalse(a.sample(4_000L).isMoving)
    }

    @Test
    fun jumpOverSnapDistanceTeleportsInstantly() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 0.0, 0L)
        a.onFix(north(100.0), 0.0, 1_000L) // animating toward north(100)
        val far = Geo.destination(base, 90.0, 6_000.0) // > SNAP_DISTANCE_M (5 km)
        a.onFix(far, 90.0, 1_200L)

        assertEquals(0.0, Geo.distanceMeters(far, a.positionAt(1_200L)), 1e-9)
        assertEquals(0.0, Geo.distanceMeters(far, a.positionAt(1_300L)), 1e-9)
        assertEquals(0.0, Geo.distanceMeters(far, a.positionAt(3_000L)), 1e-9)
        assertEquals(90.0, a.headingAt(1_200L)!!, 1e-9)
        assertFalse("teleport must not animate or extrapolate", a.isMovingAt(1_300L))
    }

    // --- heading -------------------------------------------------------------------------------

    @Test
    fun headingEasesAcrossNorthAlongShortestArc() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 350.0, 0L)
        a.onFix(north(10.0), 10.0, 1_000L)

        assertEquals(350.0, a.headingAt(1_000L)!!, 1e-9)
        // Ease(62/250) is small: must move 350 -> ... -> 360, not backwards through 180.
        val quarter = a.headingAt(1_062L)!!
        val deltaFrom350 = Geo.angleDeltaDeg(350.0, quarter)
        assertTrue("heading must ease forward across north, delta=$deltaFrom350", deltaFrom350 > 0.0 && deltaFrom350 < 10.0)
        // Halfway: ease(0.5) = 0.5 -> 350 + 20 * 0.5 = 360 -> 0.
        val mid = a.headingAt(1_125L)!!
        assertEquals(0.0, Geo.angleDeltaDeg(0.0, mid), 1e-6)
        assertEquals(10.0, Geo.angleDeltaDeg(350.0, mid), 1e-6)
        // Settled after HEADING_EASE_MS.
        assertEquals(10.0, a.headingAt(1_250L)!!, 1e-9)
        assertEquals(10.0, a.headingAt(1_600L)!!, 1e-9)
        // Normalised to [0, 360).
        val h = a.headingAt(1_125L)!!
        assertTrue(h >= 0.0 && h < 360.0)
    }

    @Test
    fun headingRetargetMidEaseStartsFromCurrentInterpolatedHeading() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 350.0, 0L)
        a.onFix(north(10.0), 10.0, 1_000L)

        val before = a.headingAt(1_125L)!! // halfway 350 -> 10, i.e. 0
        a.onFix(north(20.0), 30.0, 1_125L)
        val after = a.headingAt(1_125L)!!
        assertTrue("heading must be continuous at the retarget", abs(Geo.angleDeltaDeg(before, after)) < 1e-6)
        // New ease 0 -> 30 over 250 ms: halfway (125 ms later) is 15.
        assertEquals(15.0, a.headingAt(1_250L)!!, 1e-4)
        assertEquals(0.0, Geo.angleDeltaDeg(30.0, a.headingAt(1_375L)!!), 1e-6)
        assertEquals(30.0, a.headingAt(1_500L)!!, 1e-6)
    }

    @Test
    fun nullHeadingKeepsPreviousTarget() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 90.0, 0L)
        a.onFix(north(10.0), null, 1_000L)
        assertEquals(90.0, a.headingAt(1_200L)!!, 1e-9)
        assertEquals(90.0, a.currentHeading!!, 1e-9)
    }

    @Test
    fun setHeadingOnlyEasesAndIgnoresNull() {
        val a = DriverCursorAnimator(initial = north(0.0), initialHeading = 350.0)
        a.setHeadingOnly(10.0, nowMs = 1_000L)
        assertEquals(350.0, a.headingAt(1_000L)!!, 1e-9)
        assertEquals(0.0, Geo.angleDeltaDeg(0.0, a.headingAt(1_125L)!!), 1e-6)
        assertEquals(10.0, a.headingAt(1_300L)!!, 1e-6)

        a.setHeadingOnly(null, nowMs = 2_000L)
        assertEquals(10.0, a.headingAt(2_000L)!!, 1e-6)
        assertEquals(0.0, Geo.distanceMeters(north(0.0), a.positionAt(2_000L)), 1e-9)
    }

    // --- purity --------------------------------------------------------------------------------

    @Test
    fun sampleIsPureAndUnaffectedByEarlierSampling() {
        val a = DriverCursorAnimator()
        a.onFix(north(0.0), 90.0, 0L)
        a.onFix(north(15.0), 90.0, 1_000L)

        val s1 = a.sample(1_400L)
        val s2 = a.sample(1_400L)
        assertEquals("repeated samples must be identical", s1, s2)

        // Sampling before / after must not disturb later samples.
        a.sample(1_050L)
        a.sample(1_900L)
        val s3 = a.sample(1_400L)
        assertEquals("sampling must not mutate state", s1, s3)

        // Sampling earlier than the last fix must not corrupt later results either.
        a.onFix(north(30.0), 90.0, 2_000L)
        a.sample(1_200L)
        a.sample(1_950L)
        val afterEarly = a.sample(2_300L)

        val twin = DriverCursorAnimator()
        twin.onFix(north(0.0), 90.0, 0L)
        twin.onFix(north(15.0), 90.0, 1_000L)
        twin.onFix(north(30.0), 90.0, 2_000L)
        assertEquals("earlier sampling must not change later results", twin.sample(2_300L), afterEarly)
    }

    // --- helpers -------------------------------------------------------------------------------

    private val base = LatLon(48.8566, 2.3522)

    /** A point [meters] due north of [base]. */
    private fun north(meters: Double): LatLon = Geo.destination(base, 0.0, meters)

    private fun distFromBase(p: LatLon): Double = Geo.distanceMeters(base, p)
}
