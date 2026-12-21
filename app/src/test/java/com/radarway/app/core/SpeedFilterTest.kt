package com.radarway.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedFilterTest {

    @Test
    fun firstValidSample_isReturnedAsIs() {
        val f = SpeedFilter()
        assertNull(f.update(null, 0L))
        assertEquals(50.0, f.update(50.0, 1_000L)!!, 1e-9)
    }

    @Test
    fun singleWildSpike_isRejected() {
        // No median smoothing here: this checks the impossible-acceleration rejection itself.
        val f = SpeedFilter(windowSize = 1)
        assertEquals(40.0, f.update(40.0, 1_000L)!!, 0.01)
        assertEquals(41.0, f.update(41.0, 2_000L)!!, 0.01)
        // One-second spike to 100 km/h: impossible acceleration → previous speed kept.
        val afterSpike = f.update(100.0, 3_000L)!!
        assertEquals(41.0, afterSpike, 0.5)
        // Back to a normal sample: the speed follows again.
        val afterRecovery = f.update(42.0, 4_000L)!!
        assertEquals(42.0, afterRecovery, 0.5)
        assertEquals("no spike survives", true, afterRecovery < 45.0)
    }

    @Test
    fun realisticAcceleration_isFollowed() {
        val f = SpeedFilter(windowSize = 1)
        val inputs = listOf(
            1_000L to 30.0,
            2_000L to 38.0,
            3_000L to 46.0,
            4_000L to 54.0,
            5_000L to 62.0
        )
        for ((t, v) in inputs) {
            val out = f.update(v, t)!!
            assertEquals("at $t", v, out, 0.01)
        }
    }

    @Test
    fun medianSmoothsJitter() {
        val f = SpeedFilter(windowSize = 3)
        f.update(49.0, 1_000L)
        f.update(51.0, 2_000L)
        val out = f.update(50.0, 3_000L)!!
        assertEquals(50.0, out, 0.01)
    }

    @Test
    fun missingOrInvalidSamples_keepTheLastKnownSpeed() {
        val f = SpeedFilter()
        f.update(60.0, 1_000L)
        assertEquals(60.0, f.update(null, 2_000L)!!, 0.01)
        assertEquals(60.0, f.update(Double.NaN, 3_000L)!!, 0.01)
        assertEquals(60.0, f.update(-5.0, 4_000L)!!, 0.01)
        assertEquals(60.0, f.update(999.0, 5_000L)!!, 0.01)
    }

    @Test
    fun longGap_allowsALargeButRealChange() {
        val f = SpeedFilter(windowSize = 1)
        f.update(10.0, 1_000L)
        // Ten seconds later 90 km/h is plausible (acceleration of 8 km/h/s).
        assertEquals(90.0, f.update(90.0, 11_000L)!!, 0.01)
    }

    @Test
    fun reset_forgetsEverything() {
        val f = SpeedFilter()
        f.update(80.0, 1_000L)
        f.reset()
        assertNull(f.update(null, 2_000L))
        assertEquals(10.0, f.update(10.0, 3_000L)!!, 0.01)
    }
}
