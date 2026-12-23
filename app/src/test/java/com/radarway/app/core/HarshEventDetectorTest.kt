package com.radarway.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure JVM tests for the [HarshEventDetector] world-frame accelerometer path. */
class HarshEventDetectorTest {

    private fun sample(
        detector: HarshEventDetector,
        timestampMs: Long,
        east: Double = 0.0,
        north: Double = 0.0,
        course: Double? = 0.0,
        speed: Double? = 50.0
    ): HarshEvent? = detector.onSample(timestampMs, east, north, 0.0, course, speed)

    // ---------------------------------------------------------------- braking / acceleration / cornering

    @Test
    fun sustained_braking_at_course_zero_fires_at_400_ms_then_stays_quiet() {
        val detector = HarshEventDetector()
        val events = mutableListOf<Pair<Long, HarshEvent?>>()
        var t = 0L
        // 3 s of sustained braking heading north (course 0): east 0, north −3.6 → longitudinal −3.6 < −3.0.
        while (t <= 3_000L) {
            events += t to sample(detector, t, north = -3.6)
            t += 50L
        }
        events.filter { it.first < 400L }.forEach { assertNull(it.second) }
        assertEquals(HarshEvent.BRAKING, events.first { it.first == 400L }.second)
        // Latched after the event: one long braking counts once, even past the 2 s cooldown.
        assertEquals(listOf(400L to HarshEvent.BRAKING), events.filter { it.second != null })
    }

    @Test
    fun braking_rearms_after_dropping_below_the_threshold() {
        val detector = HarshEventDetector()
        var t = 0L
        // 500 ms braking → fires at 400 (cooldown until 2400).
        while (t <= 500L) {
            val expected = if (t == 400L) HarshEvent.BRAKING else null
            assertEquals(expected, sample(detector, t, north = -3.6))
            t += 50L
        }
        // Release until t = 2400: the condition drops and the cooldown expires.
        while (t <= 2_400L) {
            assertNull(sample(detector, t, north = 0.0))
            t += 50L
        }
        // Brake again from t = 2450. The filter has decayed to ~0 during the release, so it takes
        // six samples of −3.6 to cross −3.0 (−1.08, −1.836, −2.3652, −2.73564, −2.994948, −3.17646):
        // the condition turns true at t = 2700 and fires 400 ms later at t = 3100.
        val fired = mutableListOf<Long>()
        while (t <= 3_150L) {
            val event = sample(detector, t, north = -3.6)
            if (event != null) fired += t
            t += 50L
        }
        assertEquals(listOf(3_100L), fired)
    }

    @Test
    fun acceleration_uses_positive_longitudinal_at_course_zero() {
        val detector = HarshEventDetector()
        var t = 0L
        val fired = mutableListOf<Pair<Long, HarshEvent>>()
        // north +3.0 > accel threshold 2.5 → longitudinal +3.0 (course 0 → forward = north).
        while (t <= 600L) {
            val event = sample(detector, t, north = 3.0)
            if (event != null) fired += t to event
            t += 50L
        }
        assertEquals(listOf(400L to HarshEvent.ACCELERATION), fired)
    }

    @Test
    fun pure_east_acceleration_at_course_zero_is_lateral_cornering() {
        val detector = HarshEventDetector()
        var t = 0L
        val fired = mutableListOf<Pair<Long, HarshEvent>>()
        // east 4.0, north 0, course 0 → longitudinal 0, lateral 4.0 > 3.2.
        while (t <= 600L) {
            val event = sample(detector, t, east = 4.0)
            if (event != null) fired += t to event
            t += 50L
        }
        assertEquals(listOf(400L to HarshEvent.CORNERING), fired)
    }

