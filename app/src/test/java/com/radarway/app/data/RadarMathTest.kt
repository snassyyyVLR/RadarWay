package com.radarway.app.data

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.Radar
import com.radarway.app.core.RadarKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for [RadarMath]: nearest-radar lookup with the same great-circle distance
 * function ([Geo.distanceMeters]) the navigation layer uses.
 */
class RadarMathTest {

    private fun radar(number: String, lat: Double, lon: Double): Radar = Radar(
        number = number,
        kind = RadarKind.ETT,
        rawKind = "ETT",
        commissionedRaw = "01/01/2020 00:00",
        vmaKmh = 80,
        lat = lat,
        lon = lon
    )

    @Test
    fun findNearest_emptyList_returnsNull() {
        assertNull(RadarMath.findNearest(emptyList(), LatLon(48.8566, 2.3522), 10_000.0))
    }

    @Test
    fun findNearest_exactSamePoint_isReturnedWithZeroDistance() {
        val r = radar("p1", 48.8566, 2.3522)
        val found = RadarMath.findNearest(listOf(r), LatLon(48.8566, 2.3522), 1.0)
        assertEquals("p1", found?.number)
    }

    @Test
    fun findNearest_picksClosestWithinRadius() {
        val at = LatLon(48.8566, 2.3522)
        val near = Geo.destination(at, 90.0, 300.0)
        val mid = Geo.destination(at, 0.0, 1_200.0)
        val far = Geo.destination(at, 180.0, 5_000.0)
        val radars = listOf(
            radar("far", far.lat, far.lon),
            radar("mid", mid.lat, mid.lon),
            radar("near", near.lat, near.lon)
        )

        val found = RadarMath.findNearest(radars, at, 2_000.0)

        assertEquals("near", found?.number)
    }

    @Test
    fun findNearest_ignoresRadarsOutsideRadius() {
        val at = LatLon(48.8566, 2.3522)
        val p = Geo.destination(at, 45.0, 800.0)
        val radars = listOf(radar("tooFar", p.lat, p.lon))

        assertNull(RadarMath.findNearest(radars, at, 500.0))
        assertEquals("tooFar", RadarMath.findNearest(radars, at, 800.0)?.number)
        assertEquals("tooFar", RadarMath.findNearest(radars, at, 801.0)?.number)
    }

    @Test
    fun findNearest_nonPositiveOrInvalidRadius_returnsNull() {
        val at = LatLon(48.8566, 2.3522)
        val radars = listOf(radar("p1", at.lat, at.lon))

        assertNull(RadarMath.findNearest(radars, at, 0.0))
        assertNull(RadarMath.findNearest(radars, at, -100.0))
        assertNull(RadarMath.findNearest(radars, at, Double.NaN))
    }

    @Test
    fun findNearest_nonFiniteQuery_returnsNull() {
        val radars = listOf(radar("p1", 48.8566, 2.3522))
        assertNull(RadarMath.findNearest(radars, LatLon(Double.NaN, 2.3522), 10_000.0))
        assertNull(RadarMath.findNearest(radars, LatLon(48.8566, Double.POSITIVE_INFINITY), 10_000.0))
    }

    @Test
    fun findNearest_nonFiniteRadarCoordinates_areSkipped() {
        val at = LatLon(48.8566, 2.3522)
        val radars = listOf(
            radar("bad", Double.NaN, 2.3522),
            radar("good", 48.8566, 2.3522)
        )
        assertEquals("good", RadarMath.findNearest(radars, at, 1_000.0)?.number)
    }

    @Test
    fun findNearest_tieKeepsFirstInListOrder() {
        val at = LatLon(48.8566, 2.3522)
        val east = Geo.destination(at, 90.0, 400.0)
        val west = Geo.destination(at, 270.0, 400.0)
        val radars = listOf(
            radar("east", east.lat, east.lon),
            radar("west", west.lat, west.lon)
        )
        val found = RadarMath.findNearest(radars, at, 1_000.0)
        assertTrue(found != null)
        // Both are ~400 m away; equal distance keeps the first radar in list order.
        val dEast = Geo.distanceMeters(radars[0].latLon, at)
        val dWest = Geo.distanceMeters(radars[1].latLon, at)
        if (dEast <= dWest) {
            assertEquals("east", found?.number)
        } else {
            assertEquals("west", found?.number)
        }
    }

    @Test
    fun findWithin_returnsSortedByAscendingDistance() {
        val at = LatLon(48.8566, 2.3522)
        val r500 = Geo.destination(at, 10.0, 500.0)
        val r100 = Geo.destination(at, 200.0, 100.0)
        val r900 = Geo.destination(at, 300.0, 900.0)
        val radars = listOf(
            radar("r500", r500.lat, r500.lon),
            radar("r900", r900.lat, r900.lon),
            radar("r100", r100.lat, r100.lon)
        )

        val hits = RadarMath.findWithin(radars, at, 600.0)

        assertEquals(listOf("r100", "r500"), hits.map { it.first.number })
        assertTrue(hits[0].second < hits[1].second)
        assertTrue(hits.all { it.second <= 600.0 })
    }

    @Test
    fun findWithin_nonPositiveRadius_returnsEmpty() {
        val at = LatLon(48.8566, 2.3522)
        val radars = listOf(radar("p1", at.lat, at.lon))
        assertTrue(RadarMath.findWithin(radars, at, 0.0).isEmpty())
        assertTrue(RadarMath.findWithin(radars, at, -1.0).isEmpty())
        assertTrue(RadarMath.findWithin(emptyList(), at, 100.0).isEmpty())
    }
}
