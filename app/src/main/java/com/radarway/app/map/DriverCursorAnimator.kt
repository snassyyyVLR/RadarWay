package com.radarway.app.map

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import kotlin.math.abs

/**
 * Snapshot of the animated driver cursor at a point in time.
 *
 * @property headingDeg degrees clockwise from true north in [0, 360), or `null` when no heading has
 * ever been known (the arrow then stays north-up).
 * @property isMoving true while a position or heading animation is still in flight (including
 * dead-reckoning extrapolation between fixes).
 * @property hasPosition false before the first fix has been supplied; [lat]/[lon] are then 0.0.
 */
data class CursorState(
    val lat: Double,
    val lon: Double,
    val headingDeg: Double?,
    val isMoving: Boolean,
    val hasPosition: Boolean = true
) {
    val latLon: LatLon get() = LatLon(lat, lon)
}

/**
 * Turns raw GPS fixes into a continuous, dead-reckoned cursor path.
 *
 * GPS delivers a fix about once a second. A fix-to-fix ease that starts and stops at zero velocity
 * (smoothstep) makes the cursor visibly stop at every fix and wait for the next one. Instead this
 * class models the cursor as a constant-velocity particle:
 *
 *  - **constant-velocity glide**: each fix starts a *linear* segment from the cursor's current
 *    interpolated position at the fix time to the new target. The segment duration is the observed
 *    fix cadence, so the cursor keeps the same velocity when the next fix arrives (it starts the
 *    next segment from the exact interpolated position — no stop, no backwards jump);
 *  - **dead reckoning**: if the next fix is late, the cursor keeps moving past the last target
 *    along the last known heading at the last known speed, then tapers linearly to a stop over the
 *    tail of [MAX_EXTRAPOLATION_MS] and stays put until a fix arrives;
 *  - **jitter suppression**: fixes within [STATIONARY_EPSILON_M] of the current position do not
 *    move the cursor; jumps over [SNAP_DISTANCE_M] teleport instantly;
 *  - **heading**: shortest-arc easing over [HEADING_EASE_MS] (see [ease]), restarting from the
 *    current interpolated heading when a new heading arrives mid-ease.
 *
 * It is deliberately:
 *  - **pure**: no Android, no clocks, no threads. Time is always passed in by the caller, so the
 *    same class runs on the main thread in the app and in plain JVM unit tests;
 *  - **deterministic**: [sample] is a pure function of `nowMs` and the events received so far and
 *    never mutates state.
 *
 * All methods are expected to be called from one thread (the main thread in the app).
 */
