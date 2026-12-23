package com.radarway.app.core

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [DriverScoreTracker], [DriverScoreMath], [DriverScoreStats] and the score bands. */
class DriverScoreMathTest {

    private val paris = TimeZone.getTimeZone("Europe/Paris")

    // ---------------------------------------------------------------- helpers

    /** Feeds fixes at [startMs] .. [startMs] + seconds × 1 s, 1 Hz; the first fix only anchors. Returns the last timestamp. */
    private fun drive(
        tracker: DriverScoreTracker,
        seconds: Int,
        speedKmh: Double?,
        limitKmh: Int?,
        distancePerFixMeters: Double = 20.0,
        startMs: Long = 0L
    ): Long {
        var t = startMs
        for (i in 0..seconds) {
            tracker.onFix(t, speedKmh, limitKmh, distancePerFixMeters)
            t += 1_000L
        }
        return t - 1_000L
    }

    private fun tripScore(movingSeconds: Double, distanceMeters: Double, score: Int = 100) = TripScore(
        score = score,
        distanceMeters = distanceMeters,
        movingSeconds = movingSeconds,
        overspeedSeconds = 0.0,
        overspeedExcessKmhSeconds = 0.0,
        harshAccelerations = 0,
        harshBrakings = 0,
        harshCorners = 0
    )

    // ---------------------------------------------------------------- score formula

    @Test
    fun clean_steady_drive_scores_100() {
        val tracker = DriverScoreTracker()
        val last = drive(tracker, seconds = 1800, speedKmh = 50.0, limitKmh = 80)
        val score = tracker.finish(last)
        assertEquals(100, score.score)
        assertEquals('S', score.grade)
        assertEquals(1800.0, score.movingSeconds, 1e-9)
        assertEquals(0.0, score.overspeedSeconds, 1e-9)
        assertEquals(0.0, score.overspeedExcessKmhSeconds, 1e-9)
        assertEquals(1800 * 20.0, score.distanceMeters, 1e-6)
    }

    @Test
    fun constant_five_kmh_over_limit_plus_tolerance_scores_87() {
        // limit 50 + tolerance 5 = 55; speed 60 → excess 5 km/h × 1800 s = 9000 km/h·s.
        // overspeed penalty = 40 × (9000 / (15 × 1800)) = 40 × 1/3 = 13.333… → 100 − 13.333 = 86.667 → 87.
        val tracker = DriverScoreTracker()
        val last = drive(tracker, seconds = 1800, speedKmh = 60.0, limitKmh = 50)
        val score = tracker.finish(last)
        assertEquals(1800.0, score.overspeedSeconds, 1e-9)
        assertEquals(9000.0, score.overspeedExcessKmhSeconds, 1e-6)
        assertEquals(87, score.score)
        assertEquals('B', score.grade)
    }

    @Test
    fun sustained_thirty_kmh_over_caps_overspeed_penalty_and_scores_60() {
        // limit 50 + tolerance 5 = 55; speed 85 → excess 30 km/h → ratio 30/15 = 2 → capped at 40 → 100 − 40 = 60.
        val tracker = DriverScoreTracker()
        val last = drive(tracker, seconds = 1800, speedKmh = 85.0, limitKmh = 50)
        val score = tracker.finish(last)
        assertEquals(60, score.score)
        assertEquals('D', score.grade)
    }

    @Test
    fun ten_second_burst_inside_a_cruise_barely_moves_the_score() {
        // 30-min cruise at 50 (limit 50 + 5 = 55 → no excess); ten 1 s fixes at 75 → excess 20 km/h × 10 s = 200.
        // overspeed penalty = 40 × (200 / (15 × 1800)) = 0.296… → 100 − 0.296 = 99.70 → 100.
        // The two ±25 km/h transitions contribute 50 km/h over 1800 s (mean 0.028 km/h/s) → no smoothness penalty.
        val tracker = DriverScoreTracker()
        var t = 0L
        tracker.onFix(t, 50.0, 50, 20.0)
        for (i in 1..1800) {
            t += 1_000L
            val speed = if (i in 600..609) 75.0 else 50.0
            tracker.onFix(t, speed, 50, 20.0)
        }
        val score = tracker.finish(t)
        assertEquals(10.0, score.overspeedSeconds, 1e-9)
        assertEquals(200.0, score.overspeedExcessKmhSeconds, 1e-6)
        assertEquals(1800.0, score.movingSeconds, 1e-9)
        assertTrue(score.score >= 99)
        assertEquals(100, score.score)
    }

