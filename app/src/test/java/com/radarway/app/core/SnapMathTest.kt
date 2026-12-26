package com.radarway.app.core

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Free-roam road snapping: with a heading, only roads running in the driver's direction are
 * candidates — the crossing street at an intersection must never win just because it is closer.
 */
class SnapMathTest {

    private val p = LatLon(48.85, 2.35)

    private fun roadNorthSouth(id: String, lon: Double) = RoadLine(
        id = id,
        highway = "residential",
        name = "Rue Nord-Sud",
        points = listOf(LatLon(48.845, lon), LatLon(48.855, lon))
    )

    private fun roadEastWest(id: String, lat: Double) = RoadLine(
        id = id,
        highway = "residential",
        name = "Rue Est-Ouest",
        points = listOf(LatLon(lat, 2.345), LatLon(lat, 2.355))
    )

    @Test
    fun snapToRoads_withHeading_ignoresTheCrossingStreet() {
        // The north-south road passes 1 m west of p, the east-west road 2 m north of p.
        val ns = roadNorthSouth("ns", 2.34999)
        val ew = roadEastWest("ew", 48.85002)
        val roads = listOf(ns, ew)

        // Without a heading the nearest road wins (the crossing street, 1 m away).
        val blind = SnapMath.snapToRoads(p, roads, headingDeg = null)
        assertNotNull(blind)
        assertTrue("expected the north-south road (bearing ~0), got ${blind!!.roadBearingDeg}", abs(blind.roadBearingDeg) < 1.0)

        // Heading east: the east-west road is the only candidate, its bearing is used.
        val east = SnapMath.snapToRoads(p, roads, headingDeg = 90.0)
        assertNotNull(east)
        assertTrue("expected an eastward bearing, got ${east!!.roadBearingDeg}", abs(east.roadBearingDeg - 90.0) < 1.0)
        // Heading north: the north-south road, snapped on the driver's own road.
        val north = SnapMath.snapToRoads(p, roads, headingDeg = 0.0)
        assertNotNull(north)
        assertTrue(abs(north!!.roadBearingDeg) < 1.0)
    }

    @Test
    fun snapToRoads_keepsADividedRoadDrivenInItsReverseDirection() {
        // The road geometry runs east -> west (270 deg); a driver heading north-west-ish... no:
        // heading 270 (west) must match it as-is, heading 90 (east) must match it reversed.
        val westbound = RoadLine(
            id = "w",
            highway = "primary",
            name = "D 1",
            points = listOf(LatLon(48.85, 2.36), LatLon(48.85, 2.34))
        )
        val headingWest = SnapMath.snapToRoads(p, listOf(westbound), headingDeg = 270.0)
        assertNotNull(headingWest)
        assertTrue(abs(headingWest!!.roadBearingDeg - 270.0) < 5.0)
        // Aligned travel direction for a driver going east is +180 = 90, inside the 45 deg window.
        val headingEast = SnapMath.snapToRoads(p, listOf(westbound), headingDeg = 90.0)
        assertNotNull(headingEast)
        assertEquals(270.0, headingEast!!.roadBearingDeg, 5.0)
    }

    @Test
    fun snapToRoads_withoutAnyCompatibleRoad_returnsNull() {
        // A single north-south street and a driver heading east: no snap (the cursor keeps the
        // raw GPS position instead of being dragged onto a perpendicular street).
        val roads = listOf(roadNorthSouth("ns", 2.34999))
        assertNull(SnapMath.snapToRoads(p, roads, headingDeg = 90.0))
        // No heading: the same road still snaps.
        assertNotNull(SnapMath.snapToRoads(p, roads))
    }

    @Test
    fun snapToRoads_respectsTheDistanceLimitAndDrivableClasses() {
        val far = roadNorthSouth("far", 2.36) // ~730 m away
        assertNull(SnapMath.snapToRoads(p, listOf(far), headingDeg = 0.0))
        val footway = RoadLine("f", "footway", null, listOf(LatLon(48.85, 2.35), LatLon(48.851, 2.35)))
        assertNull(SnapMath.snapToRoads(p, listOf(footway), headingDeg = 0.0))
    }

    @Test
    fun alignBearing_picksTheRoadDirectionClosestToHeading() {
        assertEquals(100.0, SnapMath.alignBearing(100.0, 110.0), 1e-9)
        assertEquals(280.0, SnapMath.alignBearing(100.0, 300.0), 1e-9)
        assertEquals(100.0, SnapMath.alignBearing(100.0, null), 1e-9)
    }
}