class DriverCursorAnimator(
    initial: LatLon? = null,
    initialHeading: Double? = null,
    private val minDurationMs: Long = 180L,
    private val maxDurationMs: Long = 900L
) {
    companion object {
        /** Assumed speed used to derive a segment duration from a distance: 30 m/s ≈ 108 km/h. */
        const val ASSUMED_SPEED_MPS: Double = 30.0

        /** Fixes closer than this are treated as "stopped": heading may still ease, position does not move. */
        const val STATIONARY_EPSILON_M: Double = 0.75

        /** Fixes further than this (metres) are a jump: the cursor snaps instead of animating. */
        const val SNAP_DISTANCE_M: Double = 5_000.0

        /** Fixes further than this (metres) always take the longest animation. */
        const val LONG_JUMP_M: Double = 200.0

        /** Duration of the heading-only ease used while stationary or when only the compass changes. */
        const val HEADING_EASE_MS: Long = 250L

        /** Maximum time (ms) the cursor keeps dead-reckoning past the end of the last segment. */
        const val MAX_EXTRAPOLATION_MS: Long = 2_500L

        /** Length (ms) of the linear speed taper at the end of the dead-reckoning window. */
        const val EXTRAPOLATION_TAPER_MS: Long = 800L

        /** Speeds above this (m/s, ≈ 162 km/h) are implausible for a car and are clamped/ignored. */
        const val MAX_PLAUSIBLE_SPEED_MPS: Double = 45.0

        /** Implied fix-to-fix speeds above this (m/s) are treated like a far jump: longest duration. */
        const val IMPLAUSIBLE_SPEED_MPS: Double = 50.0

        /** Floor for the speed used to derive a fallback duration from a distance (m/s). */
        const val MIN_DURATION_SPEED_MPS: Double = 5.0

        /** Minimum fallback duration (ms) when no previous fix timestamp is known. */
        const val MIN_SEGMENT_MS: Long = 300L

        /** Heading changes smaller than this (degrees) snap instead of easing. */
        private const val HEADING_EPS_DEG = 0.05

        /** smoothstep: 3t² − 2t³, clamped to [0, 1]; monotonic, zero slope at both ends. */
        fun ease(t: Double): Double {
            val c = t.coerceIn(0.0, 1.0)
            return c * c * (3.0 - 2.0 * c)
        }
    }

    // --- position segment -----------------------------------------------------------------
    private var segFrom: LatLon? = initial
    private var segTo: LatLon? = initial
    private var segStartMs: Long = 0L
    private var segDurationMs: Long = 0L

    /** Travel bearing of the current segment; fallback direction for extrapolation when heading is null. */
    private var segBearingDeg: Double? = null

    /** Speed (m/s, 0..[MAX_PLAUSIBLE_SPEED_MPS]) used to dead-reckon past the segment end. */
    private var extrapolationSpeedMps: Double = 0.0

    // --- heading segment ------------------------------------------------------------------
    private var headFrom: Double? = initialHeading?.takeIf { it.isFinite() }?.let { Geo.normalizeDeg(it) }
    private var headTo: Double? = headFrom
    private var headStartMs: Long = 0L
    private var headDurationMs: Long = 0L

    /** Timestamp of the last event seen, used as the default "now" for [setHeadingOnly]. */
    private var lastEventMs: Long = 0L

    /** Timestamp of the previous fix, used to measure the fix cadence. Null before the first fix. */
    private var lastFixMs: Long? = null

    /** Latest target position (where the cursor is heading), or null before the first fix. */
    val currentTarget: LatLon? get() = segTo

    /** Latest target heading, or null when never known. */
    val currentHeading: Double? get() = headTo

    /** True before the first fix has been supplied. */
    val hasPosition: Boolean get() = segTo != null

    /**
     * Feed a new fix (compatibility overload, no reported speed).
     *
     * @param target raw fix position.
     * @param headingDeg compass heading for the fix, or `null` when the fix has no bearing (the
     *   previous heading target is kept and the cursor keeps pointing where it pointed).
     * @param timestampMs fix time; must use the same clock as the `nowMs` passed to [sample].
     */
    fun onFix(target: LatLon, headingDeg: Double?, timestampMs: Long) {
        onFix(target, headingDeg, null, timestampMs)
    }

    /**
     * Feed a new fix.
     *
     * @param target raw fix position.
     * @param headingDeg compass heading for the fix, or `null` when the fix has no bearing (the
     *   previous heading target is kept and the cursor keeps pointing where it pointed).
     * @param speedMps reported ground speed in m/s, or `null`. A plausible value (0..45 m/s) is used
     *   as the dead-reckoning speed; otherwise the segment's implied speed is used.
     * @param timestampMs fix time; must use the same clock as the `nowMs` passed to [sample].
     */
    fun onFix(target: LatLon, headingDeg: Double?, speedMps: Double?, timestampMs: Long) {
        lastEventMs = timestampMs
        val previousFixMs = lastFixMs
        lastFixMs = timestampMs

        val heading = headingDeg?.takeIf { it.isFinite() }?.let { Geo.normalizeDeg(it) }
        val reportedSpeed = speedMps?.takeIf { it.isFinite() && it in 0.0..MAX_PLAUSIBLE_SPEED_MPS }

        if (segFrom == null || segTo == null) {
            // First fix: position instantly, nothing to animate from.
            segFrom = target
            segTo = target
            segStartMs = timestampMs
            segDurationMs = 0L
            segBearingDeg = null
            extrapolationSpeedMps = 0.0
            if (heading != null) snapHeading(heading, timestampMs)
            return
        }

        // Where is the cursor right now, at the instant this fix arrived?
        val startPos = positionAt(timestampMs)
        val startHeading = headingAt(timestampMs)
        val distance = Geo.distanceMeters(startPos, target)
        val observedMs = previousFixMs?.let { timestampMs - it }?.takeIf { it > 0L }

        if (distance > SNAP_DISTANCE_M) {
            // Teleport (tunnel exit, restored session, mock jump): snap instantly, do not smear.
            segFrom = target
            segTo = target
            segStartMs = timestampMs
            segDurationMs = 0L
            segBearingDeg = null
            extrapolationSpeedMps = 0.0
            if (heading != null) snapHeading(heading, timestampMs)
            return
        }

        if (distance <= STATIONARY_EPSILON_M) {
            // GPS jitter while stopped: hold the cursor where it is, no fake segment, no extrapolation.
            segFrom = startPos
            segTo = startPos
            segStartMs = timestampMs
            segDurationMs = 0L
            segBearingDeg = null
            extrapolationSpeedMps = 0.0
        } else {
            // Constant-velocity glide from the current interpolated position to the new target.
            val durationMs = segmentDurationMs(distance, observedMs, reportedSpeed)
            segFrom = startPos
            segTo = target
            segStartMs = timestampMs
            segDurationMs = durationMs
            segBearingDeg = Geo.bearingDeg(startPos, target)
            val impliedSpeed = distance / (durationMs / 1000.0)
            extrapolationSpeedMps = (reportedSpeed ?: impliedSpeed).coerceIn(0.0, MAX_PLAUSIBLE_SPEED_MPS)
        }

        if (heading != null) {
            easeHeading(startHeading, heading, timestampMs)
        }
    }

    /**
     * Change only the compass heading (no new position), easing over [HEADING_EASE_MS]. Useful when
     * the device reports a bearing change while the driver is stationary.
     */
    fun setHeadingOnly(headingDeg: Double?, nowMs: Long = lastEventMs) {
        lastEventMs = nowMs
        val target = headingDeg?.takeIf { it.isFinite() }?.let { Geo.normalizeDeg(it) } ?: return
        easeHeading(headingAt(nowMs), target, nowMs)
    }

    /** Sample the cursor at [nowMs]. Pure in [nowMs]; never mutates state. */
    fun sample(nowMs: Long): CursorState {
        if (segTo == null) {
            return CursorState(0.0, 0.0, headingAt(nowMs), isMoving = false, hasPosition = false)
        }
        val position = positionAt(nowMs)
        val heading = headingAt(nowMs)
        return CursorState(position.lat, position.lon, heading, isMovingAt(nowMs), hasPosition = true)
    }

    /**
     * Interpolated (then extrapolated) position at [nowMs]. Does not change any state.
     *
     * Inside the segment the motion is linear in time (constant velocity). Past the segment end
     * the cursor dead-reckons along the last heading, tapering to a stop at [MAX_EXTRAPOLATION_MS].
     */
    fun positionAt(nowMs: Long): LatLon {
        val from = segFrom ?: return LatLon(0.0, 0.0)
        val to = segTo ?: return from
        val elapsed = nowMs - segStartMs
        if (elapsed <= 0L) return from
        if (segDurationMs > 0L && elapsed < segDurationMs) {
            return Geo.lerp(from, to, elapsed.toDouble() / segDurationMs.toDouble())
        }
        return extrapolate(to, nowMs)
    }

    /** Interpolated heading at [nowMs], or null when never known. */
    fun headingAt(nowMs: Long): Double? {
        val to = headTo ?: return null
        val from = headFrom ?: return to
        if (headDurationMs <= 0L) return to
        val elapsed = nowMs - headStartMs
        if (elapsed <= 0L) return from
        if (elapsed >= headDurationMs) return to
        return Geo.lerpAngle(from, to, ease(elapsed.toDouble() / headDurationMs.toDouble()))
    }

    /** True while a segment, an extrapolation or a heading ease is still in flight at [nowMs]. */
    fun isMovingAt(nowMs: Long): Boolean = positionMovingAt(nowMs) || headingMovingAt(nowMs)

    // --- internals -------------------------------------------------------------------------

    private fun positionMovingAt(nowMs: Long): Boolean {
        if (segTo == null) return false
        val elapsed = nowMs - segStartMs
        if (elapsed < 0L) return false
        if (segDurationMs > 0L && elapsed < segDurationMs) return true
        if (extrapolationSpeedMps <= 0.0) return false
        val extElapsed = nowMs - (segStartMs + segDurationMs)
        return extElapsed in 0L until MAX_EXTRAPOLATION_MS
    }

    private fun headingMovingAt(nowMs: Long): Boolean {
        if (headDurationMs <= 0L) return false
        val elapsed = nowMs - headStartMs
        return elapsed in 0L until headDurationMs
    }

    /** Dead-reckon past the segment end [base] at the last known speed along the last heading. */
    private fun extrapolate(base: LatLon, nowMs: Long): LatLon {
        val speed = extrapolationSpeedMps
        if (speed <= 0.0) return base
        val endMs = segStartMs + segDurationMs
        val extElapsed = nowMs - endMs
        if (extElapsed <= 0L) return base
        val seconds = extrapolationSeconds(extElapsed)
        if (seconds <= 0.0) return base
        val bearing = headTo ?: segBearingDeg ?: return base
        return Geo.destination(base, bearing, speed * seconds)
    }

    /**
     * Effective travel time (seconds) covered by [dtMs] of dead-reckoning: full speed until the
     * taper starts, then linearly down to zero at [MAX_EXTRAPOLATION_MS] (integrated exactly).
     */
    private fun extrapolationSeconds(dtMs: Long): Double {
        val dt = dtMs.coerceIn(0L, MAX_EXTRAPOLATION_MS).toDouble() / 1000.0
        val maxS = MAX_EXTRAPOLATION_MS.toDouble() / 1000.0
        val taperS = EXTRAPOLATION_TAPER_MS.coerceIn(0L, MAX_EXTRAPOLATION_MS).toDouble() / 1000.0
        val straightS = maxS - taperS
        if (dt <= straightS) return dt
        if (taperS <= 0.0) return straightS
        val u = (dt - straightS).coerceIn(0.0, taperS)
        // Integral of (1 - u/taperS) du from 0 to u = u - u² / (2·taperS).
        return straightS + (u - u * u / (2.0 * taperS))
    }

    private fun snapHeading(heading: Double, timestampMs: Long) {
        headFrom = heading
        headTo = heading
        headStartMs = timestampMs
        headDurationMs = 0L
    }

    /** Ease from the current interpolated [startHeading] to [target] over [HEADING_EASE_MS]. */
    private fun easeHeading(startHeading: Double?, target: Double, timestampMs: Long) {
        if (startHeading == null || abs(Geo.angleDeltaDeg(startHeading, target)) < HEADING_EPS_DEG) {
            snapHeading(target, timestampMs)
            return
        }
        headFrom = startHeading
        headTo = target
        headStartMs = timestampMs
        headDurationMs = HEADING_EASE_MS
    }

    /**
     * Segment duration:
     *  - far jumps (> [LONG_JUMP_M]) or implausible implied speeds (> [IMPLAUSIBLE_SPEED_MPS])
     *    take [maxDurationMs];
     *  - otherwise the observed fix cadence clamped to [minDurationMs, maxDurationMs];
     *  - with no previous fix timestamp, a distance/speed estimate (at least 300 ms).
     */
    private fun segmentDurationMs(distanceMeters: Double, observedMs: Long?, speedMps: Double?): Long {
        val impliedByCadence = observedMs?.let {
            if (it > 0L) distanceMeters / (it / 1000.0) else null
        }
        if (distanceMeters > LONG_JUMP_M ||
            (impliedByCadence != null && impliedByCadence > IMPLAUSIBLE_SPEED_MPS)
        ) {
            return maxDurationMs
        }
        if (observedMs != null) {
            return observedMs.coerceIn(minDurationMs, maxDurationMs)
        }
        val speed = (speedMps ?: ASSUMED_SPEED_MPS).coerceAtLeast(MIN_DURATION_SPEED_MPS)
        val rawMs = distanceMeters / speed * 1000.0
        val clamped = rawMs.coerceIn(minDurationMs.toDouble(), maxDurationMs.toDouble())
        return maxOf(clamped.toLong(), minOf(MIN_SEGMENT_MS, maxDurationMs))
            .coerceIn(minDurationMs, maxDurationMs)
    }
}
