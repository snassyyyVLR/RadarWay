package com.radarway.app.car

import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Interpolated / on-route car cursor: [RouteTrack] geometry and [CarCursorAnimator] behaviour. */
class CarCursorTest {

    private val origin = LatLon(48.0, 3.0)

    private fun north(m: Double, from: LatLon = origin): LatLon =
        LatLon(from.lat + m / CarProjection.METERS_PER_DEG_LAT, from.lon)

    private fun east(m: Double, from: LatLon = origin): LatLon =
        LatLon(from.lat, from.lon + m / (CarProjection.METERS_PER_DEG_LAT * Math.cos(Math.toRadians(from.lat))))

    // -- RouteTrack ----------------------------------------------------------------------------

    @Test
    fun routeTrack_nearestSnapsOnTheSegmentWithDistanceAndArc() {
        val route = RouteTrack(listOf(origin, east(100.0)))
        val query = CarProjection.offsetMeters(east(40.0), 0.0, 0.0, 12.0)
        val snap = route.nearest(query)!!
        assertEquals(12.0, snap.distanceMeters, 0.1)
        assertEquals(40.0, snap.arcMeters, 0.3)
        assertEquals(100.0, route.lengthMeters, 0.5)
        assertEquals(0, snap.index)
    }

    @Test
    fun routeTrack_pointAtBearingAtAndClamping() {
        val corner = north(100.0)
        val route = RouteTrack(listOf(origin, corner, east(100.0, from = corner)))
        assertEquals(50.0, CarProjection.distanceMeters(origin, route.pointAt(50.0)), 0.3)
        assertEquals(0.0, route.bearingAt(50.0, 5.0), 1.0)
        assertEquals(90.0, route.bearingAt(180.0, 5.0), 1.0)
        assertEquals(route.points.last(), route.pointAt(10_000.0))
        assertEquals(origin, route.pointAt(-50.0))
        assertTrue(RouteTrack(emptyList()).isEmpty)
        assertNotNull(RouteTrack(listOf(origin)).nearest(origin))
    }

    // -- CarCursorAnimator ---------------------------------------------------------------------

    @Test
    fun firstFix_returnsTheFixImmediatelyAndNoPoseBefore() {
        val c = CarCursorAnimator()
        assertNull(c.sample(1_000).position)
        c.onFix(origin, 45.0, 10.0, 1_000)
        val p = c.sample(1_000)
        assertEquals(origin, p.position)
        assertEquals(45.0, p.headingDeg, 1e-9)
        assertEquals(10.0, p.speedMps!!, 1e-9)
    }

    @Test
    fun deadReckoning_advancesAlongTheHeadingAtSpeed() {
        val c = CarCursorAnimator()
        c.onFix(origin, 0.0, 20.0, 0)
        val p = c.sample(500).position!!
        assertEquals(10.0, CarProjection.distanceMeters(origin, p), 0.05)
        assertTrue("moves north", p.lat > origin.lat)
        assertEquals(0.0, c.sample(500).headingDeg, 1e-6)
    }

    @Test
    fun deadReckoning_tapersToAStopAfterTheExtrapolationWindow() {
        val c = CarCursorAnimator()
        c.onFix(origin, 0.0, 20.0, 0)
        val atMax = c.sample(CarCursorAnimator.MAX_EXTRAPOLATION_MS).position!!
        val later = c.sample(CarCursorAnimator.MAX_EXTRAPOLATION_MS + 10_000).position!!
        assertEquals(atMax, later)
        val full = 20.0 * CarCursorAnimator.MAX_EXTRAPOLATION_MS / 1000.0
        val d = CarProjection.distanceMeters(origin, atMax)
        assertTrue("taper shorter than full cruise, was $d", d < full - 1.0)
        assertTrue("still covers most of the window, was $d", d > full - 15.0)
    }

    @Test
    fun onRoute_advancesAlongThePolylineAndUsesItsTangent() {
        val route = RouteTrack((0..20).map { east(it * 25.0) }) // straight east, 500 m
        val c = CarCursorAnimator()
        c.onFix(origin, 100.0, 20.0, 0, route, offRoute = false)
        val p = c.sample(1_000)
        // Heading comes from the route tangent (east), not the GPS bearing (100°).
        assertEquals(90.0, p.headingDeg, 1.0)
        assertEquals(20.0, CarProjection.distanceMeters(origin, p.position!!), 0.3)
        assertTrue("stays on the route", route.nearest(p.position!!)!!.distanceMeters < 0.2)
    }

