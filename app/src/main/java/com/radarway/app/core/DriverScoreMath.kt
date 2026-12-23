package com.radarway.app.core

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Constants and pure helpers of the Driver Score maths.
 *
 * The score starts at 100 and subtracts three capped penalties (at most 40 + 35 + 15 = 90 points,
 * so the floor of the formula is 10; the final clamp to 0..100 only guards the range):
 *
 * - **Overspeed** (max [OVERSPEED_MAX_PENALTY]): time-weighted excess above `limit + tolerance`,
 *   `Σ(excess km/h × seconds) / (OVERSPEED_FULL_EXCESS_KMH × moving seconds)`. It is not binary:
 *   the full 15 km/h over for the whole trip costs 40 points, 5 km/h over costs a third of that,
 *   and a short burst is proportional to its duration.
 * - **Harsh events** (max [EVENT_MAX_PENALTY]): weighted events per moving hour — accelerations
 *   and brakings count 1, corners [CORNER_EVENT_WEIGHT] — full penalty at [EVENT_FULL_PER_HOUR],
 *   with at least [EVENT_MIN_HOURS] of exposure so a short trip with one event is not crushed.
 * - **Smoothness** (max [SMOOTHNESS_MAX_PENALTY]): mean `|Δspeed| / dt` between consecutive
 *   fixes (km/h per second), free up to [SMOOTHNESS_FREE_KMH_PER_S], full penalty at
 *   [SMOOTHNESS_FULL_KMH_PER_S].
 *
 * An unknown speed, an unknown or non-positive limit, and a fix gap longer than [MAX_FIX_GAP_MS]
 * never add a penalty.
 */
object DriverScoreMath {
    const val DEFAULT_TOLERANCE_KMH: Int = 5
    /** Speed above which the vehicle counts as moving (seconds, distance, smoothness). */
    const val MOVING_KMH: Double = 20.0
    /** Fix gaps longer than this are ignored for time-weighted accumulations (app paused / GPS lost). */
    const val MAX_FIX_GAP_MS: Long = 5_000L
    const val MIN_TRIP_SECONDS: Double = 30.0
    const val MIN_TRIP_METERS: Double = 300.0
    const val OVERSPEED_MAX_PENALTY: Double = 40.0
    const val OVERSPEED_FULL_EXCESS_KMH: Double = 15.0
    const val EVENT_MAX_PENALTY: Double = 35.0
    const val EVENT_FULL_PER_HOUR: Double = 12.0
    const val EVENT_MIN_HOURS: Double = 0.25
    const val CORNER_EVENT_WEIGHT: Double = 0.7
    const val SMOOTHNESS_MAX_PENALTY: Double = 15.0
    const val SMOOTHNESS_FREE_KMH_PER_S: Double = 1.0
    const val SMOOTHNESS_FULL_KMH_PER_S: Double = 5.0

    /** A trip is worth saving once it moved for >= 30 s or covered >= 300 m. */
    fun isWorthSaving(score: TripScore): Boolean =
        score.movingSeconds >= MIN_TRIP_SECONDS || score.distanceMeters >= MIN_TRIP_METERS
}

/**
 * Pure accumulator for ONE scored trip. Fed with location fixes (about 1 Hz) and harsh events
 * from [HarshEventDetector]; produces the [TripScore].
 *
 * Each fix after the first anchor covers the interval since the previous fix (`dt`). A fix with a
 * non-increasing timestamp is ignored, and a gap longer than [DriverScoreMath.MAX_FIX_GAP_MS] is
 * treated as a pause: it adds no time, distance, overspeed or smoothness and forgets the previous
 * speed, so no speed-change pair spans the gap. Time-weighted quantities (moving, overspeed,
 * smoothness) use the *current* fix's speed for the whole interval.
 *
 * Score (same formula for [snapshot] and [finish], computed from the accumulators only):
 *
 * ```
 * overspeedPenalty   = 40 × min(1, Σ(excess km/h × s) / (15 × max(1, movingSeconds)))
 * eventsPerHour      = (accel + braking + 0.7 × corners) / max(0.25, movingSeconds / 3600)
 * eventPenalty       = 35 × min(1, eventsPerHour / 12)
 * meanSpeedChange    = Σ|Δspeed| / Σdt over consecutive valid pairs with dt <= 2.5 s
 * smoothnessPenalty  = 15 × min(1, max(0, meanSpeedChange − 1) / 4)
 * score              = round(100 − overspeedPenalty − eventPenalty − smoothnessPenalty), clamped 0..100
 * ```
 *
 * Overspeed is measured as the excess over `limit + tolerance` weighted by time, not as a binary
 * "over the limit" flag. Unknown speed, unknown/non-positive limit, non-finite or negative inputs
 * never add a penalty.
 */