    @Test
    fun unknown_limit_null_speed_or_zero_limit_adds_no_overspeed_penalty() {
        val noLimit = DriverScoreTracker()
        val noLimitScore = noLimit.finish(drive(noLimit, seconds = 1800, speedKmh = 120.0, limitKmh = null))
        assertEquals(0.0, noLimitScore.overspeedSeconds, 1e-9)
        assertEquals(100, noLimitScore.score)

        val noSpeed = DriverScoreTracker()
        val noSpeedScore = noSpeed.finish(drive(noSpeed, seconds = 1800, speedKmh = null, limitKmh = 50))
        assertEquals(0.0, noSpeedScore.overspeedSeconds, 1e-9)
        assertEquals(0.0, noSpeedScore.movingSeconds, 1e-9)
        assertEquals(100, noSpeedScore.score)

        val zeroLimit = DriverScoreTracker()
        val zeroLimitScore = zeroLimit.finish(drive(zeroLimit, seconds = 1800, speedKmh = 120.0, limitKmh = 0))
        assertEquals(0.0, zeroLimitScore.overspeedSeconds, 1e-9)
        assertEquals(100, zeroLimitScore.score)
    }

    @Test
    fun fix_gap_over_five_seconds_adds_no_time_distance_or_penalty() {
        val tracker = DriverScoreTracker()
        tracker.onFix(0L, 50.0, 50, 0.0)        // anchor (last speed 50)
        tracker.onFix(1_000L, 50.0, 50, 10.0)   // dt 1 s → +10 m, +1 s moving, speed pair 50→50
        tracker.onFix(30_000L, 80.0, 50, 500.0) // 29 s gap → ignored (would be 25 km/h over, 500 m), last speed cleared
        tracker.onFix(31_000L, 30.0, 50, 10.0)  // dt 1 s → +10 m, +1 s moving, no pair (last speed was cleared)
        val score = tracker.finish(31_000L)
        assertEquals(2.0, score.movingSeconds, 1e-9)
        assertEquals(20.0, score.distanceMeters, 1e-9)
        assertEquals(0.0, score.overspeedSeconds, 1e-9)
        assertEquals(0.0, score.overspeedExcessKmhSeconds, 1e-9)
        assertEquals(100, score.score) // a 50→30 pair across the gap would have cost 15 points
    }

    @Test
    fun moving_threshold_is_strictly_above_20_kmh() {
        val tracker = DriverScoreTracker()
        tracker.onFix(0L, 15.0, null, 0.0)
        tracker.onFix(1_000L, 15.0, null, 0.0)
        tracker.onFix(2_000L, 25.0, null, 0.0)
        tracker.onFix(3_000L, 25.0, null, 0.0)
        assertEquals(2.0, tracker.snapshot(3_000L).movingSeconds, 1e-9)

        val edge = DriverScoreTracker()
        edge.onFix(0L, 20.0, null, 0.0)
        edge.onFix(1_000L, 20.0, null, 0.0)
        assertEquals(0.0, edge.snapshot(1_000L).movingSeconds, 1e-9)
    }

