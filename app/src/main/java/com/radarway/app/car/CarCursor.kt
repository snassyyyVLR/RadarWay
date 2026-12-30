package com.radarway.app.car

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** The animated car pose drawn on the car map: cursor position, heading and speed. */
data class CarPose(
    val position: LatLon?,
    val headingDeg: Double,
    val speedMps: Double?
)

/** Closest point of a route polyline found by [RouteTrack.nearest]. */
data class RouteSnap(
    /** Vertex index of the segment start the snap lies on. */
    val index: Int,
    /** Distance along the route from the first point, in metres. */
    val arcMeters: Double,
    /** The snapped point on the polyline. */
    val point: LatLon,
    /** Distance from the query point to [point], in metres. */
    val distanceMeters: Double
)

/**
 * Arc-length model of a route polyline: nearest-point snapping, point and tangent at a distance
 * along the route. Pure Kotlin (no Android, no clock), unit-tested in `CarCursorTest`.
 */
class RouteTrack(val points: List<LatLon>) {

    /** cumulative[i] = distance from points[0] to points[i]. */
    private val cumulative: DoubleArray
    val lengthMeters: Double

    init {
        val n = points.size
        cumulative = DoubleArray(n)
        var sum = 0.0
        for (i in 1 until n) {
            sum += Geo.distanceMeters(points[i - 1], points[i])
            cumulative[i] = sum
        }
        lengthMeters = sum
    }

    val isEmpty: Boolean get() = points.size < 2 || lengthMeters <= 0.0

    /**
     * Closest point on the route to [point], scanning the vertices [fromIndex]..[fromIndex] +
     * [window] and refining onto the two adjacent segments. Returns null for a degenerate route.
     */
    fun nearest(point: LatLon, fromIndex: Int = 0, window: Int = 120): RouteSnap? {
        if (points.isEmpty()) return null
        val start = (fromIndex - 20).coerceIn(0, points.size - 1)
        val end = min(points.size - 1, max(start, fromIndex) + window)
        var bestVertex = start
        var bestD = Double.MAX_VALUE
        for (i in start..end) {
            val d = Geo.distanceMeters(point, points[i])
            if (d < bestD) {
                bestD = d
                bestVertex = i
            }
        }
        if (points.size == 1) {
            return RouteSnap(0, 0.0, points[0], bestD)
        }
        var bestSnap: RouteSnap? = null
        for (seg in intArrayOf(bestVertex - 1, bestVertex)) {
            if (seg < 0 || seg >= points.size - 1) continue
            val (t, snapped, d) = projectOnSegment(point, points[seg], points[seg + 1])
            val arc = cumulative[seg] + t * (cumulative[seg + 1] - cumulative[seg])
            if (bestSnap == null || d < bestSnap!!.distanceMeters) {
                bestSnap = RouteSnap(seg, arc, snapped, d)
            }
        }
        return bestSnap
    }

    /** Point at [arcMeters] along the route (clamped to the route ends). */
    fun pointAt(arcMeters: Double): LatLon {
        if (points.isEmpty()) return LatLon(0.0, 0.0)
        if (points.size == 1) return points[0]
        val s = arcMeters.coerceIn(0.0, lengthMeters)
        val seg = segmentAt(s)
        val segLen = cumulative[seg + 1] - cumulative[seg]
        val t = if (segLen <= 1e-9) 0.0 else ((s - cumulative[seg]) / segLen).coerceIn(0.0, 1.0)
        return Geo.lerp(points[seg], points[seg + 1], t)
    }

    /**
     * Tangent heading at [arcMeters] (degrees clockwise from north), averaged over
     * ±[spanMeters] of route so corners turn smoothly instead of snapping by the full angle at
     * a vertex.
     */
    fun bearingAt(arcMeters: Double, spanMeters: Double = 5.0): Double {
        if (isEmpty) return 0.0
        val s = arcMeters.coerceIn(0.0, lengthMeters)
        val span = spanMeters.coerceAtLeast(0.5)
        val a = pointAt((s - span).coerceAtLeast(0.0))
        val b = pointAt((s + span).coerceAtMost(lengthMeters))
        if (Geo.distanceMeters(a, b) < 0.5) {
            val seg = segmentAt(s)
            return Geo.bearingDeg(points[seg], points[seg + 1])
        }
        return Geo.bearingDeg(a, b)
    }

    private fun segmentAt(s: Double): Int {
        var lo = 0
        var hi = points.size - 2
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (cumulative[mid] <= s) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** Projects [p] onto segment [a]→[b] in a local equirectangular frame around [p]. */
    private fun projectOnSegment(p: LatLon, a: LatLon, b: LatLon): Triple<Double, LatLon, Double> {
        val cosLat = cos(Math.toRadians(p.lat))
        val ax = (a.lon - p.lon) * cosLat * CarProjection.METERS_PER_DEG_LAT
        val ay = (a.lat - p.lat) * CarProjection.METERS_PER_DEG_LAT
        val bx = (b.lon - p.lon) * cosLat * CarProjection.METERS_PER_DEG_LAT
        val by = (b.lat - p.lat) * CarProjection.METERS_PER_DEG_LAT
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 <= 1e-9) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
        val cx = ax + dx * t
        val cy = ay + dy * t
        val snapped = LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
        return Triple(t, snapped, kotlin.math.sqrt(cx * cx + cy * cy))
    }
}