class DriverScoreTracker(private val toleranceKmh: Int = DriverScoreMath.DEFAULT_TOLERANCE_KMH) {

    private var lastMs: Long? = null
    private var lastSpeedKmh: Double? = null

    private var distanceMeters: Double = 0.0
    private var movingSeconds: Double = 0.0
    private var overspeedSeconds: Double = 0.0
    private var overspeedExcessKmhSeconds: Double = 0.0
    private var speedChangeSum: Double = 0.0
    private var speedChangeSeconds: Double = 0.0
    private var harshAccelerations: Int = 0
    private var harshBrakings: Int = 0
    private var harshCorners: Int = 0

    /**
     * Feeds one location fix. [speedKmh] and [limitKmh] may be null (unknown).
     * [distanceDeltaMeters] is the distance since the previous fix.
     *
     * The first fix only anchors the trip (no time, no distance). A null, non-finite or negative
     * speed is treated as unknown; a null or non-positive limit disables the overspeed check for
     * this fix. Distance is added only when finite and >= 0, capped at 2000 m per fix.
     */
    fun onFix(nowMs: Long, speedKmh: Double?, limitKmh: Int?, distanceDeltaMeters: Double) {
        val validSpeed = speedKmh?.takeIf { it.isFinite() && it >= 0.0 }
        val anchorMs = lastMs
        if (anchorMs == null) {
            lastMs = nowMs
            lastSpeedKmh = validSpeed
            return
        }
        val dtMs = nowMs - anchorMs
        if (dtMs <= 0L) return
        lastMs = nowMs
        if (dtMs > DriverScoreMath.MAX_FIX_GAP_MS) {
            // Pause / GPS loss: no time, distance or penalty, and no speed-change pair across it.
            lastSpeedKmh = null
            return
        }
        val dt = dtMs / 1000.0

        if (distanceDeltaMeters.isFinite() && distanceDeltaMeters >= 0.0) {
            distanceMeters += min(distanceDeltaMeters, 2000.0)
        }

        if (validSpeed != null && validSpeed > DriverScoreMath.MOVING_KMH) {
            movingSeconds += dt
        }

        val previousSpeed = lastSpeedKmh
        if (validSpeed != null && previousSpeed != null && dt <= 2.5) {
            speedChangeSum += abs(validSpeed - previousSpeed) / dt
            speedChangeSeconds += dt
        }
        lastSpeedKmh = validSpeed

        if (validSpeed != null && limitKmh != null && limitKmh > 0) {
            val excess = validSpeed - (limitKmh + toleranceKmh)
            if (excess > 0.0) {
                overspeedSeconds += dt
                overspeedExcessKmhSeconds += excess * dt
            }
        }
    }

    /** Counts one harsh event (ACCELERATION → accelerations, BRAKING → brakings, CORNERING → corners). */
    fun onHarshEvent(type: HarshEvent) {
        when (type) {
            HarshEvent.ACCELERATION -> harshAccelerations++
            HarshEvent.BRAKING -> harshBrakings++
            HarshEvent.CORNERING -> harshCorners++
        }
    }

    /**
     * Live score of the trip so far (same formula as [finish]). Does not mutate the accumulators;
     * [nowMs] is the caller's clock and is not part of the pure formula.
     */
    @Suppress("UNUSED_PARAMETER")
    fun snapshot(nowMs: Long): TripScore = currentScore()

    /**
     * Final score of the trip. Does not mutate the accumulators either: calling it twice, or
     * calling [snapshot] afterwards with the same state, returns the same [TripScore].
     */
    @Suppress("UNUSED_PARAMETER")
    fun finish(nowMs: Long): TripScore = currentScore()