    @Test
    fun three_harsh_brakings_in_half_an_hour_score_83() {
        // 1800 s moving = 0.5 h; 3 brakings → 6 per hour → penalty 35 × 6/12 = 17.5 → 82.5 → 83.
        val tracker = DriverScoreTracker()
        val last = drive(tracker, seconds = 1800, speedKmh = 50.0, limitKmh = 80)
        repeat(3) { tracker.onHarshEvent(HarshEvent.BRAKING) }
        val score = tracker.finish(last)
        assertEquals(3, score.harshBrakings)
        assertEquals(0, score.harshAccelerations)
        assertEquals(0, score.harshCorners)
        assertEquals(83, score.score)
    }

    @Test
    fun three_harsh_corners_count_with_0_7_weight_and_score_88() {
        // 3 corners → 2.1 weighted events → 4.2 per hour → penalty 35 × 4.2/12 = 12.25 → 87.75 → 88.
        val tracker = DriverScoreTracker()
        val last = drive(tracker, seconds = 1800, speedKmh = 50.0, limitKmh = 80)
        repeat(3) { tracker.onHarshEvent(HarshEvent.CORNERING) }
        val score = tracker.finish(last)
        assertEquals(3, score.harshCorners)
        assertEquals(88, score.score)
    }

    @Test
    fun constant_three_kmh_per_second_speed_change_costs_7_5_points() {
        // Speed rises 3 km/h every second → mean |Δspeed|/dt = 3 km/h/s → 15 × (3 − 1) / (5 − 1) = 7.5 → 92.5 → 93.
        val tracker = DriverScoreTracker()
        var t = 0L
        tracker.onFix(t, 30.0, null, 20.0)
        for (i in 1..120) {
            t += 1_000L
            tracker.onFix(t, 30.0 + 3.0 * i, null, 20.0)
        }
        val score = tracker.finish(t)
        assertEquals(120.0, score.movingSeconds, 1e-9)
        assertEquals(93, score.score)
    }

    @Test
    fun maximum_penalties_floor_the_score_at_ten() {
        // The three penalties max out at 40 + 35 + 15 = 90, so the formula's floor is 10.
        // Overspeed: 85/95 km/h with limit 50 + 5 → excess 30/40 → capped at 40.
        // Events: 6 brakings in 0.5 h → 12 per hour → capped at 35.
        // Smoothness: alternating 85/95 each second → mean |Δspeed|/dt = 10 → capped at 15.
        val tracker = DriverScoreTracker()
        var t = 0L
        tracker.onFix(t, 85.0, 50, 20.0)
        for (i in 1..1800) {
            t += 1_000L
            tracker.onFix(t, if (i % 2 == 0) 85.0 else 95.0, 50, 20.0)
        }
        repeat(6) { tracker.onHarshEvent(HarshEvent.BRAKING) }
        val score = tracker.finish(t)
        assertEquals(10, score.score)
        assertEquals('F', score.grade)
    }

    @Test
    fun snapshot_matches_finish_and_does_not_mutate_state() {
        val tracker = DriverScoreTracker()
        val last = drive(tracker, seconds = 600, speedKmh = 60.0, limitKmh = 50)
        tracker.onHarshEvent(HarshEvent.BRAKING)
        tracker.onHarshEvent(HarshEvent.CORNERING)

        val first = tracker.snapshot(last)
        val second = tracker.snapshot(last + 60_000L)
        assertEquals(first, second)
        val finished = tracker.finish(last + 120_000L)
        assertEquals(first, finished)
        assertEquals(first, tracker.snapshot(last + 180_000L))
        // 600 s at 60 (excess 5) with limit 50, 1 braking + 0.7 corner:
        // overspeed 40 × 5/15 = 13.333…; 600 s = 0.1667 h → clamped to 0.25 h → 1.7 / 0.25 = 6.8 per hour
        // → events 35 × 6.8/12 = 19.833…; 100 − 13.333 − 19.833 = 66.833 → 67.
        assertEquals(67, first.score)
    }

    // ---------------------------------------------------------------- grades & worth saving