    @Test
    fun cornering_requires_speed_strictly_above_20_kmh() {
        val atGate = HarshEventDetector()
        var t = 0L
        while (t <= 600L) {
            assertNull(sample(atGate, t, east = 4.0, speed = 20.0))
            t += 50L
        }

        val aboveGate = HarshEventDetector()
        t = 0L
        val fired = mutableListOf<Pair<Long, HarshEvent>>()
        while (t <= 600L) {
            val event = sample(aboveGate, t, east = 4.0, speed = 20.1)
            if (event != null) fired += t to event
            t += 50L
        }
        assertEquals(listOf(400L to HarshEvent.CORNERING), fired)
    }

    @Test
    fun null_course_or_null_speed_yields_no_event() {
        val detector = HarshEventDetector()
        var t = 0L
        while (t <= 600L) {
            assertNull(sample(detector, t, north = -3.6, course = null))
            t += 50L
        }
        assertNull(sample(detector, 650L, north = -3.6, speed = null))
        t = 700L
        while (t <= 1_300L) {
            assertNull(sample(detector, t, north = -3.6, speed = null))
            t += 50L
        }
    }

    // ---------------------------------------------------------------- duration, gate, cooldown

    @Test
    fun a_250_ms_spike_is_below_min_duration() {
        val detector = HarshEventDetector()
        var t = 0L
        while (t <= 600L) {
            val braking = t <= 250L
            assertNull(sample(detector, t, north = if (braking) -3.6 else 0.0))
            t += 50L
        }
    }

    @Test
    fun a_course_drop_cancels_an_in_progress_manoeuvre() {
        val detector = HarshEventDetector()
        var t = 0L
        // 300 ms of braking builds the since-timer at t = 0.
        while (t <= 300L) {
            assertNull(sample(detector, t, north = -3.6))
            t += 50L
        }
        // Course lost at t = 350 → the since-timer is cleared.
        assertNull(sample(detector, 350L, north = -3.6, course = null))
        // Braking resumes at t = 400 with a fresh timer: due at 800, not at 400.
        t = 400L
        val fired = mutableListOf<Long>()
        while (t <= 1_000L) {
            val event = sample(detector, t, north = -3.6)
            if (event != null) fired += t
            t += 50L
        }
        assertEquals(listOf(800L), fired)
    }

    @Test
    fun a_low_speed_drop_cancels_an_in_progress_manoeuvre() {
        val detector = HarshEventDetector()
        var t = 0L
        while (t <= 300L) {
            assertNull(sample(detector, t, north = -3.6))
            t += 50L
        }
        assertNull(sample(detector, 350L, north = -3.6, speed = 15.0)) // gate fails → timer cleared
        t = 400L
        val fired = mutableListOf<Long>()
        while (t <= 1_000L) {
            val event = sample(detector, t, north = -3.6)
            if (event != null) fired += t
            t += 50L
        }
        assertEquals(listOf(800L), fired)
    }

    @Test
    fun cooldown_blocks_a_burst_one_second_later_but_allows_one_after_two_seconds() {
        val detector = HarshEventDetector()
        val fired = mutableListOf<Long>()
        var t = 0L
        fun feedUntil(endMs: Long, braking: Boolean) {
            while (t <= endMs) {
                val event = sample(detector, t, north = if (braking) -3.6 else 0.0)
                if (event != null) fired += t
                t += 50L
            }
        }
        feedUntil(500L, braking = true)     // fires at 400 → cooldown until 2400
        feedUntil(1_350L, braking = false)  // release
        feedUntil(1_900L, braking = true)   // burst 2 starts at 1400; filter crosses at 1650, due at 2050 → still in cooldown
        feedUntil(2_450L, braking = false)  // release
        feedUntil(3_200L, braking = true)   // burst 3 starts at 2500; the filter is still ≈ −0.07, crosses at 2700, fires at 3100
        assertEquals(listOf(400L, 3_100L), fired)
    }

