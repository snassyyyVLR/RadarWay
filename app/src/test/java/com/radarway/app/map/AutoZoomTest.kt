package com.radarway.app.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoZoomTest {

    @Test
    fun builtUpArea_isZoomedIn() {
        // 30 and 50 km/h streets: tight view (well above the free-drive default).
        assertTrue(AutoZoom.zoomForLimit(30.0) >= 16.6)
        assertTrue(AutoZoom.zoomForLimit(50.0) >= 16.6)
        assertTrue(AutoZoom.zoomForLimit(50.0) > AutoZoom.zoomForLimit(80.0))
    }

    @Test
    fun biggerRoads_zoomOutProgressively() {
        val z50 = AutoZoom.zoomForLimit(50.0)
        val z80 = AutoZoom.zoomForLimit(80.0)
        val z110 = AutoZoom.zoomForLimit(110.0)
        val z130 = AutoZoom.zoomForLimit(130.0)
        assertTrue(z50 > z80)
        assertTrue(z80 > z110)
        assertTrue(z110 > z130)
        // "Not too much": the motorway view stays within a few zoom levels of town.
        assertTrue(z50 - z130 in 2.0..4.0)
    }

    @Test
    fun speedBuckets_orderLikeTheLimits() {
        assertTrue(AutoZoom.zoomForSpeed(10.0) > AutoZoom.zoomForSpeed(40.0))
        assertTrue(AutoZoom.zoomForSpeed(40.0) > AutoZoom.zoomForSpeed(70.0))
        assertTrue(AutoZoom.zoomForSpeed(70.0) > AutoZoom.zoomForSpeed(95.0))
        assertTrue(AutoZoom.zoomForSpeed(95.0) > AutoZoom.zoomForSpeed(115.0))
        assertTrue(AutoZoom.zoomForSpeed(115.0) > AutoZoom.zoomForSpeed(140.0))
    }

    @Test
    fun targetZoom_prefersTheLimitOverTheInstantSpeed() {
        // Stopped at a light in town (speed 0, limit 50): stays at town zoom.
        assertEquals(AutoZoom.zoomForLimit(50.0), AutoZoom.targetZoom(0.0, 50), 0.0001)
        // Traffic jam on a motorway (speed 10, limit 130): stays wide.
        assertEquals(AutoZoom.zoomForLimit(130.0), AutoZoom.targetZoom(10.0, 130), 0.0001)
        // No limit known: the speed drives the zoom.
        assertEquals(AutoZoom.zoomForSpeed(70.0), AutoZoom.targetZoom(70.0, null), 0.0001)
        assertEquals(AutoZoom.zoomForSpeed(70.0), AutoZoom.targetZoom(70.0, 0), 0.0001)
        // Nothing known: default.
        assertEquals(AutoZoom.DEFAULT_ZOOM, AutoZoom.targetZoom(null, null), 0.0001)
        assertEquals(AutoZoom.DEFAULT_ZOOM, AutoZoom.targetZoom(Double.NaN, null), 0.0001)
    }

    @Test
    fun approach_easesTowardsTheTargetAndConverges() {
        var z = 16.8
        z = AutoZoom.approach(z, 14.0)
        assertTrue("must not jump", z < 16.8 && z > 14.0)
        repeat(400) { z = AutoZoom.approach(z, 14.0) }
        assertEquals(14.0, z, 0.001)
    }

    @Test
    fun approach_handlesInvalidValues() {
        assertEquals(AutoZoom.zoomForLimit(80.0), AutoZoom.approach(Double.NaN, AutoZoom.zoomForLimit(80.0)), 0.0001)
        val z = AutoZoom.approach(16.0, Double.NaN)
        assertEquals(16.0, z, 0.0001)
        assertEquals(16.0, AutoZoom.approach(16.0, 14.0, alpha = 0.0), 0.0001)
        assertEquals(14.0, AutoZoom.approach(16.0, 14.0, alpha = 1.0), 0.0001)
    }

    @Test
    fun zoomIsClampedToTheAllowedRange() {
        assertTrue(AutoZoom.zoomForLimit(5.0) <= AutoZoom.MAX_ZOOM)
        assertTrue(AutoZoom.zoomForLimit(250.0) >= AutoZoom.MIN_ZOOM)
        assertEquals(AutoZoom.DEFAULT_ZOOM, AutoZoom.zoomForLimit(0.0), 0.0001)
        assertEquals(AutoZoom.DEFAULT_ZOOM, AutoZoom.zoomForLimit(-5.0), 0.0001)
    }
}