    @Test
    fun grade_boundaries_match_the_school_scale_with_s_top_tier() {
        assertEquals('S', DriverScoreGrade.gradeFor(100))
        assertEquals('S', DriverScoreGrade.gradeFor(97))
        assertEquals('A', DriverScoreGrade.gradeFor(96))
        assertEquals('A', DriverScoreGrade.gradeFor(90))
        assertEquals('B', DriverScoreGrade.gradeFor(89))
        assertEquals('B', DriverScoreGrade.gradeFor(80))
        assertEquals('C', DriverScoreGrade.gradeFor(79))
        assertEquals('C', DriverScoreGrade.gradeFor(70))
        assertEquals('D', DriverScoreGrade.gradeFor(69))
        assertEquals('D', DriverScoreGrade.gradeFor(60))
        assertEquals('F', DriverScoreGrade.gradeFor(59))
        assertEquals('F', DriverScoreGrade.gradeFor(0))
    }

    @Test
    fun worth_saving_needs_30_seconds_or_300_meters() {
        assertTrue(DriverScoreMath.isWorthSaving(tripScore(movingSeconds = 30.0, distanceMeters = 0.0)))
        assertFalse(DriverScoreMath.isWorthSaving(tripScore(movingSeconds = 20.0, distanceMeters = 200.0)))
        assertTrue(DriverScoreMath.isWorthSaving(tripScore(movingSeconds = 10.0, distanceMeters = 300.0)))
        assertFalse(DriverScoreMath.isWorthSaving(tripScore(movingSeconds = 29.9, distanceMeters = 299.9)))
    }

    // ---------------------------------------------------------------- DriverScoreStats

    private fun parisMs(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0, second: Int = 0): Long =
        Calendar.getInstance(paris).apply {
            clear()
            set(year, month - 1, day, hour, minute, second)
        }.timeInMillis

    private fun trip(
        profileId: String,
        startedAtMs: Long,
        endedAtMs: Long,
        score: Int
    ) = ScoredTrip(
        id = "t-$profileId-$startedAtMs",
        profileId = profileId,
        startedAtMs = startedAtMs,
        endedAtMs = endedAtMs,
        distanceMeters = 1_000.0,
        movingSeconds = 60.0,
        score = score,
        overspeedSeconds = 0.0,
        overspeedExcessKmhSeconds = 0.0,
        harshAccelerations = 0,
        harshBrakings = 0,
        harshCorners = 0
    )

    @Test
    fun compute_all_time_week_and_month_averages_per_profile() {
        val alice = DriverProfile("a", "Alice", 0xFF1E88E5.toInt())
        val bob = DriverProfile("b", "Bob", 0xFFE53935.toInt())
        val now = parisMs(2026, 12, 17, 12) // Thursday 2026-12-17 12:00 Paris
        val today = trip("a", parisMs(2026, 12, 17, 8), parisMs(2026, 12, 17, 9), score = 90)
        val lastWeek = trip("a", parisMs(2026, 12, 10, 8), parisMs(2026, 12, 10, 9), score = 70) // Thu, week of Mon 7 Dec
        val lastMonth = trip("a", parisMs(2026, 11, 20, 8), parisMs(2026, 11, 20, 9), score = 80)

        val stats = DriverScoreStats.compute(
            trips = listOf(today, lastWeek, lastMonth),
            profiles = listOf(alice, bob),
            nowMs = now,
            zone = paris
        )

        assertEquals(2, stats.size)
        val a = stats[0]
        assertEquals("a", a.profileId)
        assertEquals(3, a.tripCount)
        assertEquals(80.0, a.allTimeAverage!!, 1e-9)  // (90 + 70 + 80) / 3
        assertEquals(90.0, a.weekAverage!!, 1e-9)     // week = Mon 14 Dec … Sun 20 Dec → today only
        assertEquals(80.0, a.monthAverage!!, 1e-9)    // December: today + 10 Dec, not 20 Nov
        assertEquals(today.endedAtMs, a.lastTripAtMs)

        val b = stats[1]
        assertEquals("b", b.profileId)
        assertEquals(0, b.tripCount)
        assertNull(b.allTimeAverage)
        assertNull(b.weekAverage)
        assertNull(b.monthAverage)
        assertNull(b.lastTripAtMs)
    }