    private fun currentScore(): TripScore {
        val overspeedPenalty = DriverScoreMath.OVERSPEED_MAX_PENALTY * min(
            1.0,
            overspeedExcessKmhSeconds /
                (DriverScoreMath.OVERSPEED_FULL_EXCESS_KMH * max(1.0, movingSeconds))
        )

        val weightedEvents = harshAccelerations + harshBrakings +
            DriverScoreMath.CORNER_EVENT_WEIGHT * harshCorners
        val hours = max(DriverScoreMath.EVENT_MIN_HOURS, movingSeconds / 3600.0)
        val eventsPerHour = weightedEvents / hours
        val eventPenalty = DriverScoreMath.EVENT_MAX_PENALTY *
            min(1.0, eventsPerHour / DriverScoreMath.EVENT_FULL_PER_HOUR)

        val meanSpeedChange = if (speedChangeSeconds > 0.0) speedChangeSum / speedChangeSeconds else 0.0
        val smoothnessPenalty = DriverScoreMath.SMOOTHNESS_MAX_PENALTY * min(
            1.0,
            max(0.0, meanSpeedChange - DriverScoreMath.SMOOTHNESS_FREE_KMH_PER_S) /
                (DriverScoreMath.SMOOTHNESS_FULL_KMH_PER_S - DriverScoreMath.SMOOTHNESS_FREE_KMH_PER_S)
        )

        val score = (100.0 - overspeedPenalty - eventPenalty - smoothnessPenalty)
            .roundToInt()
            .coerceIn(0, 100)

        return TripScore(
            score = score,
            distanceMeters = distanceMeters,
            movingSeconds = movingSeconds,
            overspeedSeconds = overspeedSeconds,
            overspeedExcessKmhSeconds = overspeedExcessKmhSeconds,
            harshAccelerations = harshAccelerations,
            harshBrakings = harshBrakings,
            harshCorners = harshCorners
        )
    }
}

/**
 * Pure per-profile aggregates (all-time / this week / this month) and leaderboard order.
 *
 * Week = calendar week starting Monday 00:00:00.000 local time in [compute]'s `zone`; month =
 * calendar month starting on day 1 00:00:00.000 local time. A trip belongs to a window when its
 * `startedAtMs` lies between the window start and `nowMs` (inclusive).
 */
object DriverScoreStats {

    /** One [DriverProfileStats] per profile, in the order of [profiles]. */
    fun compute(
        trips: List<ScoredTrip>,
        profiles: List<DriverProfile>,
        nowMs: Long,
        zone: TimeZone = TimeZone.getDefault()
    ): List<DriverProfileStats> {
        val weekStartMs = weekStartMs(nowMs, zone)
        val monthStartMs = monthStartMs(nowMs, zone)
        val tripsByProfile = trips.groupBy { it.profileId }
        return profiles.map { profile ->
            val mine = tripsByProfile[profile.id].orEmpty()
            DriverProfileStats(
                profileId = profile.id,
                tripCount = mine.size,
                allTimeAverage = averageOrNull(mine.map { it.score.toDouble() }),
                weekAverage = averageOrNull(
                    mine.filter { it.startedAtMs >= weekStartMs && it.startedAtMs <= nowMs }
                        .map { it.score.toDouble() }
                ),
                monthAverage = averageOrNull(
                    mine.filter { it.startedAtMs >= monthStartMs && it.startedAtMs <= nowMs }
                        .map { it.score.toDouble() }
                ),
                lastTripAtMs = mine.maxOfOrNull { it.endedAtMs }
            )
        }
    }

    /**
     * Leaderboard order: all-time average descending (profiles with no trips last), then trip
     * count descending, then profile name ascending (profile id as a final deterministic tie-break).
     */
    fun ranked(stats: List<DriverProfileStats>, profiles: List<DriverProfile>): List<DriverProfileStats> {
        val namesById = profiles.associate { it.id to it.name }
        return stats.sortedWith(
            compareBy<DriverProfileStats> { it.allTimeAverage == null }
                .thenByDescending { it.allTimeAverage ?: 0.0 }
                .thenByDescending { it.tripCount }
                .thenBy { namesById[it.profileId].orEmpty() }
                .thenBy { it.profileId }
        )
    }

    private fun averageOrNull(scores: List<Double>): Double? =
        if (scores.isEmpty()) null else scores.sum() / scores.size

    /** Monday 00:00:00.000 local time of the calendar week containing [nowMs], in [zone]. */
    private fun weekStartMs(nowMs: Long, zone: TimeZone): Long {
        val calendar = Calendar.getInstance(zone)
        calendar.timeInMillis = nowMs
        // Calendar: Sunday = 1, Monday = 2 … Saturday = 7 → days since Monday = (dayOfWeek + 5) % 7.
        val daysSinceMonday = (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7
        calendar.add(Calendar.DAY_OF_MONTH, -daysSinceMonday)
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    /** Day 1 00:00:00.000 local time of the calendar month containing [nowMs], in [zone]. */
    private fun monthStartMs(nowMs: Long, zone: TimeZone): Long {
        val calendar = Calendar.getInstance(zone)
        calendar.timeInMillis = nowMs
        calendar.set(Calendar.DAY_OF_MONTH, 1)
        calendar.set(Calendar.HOUR_OF_DAY, 0)
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }
}
