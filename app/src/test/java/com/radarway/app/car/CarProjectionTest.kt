package com.radarway.app.car

import com.radarway.app.core.LatLon
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Head-up projection and zoom/mpp helpers of the Android Auto car map. */
class CarProjectionTest {

    private val center = LatLon(48.2, 3.28)

    @Test
    fun zoomAndMetersPerPixelAreInverse() {
        for (zoom in listOf(12.5, 14.0, 14.75, 16.25, 18.0)) {
            val mpp = CarProjection.metersPerPixelForZoom(48.2, zoom)
            assertEquals(zoom, CarProjection.zoomFor(48.2, mpp), 1e-9)
        }
        // A known value: at 48.2 deg and zoom 15, 78271.5 * cos(48.2) / 2^15 metres per pixel.
        val expected = 78271.5 * Math.cos(Math.toRadians(48.2)) / 32768.0
        assertEquals(expected, CarProjection.metersPerPixelForZoom(48.2, 15.0), 1e-6)
    }

    @Test
    fun projection_putsPointsAheadUpAndPointsBehindDown() {
        val proj = CarProjection(center, headingDeg = 0.0, metersPerPixel = 2.0, widthPx = 1280f, heightPx = 720f)
        val ahead = proj.project(CarProjection.distanceMeters(center, center).let { LatLon(center.lat + 0.001, center.lon) })
        assertTrue("ahead is above the anchor", ahead.y < proj.anchorY)
        assertEquals(proj.anchorX, ahead.x, 0.5f)
        val behind = proj.project(LatLon(center.lat - 0.001, center.lon))
        assertTrue(behind.y > proj.anchorY)
        // Driving east (heading 90): the point ahead in longitude is up, north is to the left.
        val east = CarProjection(center, headingDeg = 90.0, metersPerPixel = 2.0, widthPx = 1280f, heightPx = 720f)
        val aheadEast = east.project(LatLon(center.lat, center.lon + 0.001))
        assertTrue(aheadEast.y < east.anchorY)
        assertEquals(east.anchorX, aheadEast.x, 0.5f)
        val north = east.project(LatLon(center.lat + 0.001, center.lon))
        assertTrue("north is on the left when driving east", north.x < east.anchorX)
        assertEquals(east.anchorY, north.y, 0.5f)
    }

    @Test
    fun onScreenAndScaleBounds() {
        val proj = CarProjection(center, 0.0, 2.0, 1280f, 720f)
        assertTrue(proj.onScreen(proj.project(center)))
        assertFalse(proj.onScreen(ScreenPoint(-50f, 300f)))
        // Speed scaling: unknown / standing still = 1.8 m/px, grows 8 s of travel + 160 m over
        // 256 px, clamped to 1.2 .. 4.0 m/px.
        assertEquals(1.8, CarProjection.metersPerPixelForSpeed(null), 1e-9)
        assertEquals(1.8, CarProjection.metersPerPixelForSpeed(0.0), 1e-9)
        assertEquals(1.25, CarProjection.metersPerPixelForSpeed(20.0), 1e-9)
        assertEquals(2.5, CarProjection.metersPerPixelForSpeed(60.0), 1e-9)
        assertEquals(4.0, CarProjection.metersPerPixelForSpeed(200.0), 1e-9)
    }
}