    @Test
    fun onRoute_smoothsTheHeadingThroughACorner() {
        // 100 m north, then 100 m east.
        val corner = north(100.0)
        val route = RouteTrack(
            listOf(origin, north(50.0), corner, east(50.0, from = corner), east(100.0, from = corner))
        )
        val start = north(95.0)
        val c = CarCursorAnimator()
        c.onFix(start, 0.0, 10.0, 0, route, offRoute = false)
        // 100 ms in (1 m ahead, still 4 m before the corner): heading is due north.
        assertTrue(c.sample(100).headingDeg < 5.0 || c.sample(100).headingDeg > 355.0)
        // 500 ms in: at the corner, the heading blends between north and east.
        val atCorner = c.sample(500).headingDeg
        assertTrue("heading blends across the corner, was $atCorner", atCorner in 15.0..75.0)
        // 1500 ms in: 15 m past the corner, heading is east.
        assertEquals(90.0, c.sample(1_500).headingDeg, 5.0)
    }

    @Test
    fun newFix_glidesFromThePredictionInsteadOfJumping() {
        val route = RouteTrack((0..40).map { east(it * 25.0) }) // 1 km east
        val c = CarCursorAnimator()
        c.onFix(origin, 90.0, 20.0, 0, route, offRoute = false)
        val predictedAtFix = c.sample(1_000).position!!
        // GPS was optimistic: the next fix is 30 m along, the prediction was 20 m.
        c.onFix(east(30.0), 90.0, 20.0, 1_000, route, offRoute = false)
        val atFix = c.sample(1_000).position!!
        assertEquals(0.0, CarProjection.distanceMeters(predictedAtFix, atFix), 0.05)
        // The correction decays over CORRECTION_MS: 1 s later the cursor is at the new prediction.
        val later = c.sample(2_000).position!!
        assertEquals(50.0, route.nearest(later)!!.arcMeters, 0.6)
    }

    @Test
    fun fixesAlongTheRoute_moveContinuouslyWithoutBackwardsJumps() {
        val route = RouteTrack((0..60).map { east(it * 20.0) })
        val c = CarCursorAnimator()
        var prevArc = 0.0
        for (i in 0..5) {
            val fixArc = i * 20.0
            c.onFix(east(fixArc), 90.0, 20.0, i * 1_000L, route, offRoute = false)
            for (t in 0..9) {
                val now = i * 1_000L + t * 100L
                val p = c.sample(now).position!!
                val arc = route.nearest(p)!!.arcMeters
                assertTrue("arc regressed at $now: $arc < $prevArc", arc >= prevArc - 0.05)
                prevArc = arc
            }
        }
        assertTrue("cursor kept moving between fixes", prevArc > 100.0)
    }

    @Test
    fun fixOffTheRoute_deadReckonsInsteadOfSnapping() {
        val route = RouteTrack(listOf(origin, east(500.0)))
        val far = north(300.0) // 300 m off the route (> ROUTE_SNAP_MAX_M)
        val c = CarCursorAnimator()
        c.onFix(far, 0.0, 10.0, 0, route, offRoute = false)
        val p = c.sample(1_000).position!!
        assertEquals(10.0, CarProjection.distanceMeters(far, p), 0.2)

        // The engine's off-route flag disables snapping even when the fix is near the polyline.
        val near = east(50.0)
        val c2 = CarCursorAnimator()
        c2.onFix(near, 0.0, 10.0, 0, route, offRoute = true)
        val p2 = c2.sample(1_000).position!!
        assertEquals(10.0, CarProjection.distanceMeters(near, p2), 0.2)
    }

    @Test
    fun onRoute_snapsTheFixOntoTheRouteAndResetsTheCorrection() {
        val route = RouteTrack((0..20).map { east(it * 25.0) })
        val c = CarCursorAnimator()
        // First fix 15 m beside the road: snapped onto the line (not dead-reckoned beside it).
        val beside = CarProjection.offsetMeters(origin, 90.0, 0.0, 15.0)
        c.onFix(beside, 90.0, 0.0, 0, route, offRoute = false)
        val p = c.sample(0).position!!
        assertTrue("snapped onto the route", route.nearest(p)!!.distanceMeters < 0.2)
        // A route that arrives after the fix: onRoute re-snaps at the fix time.
        val c2 = CarCursorAnimator()
        c2.onFix(east(60.0), 90.0, 0.0, 0)
        assertEquals(east(60.0), c2.sample(0).position)
        c2.onRoute(route, offRoute = false)
        assertTrue(route.nearest(c2.sample(0).position!!)!!.arcMeters in 55.0..65.0)
    }

    @Test
    fun teleport_snapsInstantly() {
        val c = CarCursorAnimator()
        c.onFix(origin, 0.0, 10.0, 0)
        val far = LatLon(49.0, 4.0)
        c.onFix(far, 0.0, 0.0, 1_000)
        assertEquals(far, c.sample(1_000).position)
    }

    @Test
    fun stationaryFix_staysPutAndKeepsHeading() {
        val c = CarCursorAnimator()
        c.onFix(origin, 123.0, 0.0, 0)
        val p = c.sample(2_000)
        assertEquals(origin, p.position)
        assertEquals(123.0, p.headingDeg, 1e-9)
    }
}