/**
 * Turns the car's 1 Hz GPS fixes into a continuous, dead-reckoned pose for the car map surface.
 *
 * - **On a route** (navigating, snap within [ROUTE_SNAP_MAX_M]): the cursor advances *along the
 *   route polyline* by `speed × elapsed` from the snapped fix, and its heading is the route
 *   tangent, so it stays on the road and turns smoothly at corners.
 * - **Off route / free driving**: it dead-reckons straight along the last known heading at the
 *   last known speed, tapering to a stop over the tail of [MAX_EXTRAPOLATION_MS].
 * - **New fix**: the pose predicted at the fix instant is kept and the difference to the new
 *   target decays linearly over [CORRECTION_MS], so the 1 Hz correction never reads as a jump.
 *   First fixes, teleports (> [SNAP_TELEPORT_M]) and large errors snap immediately.
 *
 * Pure Kotlin: no Android, no clocks (the caller passes the time), deterministic [sample],
 * unit-tested in `CarCursorTest`.
 */
class CarCursorAnimator(
    private val maxExtrapolationMs: Long = MAX_EXTRAPOLATION_MS,
    private val correctionMs: Long = CORRECTION_MS
) {
    private var fixPosition: LatLon? = null
    private var fixHeadingDeg: Double? = null
    private var fixSpeedMps: Double = 0.0
    private var fixTimeMs: Long = 0L

    private var track: RouteTrack? = null
    private var routeArcMeters: Double = Double.NaN
    private var routeValid: Boolean = false
    private var routeIndex: Int = 0

    // Correction from the predicted pose at the last fix to the new target (metres, east/north).
    private var correctionEastM: Double = 0.0
    private var correctionNorthM: Double = 0.0

    val hasFix: Boolean get() = fixPosition != null
    val latestFix: LatLon? get() = fixPosition

    /** Drops all state (new route session, surface re-created). */
    fun reset() {
        fixPosition = null
        fixHeadingDeg = null
        fixSpeedMps = 0.0
        fixTimeMs = 0L
        track = null
        routeArcMeters = Double.NaN
        routeValid = false
        routeIndex = 0
        correctionEastM = 0.0
        correctionNorthM = 0.0
    }

    /**
     * Feeds one GPS fix.
     *
     * @param route route polyline while navigating, null when free driving.
     * @param offRoute true when the engine reports the car off the route (no snapping).
     */
    fun onFix(
        position: LatLon,
        headingDeg: Double?,
        speedMps: Double?,
        timestampMs: Long,
        route: RouteTrack? = null,
        offRoute: Boolean = false
    ) {
        val heading = headingDeg?.takeIf { it.isFinite() }?.let { Geo.normalizeDeg(it) }
        val speed = speedMps?.takeIf { it.isFinite() }?.coerceIn(0.0, MAX_SPEED_MPS) ?: 0.0
        val previous = fixPosition

        if (previous == null || timestampMs < fixTimeMs ||
            Geo.distanceMeters(previous, position) > SNAP_TELEPORT_M
        ) {
            // First fix or a teleport: start from the fix, nothing to correct.
            fixPosition = position
            fixHeadingDeg = heading ?: fixHeadingDeg
            fixSpeedMps = speed
            fixTimeMs = timestampMs
            correctionEastM = 0.0
            correctionNorthM = 0.0
            routeIndex = 0
            applyRoute(position, route, offRoute)
            return
        }

        // Where the old state predicted the car at the instant of this fix.
        val predicted = positionAt(timestampMs)
        // Travel bearing as the heading fallback when the fix carries no bearing.
        val travelHeading = if (Geo.distanceMeters(previous, position) > 1.0) {
            Geo.bearingDeg(previous, position)
        } else null

        fixPosition = position
        fixHeadingDeg = heading ?: travelHeading ?: fixHeadingDeg
        fixSpeedMps = speed
        fixTimeMs = timestampMs
        applyRoute(position, route, offRoute)

        val target = if (routeValid) track!!.pointAt(routeArcMeters) else position
        val errEast = (predicted.lon - target.lon) * cos(Math.toRadians(predicted.lat)) * CarProjection.METERS_PER_DEG_LAT
        val errNorth = (predicted.lat - target.lat) * CarProjection.METERS_PER_DEG_LAT
        val err = kotlin.math.sqrt(errEast * errEast + errNorth * errNorth)
        if (err <= CORRECTION_MAX_M) {
            correctionEastM = errEast
            correctionNorthM = errNorth
        } else {
            correctionEastM = 0.0
            correctionNorthM = 0.0
        }
    }

    /**
     * Re-evaluates the route without a new fix (route planned / cancelled / rerouted, off-route
     * flag changed). The cursor snaps onto the new route at the last fix.
     */
    fun onRoute(route: RouteTrack?, offRoute: Boolean) {
        val fix = fixPosition ?: return
        correctionEastM = 0.0
        correctionNorthM = 0.0
        routeIndex = 0
        applyRoute(fix, route, offRoute)
    }

    /** Samples the animated pose at [nowMs] (same clock as [onFix]). */
    fun sample(nowMs: Long): CarPose {
        val fix = fixPosition ?: return CarPose(null, 0.0, null)
        return CarPose(positionAt(nowMs), headingAt(nowMs, fix), fixSpeedMps)
    }

    /** Position along the route (or dead-reckoned) at [nowMs]. */
    fun positionAt(nowMs: Long): LatLon {
        val fix = fixPosition ?: return LatLon(0.0, 0.0)
        val dtMs = (nowMs - fixTimeMs).coerceAtLeast(0L)
        val travelM = fixSpeedMps * travelSeconds(dtMs)
        val tr = track
        val base = if (routeValid && tr != null && !tr.isEmpty) {
            tr.pointAt((routeArcMeters + travelM).coerceAtMost(tr.lengthMeters))
        } else if (travelM > 0.0 && fixHeadingDeg != null) {
            Geo.destination(fix, fixHeadingDeg!!, travelM)
        } else {
            fix
        }
        val remain = (1.0 - dtMs.toDouble() / correctionMs.coerceAtLeast(1L)).coerceIn(0.0, 1.0)
        if (remain <= 0.0 || (correctionEastM == 0.0 && correctionNorthM == 0.0)) return base
        val east = correctionEastM * remain
        val north = correctionNorthM * remain
        val cosLat = cos(Math.toRadians(base.lat)).coerceAtLeast(0.02)
        return LatLon(
            base.lat + north / CarProjection.METERS_PER_DEG_LAT,
            Geo.normalizeLon(base.lon + east / (CarProjection.METERS_PER_DEG_LAT * cosLat))
        )
    }

    private fun headingAt(nowMs: Long, fix: LatLon): Double {
        val tr = track
        if (routeValid && tr != null && !tr.isEmpty) {
            val dtMs = (nowMs - fixTimeMs).coerceAtLeast(0L)
            val travelM = fixSpeedMps * travelSeconds(dtMs)
            val s = (routeArcMeters + travelM).coerceAtMost(tr.lengthMeters)
            val span = maxOf(4.0, fixSpeedMps * 0.35)
            val routeHeading = tr.bearingAt(s, span)
            if (fixSpeedMps >= MOVING_SPEED_MPS) return routeHeading
            return fixHeadingDeg ?: routeHeading
        }
        return fixHeadingDeg ?: 0.0
    }

    /**
     * Effective travel time (seconds) covered by [dtMs] of dead-reckoning: full speed until the
     * taper starts, then linearly down to zero at [maxExtrapolationMs] (integrated exactly).
     */
    private fun travelSeconds(dtMs: Long): Double {
        val dt = dtMs.coerceIn(0L, maxExtrapolationMs).toDouble() / 1000.0
        val maxS = maxExtrapolationMs.coerceAtLeast(0L).toDouble() / 1000.0
        val taperS = EXTRAPOLATION_TAPER_MS.coerceIn(0L, maxExtrapolationMs).toDouble() / 1000.0
        val straightS = maxS - taperS
        if (dt <= straightS) return dt
        if (taperS <= 0.0) return straightS
        val u = (dt - straightS).coerceIn(0.0, taperS)
        return straightS + (u - u * u / (2.0 * taperS))
    }

    private fun applyRoute(position: LatLon, route: RouteTrack?, offRoute: Boolean) {
        track = route
        routeValid = false
        if (route == null || route.isEmpty || offRoute) return
        var snap = route.nearest(position, fromIndex = routeIndex, window = 120)
        if (snap == null || snap.distanceMeters > ROUTE_SNAP_MAX_M) {
            // The route changed or the car jumped: search the whole polyline once.
            snap = route.nearest(position, fromIndex = 0, window = route.points.size)
        }
        if (snap != null && snap.distanceMeters <= ROUTE_SNAP_MAX_M) {
            routeValid = true
            routeArcMeters = snap.arcMeters
            routeIndex = snap.index
        }
    }

    companion object {
        /** Maximum time the cursor keeps dead-reckoning past the last fix. */
        const val MAX_EXTRAPOLATION_MS = 3_000L
        /** Length of the linear speed taper at the end of the dead-reckoning window. */
        const val EXTRAPOLATION_TAPER_MS = 1_000L
        /** Time over which a new-fix correction decays into the target. */
        const val CORRECTION_MS = 700L
        /** Corrections larger than this (metres) snap instantly instead of gliding. */
        const val CORRECTION_MAX_M = 45.0
        /** Fixes further than this (metres) from the route are not snapped onto it. */
        const val ROUTE_SNAP_MAX_M = 40.0
        /** A fix further than this (metres) from the previous one is a teleport. */
        const val SNAP_TELEPORT_M = 1_000.0
        /** Implausible GPS speeds are clamped to this (m/s ≈ 198 km/h). */
        const val MAX_SPEED_MPS = 55.0
        /** Below this speed the heading keeps the GPS bearing instead of the route tangent. */
        const val MOVING_SPEED_MPS = 0.5
    }
}