    @Test
    fun reset_clears_filters_timers_and_cooldowns() {
        val detector = HarshEventDetector()
        var t = 0L
        while (t <= 500L) {
            sample(detector, t, north = -3.6) // fires at 400, cooldown until 2400
            t += 50L
        }
        detector.reset()
        val fired = mutableListOf<Long>()
        t = 600L
        while (t <= 1_200L) {
            val event = sample(detector, t, north = -3.6)
            if (event != null) fired += t
            t += 50L
        }
        assertEquals(listOf(1_000L), fired) // 600 + 400, no cooldown left
    }

    @Test
    fun non_finite_acceleration_and_non_increasing_timestamps_are_ignored() {
        val detector = HarshEventDetector()
        assertNull(sample(detector, 0L, north = Double.NaN))
        assertNull(detector.onSample(50L, Double.POSITIVE_INFINITY, 0.0, 0.0, 0.0, 50.0))
        // Real start of a braking burst at t = 100.
        assertNull(sample(detector, 100L, north = -3.6))
        // Same or older timestamp: ignored, the timer is not advanced.
        assertNull(sample(detector, 100L, north = -3.6))
        assertNull(sample(detector, 50L, north = -3.6))
        val fired = mutableListOf<Long>()
        var t = 150L
        while (t <= 600L) {
            val event = sample(detector, t, north = -3.6)
            if (event != null) fired += t
            t += 50L
        }
        assertEquals(listOf(500L), fired) // 100 + 400
    }

    // ---------------------------------------------------------------- course rotation & smoothing

    @Test
    fun course_90_rotates_forward_to_east() {
        val easterlyAccel = HarshEventDetector()
        var t = 0L
        val accelFired = mutableListOf<Pair<Long, HarshEvent>>()
        // east 3.6, north 0, course 90 → longitudinal = east = 3.6 > 2.5, lateral ≈ 0.
        while (t <= 600L) {
            val event = sample(easterlyAccel, t, east = 3.6, course = 90.0)
            if (event != null) accelFired += t to event
            t += 50L
        }
        assertEquals(listOf(400L to HarshEvent.ACCELERATION), accelFired)

        val easterlyLateral = HarshEventDetector()
        t = 0L
        val cornerFired = mutableListOf<Pair<Long, HarshEvent>>()
        // east 0, north 4.0, course 90 → lateral = −north = −4.0 → |lateral| 4.0 > 3.2.
        while (t <= 600L) {
            val event = sample(easterlyLateral, t, north = 4.0, course = 90.0)
            if (event != null) cornerFired += t to event
            t += 50L
        }
        assertEquals(listOf(400L to HarshEvent.CORNERING), cornerFired)
    }

    @Test
    fun first_sample_initialises_the_filter_to_the_raw_value() {
        // Constant lateral 4.0 from the first sample: initialised to 4.0, the threshold is crossed at
        // t = 0 and the event fires at 400 ms. A filter starting from 0 would cross 3.2 only at
        // t = 200 (0, 1.2, 2.04, 2.628, 3.0396, 3.32772) and fire at 600 ms.
        val detector = HarshEventDetector()
        var t = 0L
        val fired = mutableListOf<Long>()
        while (t <= 700L) {
            val event = sample(detector, t, east = 4.0)
            if (event != null) fired += t
            t += 50L
        }
        assertEquals(listOf(400L), fired)
    }

    @Test
    fun single_huge_spike_decays_below_threshold_before_min_duration() {
        // t = 0: raw east 50 m/s² initialises the filter (lateral 50); raw is 0 afterwards.
        // Filtered lateral: 50, 35, 24.5, 17.15, 12.005, 8.4035, 5.88245, 4.117715 (t = 350),
        // 2.882 (t = 400) → above 3.2 for only 350 ms, so no CORNERING.
        val detector = HarshEventDetector()
        var t = 0L
        while (t <= 600L) {
            val east = if (t == 0L) 50.0 else 0.0
            assertNull(sample(detector, t, east = east))
            t += 50L
        }
    }
}