    @Test
    fun week_window_keeps_sunday_and_opens_on_monday_midnight() {
        val alice = DriverProfile("a", "Alice", 0xFF1E88E5.toInt())
        // Sunday 2026-12-20 12:00 Paris: the current week runs Mon 14 Dec 00:00 → Sun 20 Dec.
        val now = parisMs(2026, 12, 20, 12)
        val prevSunday = trip("a", parisMs(2026, 12, 13, 23, 59, 59), parisMs(2026, 12, 13, 23, 59, 59), score = 50)
        val mondayMidnight = trip("a", parisMs(2026, 12, 14, 0), parisMs(2026, 12, 14, 0, 30), score = 70)
        val sunday = trip("a", parisMs(2026, 12, 20, 10), parisMs(2026, 12, 20, 11), score = 90)

        val stats = DriverScoreStats.compute(
            trips = listOf(prevSunday, mondayMidnight, sunday),
            profiles = listOf(alice),
            nowMs = now,
            zone = paris
        ).single()

        assertEquals(3, stats.tripCount)
        assertEquals(70.0, stats.allTimeAverage!!, 1e-9) // (50 + 70 + 90) / 3
        assertEquals(80.0, stats.weekAverage!!, 1e-9)    // 70 + 90; Sunday 13 Dec is the previous week
        assertEquals(70.0, stats.monthAverage!!, 1e-9)   // all three are in December
    }

    @Test
    fun monday_midnight_belongs_to_the_new_week() {
        val alice = DriverProfile("a", "Alice", 0xFF1E88E5.toInt())
        // Monday 2026-12-21 12:00 Paris: the current week started Monday 2026-12-21 00:00.
        val now = parisMs(2026, 12, 21, 12)
        val sunday = trip("a", parisMs(2026, 12, 20, 23), parisMs(2026, 12, 20, 23, 30), score = 40)
        val mondayMidnight = trip("a", parisMs(2026, 12, 21, 0), parisMs(2026, 12, 21, 0, 30), score = 80)
        val sundayLate = trip("a", parisMs(2026, 12, 20, 23, 59, 59), parisMs(2026, 12, 20, 23, 59, 59), score = 60)

        val stats = DriverScoreStats.compute(
            trips = listOf(sunday, mondayMidnight, sundayLate),
            profiles = listOf(alice),
            nowMs = now,
            zone = paris
        ).single()

        assertEquals(80.0, stats.weekAverage!!, 1e-9)   // Monday 00:00 is in, Sunday 23:59:59 is not
        assertEquals(60.0, stats.monthAverage!!, 1e-9)  // (40 + 80 + 60) / 3, all in December
    }

    @Test
    fun ranked_orders_by_average_then_trip_count_then_name_with_nulls_last() {
        val profiles = listOf(
            DriverProfile("a", "Alice", 0),
            DriverProfile("b", "Bob", 0),
            DriverProfile("c", "Chloe", 0),
            DriverProfile("d", "Dave", 0),
            DriverProfile("e", "Eve", 0),
            DriverProfile("f", "Frank", 0)
        )
        val stats = listOf(
            DriverProfileStats("a", 2, 80.0, null, null, null),
            DriverProfileStats("b", 0, null, null, null, null),
            DriverProfileStats("c", 3, 80.0, null, null, null),
            DriverProfileStats("d", 1, 90.0, null, null, null),
            DriverProfileStats("e", 2, 80.0, null, null, null),
            DriverProfileStats("f", 0, null, null, null, null)
        )

        val order = DriverScoreStats.ranked(stats, profiles).map { it.profileId }

        // Dave 90 > Chloe 80 (3 trips) > Alice 80 (2 trips, "Alice") > Eve 80 (2 trips, "Eve") > nulls "Bob" < "Frank".
        assertEquals(listOf("d", "c", "a", "e", "b", "f"), order)
    }
}
