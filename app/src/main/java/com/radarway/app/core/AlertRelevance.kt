package com.radarway.app.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Relevance filter for proximity alerts: an alert only matters when it sits on the road being
 * driven — the active route while navigating, the current OSM road otherwise — or on a road the
 * driver could plausibly be about to take. A camera 500 m away on an unrelated street is not an
 * alert, it is map noise.
 *
 * Two entry points, both pure (no Android, no clock, unit-testable):
 *
 *  - [forRoute] (navigation active): project each alert onto the route polyline.
 *      * within [ON_ROAD_METERS] of the route → on my road (covers both carriageways);
 *      * within [NEAR_JUNCTION_METERS] of the route *and* within [JUNCTION_ZONE_METERS] of a
 *        route vertex where the route turns by ≥ [TURN_MIN_DEGREES] → could be on the road I am
 *        about to turn onto (GPS/report jitter around a junction);
 *      * anything whose projection lies more than [BEHIND_TOLERANCE_METERS] behind the driver's
 *        own projection is dropped — no alerts for hazards already passed.
 *  - [forRoad] (free driving, no route): the current road is the drivable OSM polyline nearest to
 *    the driver ([CURRENT_ROAD_METERS]); alerts within [ON_ROAD_METERS] of it are kept, plus
 *    anything inside a forward cone ([FORWARD_CONE_DEGREES], [FORWARD_CONE_METERS]) — the road
 *    ahead after a turn. Without any road geometry the filter falls back to the cone when a
 *    heading is known, and keeps everything when it is not (never silently drop all alerts).
 */
object AlertRelevance {

    /** An alert this close to the route / current road counts as on the same road. */
    const val ON_ROAD_METERS: Double = 55.0

    /** Widened corridor around a route junction: the alert may be on the road being turned onto. */
    const val NEAR_JUNCTION_METERS: Double = 180.0

    /** How far along the route (either side of a turn vertex) the junction corridor applies. */
    const val JUNCTION_ZONE_METERS: Double = 250.0

    /** Minimum heading change at a route vertex to count as a turn/junction. */
    const val TURN_MIN_DEGREES: Double = 25.0

    /** Free driving: how far the driver may be from the nearest OSM road for it to be "the current road". */
    const val CURRENT_ROAD_METERS: Double = 35.0

    /** Free driving: half-angle of the forward cone kept regardless of road geometry. */
    const val FORWARD_CONE_DEGREES: Double = 45.0

    /** Free driving: range of the forward cone. */
    const val FORWARD_CONE_METERS: Double = 400.0

    /** Route alerts whose projection lies this far behind the driver are ignored. */
    const val BEHIND_TOLERANCE_METERS: Double = 40.0

    // ----------------------------------------------------------------------------------------
    // Navigation: filter against the active route
    // ----------------------------------------------------------------------------------------

    /**
     * Keeps the alerts that lie on [route] ahead of the driver (see the class KDoc for the rules).
     * Returns [alerts] unchanged when the route or the driver position is unusable — filtering
     * must never make the app go blind because a polyline was empty.
     */
    fun forRoute(driver: LatLon, alerts: List<SabreAlert>, route: List<LatLon>): List<SabreAlert> {
        if (alerts.isEmpty()) return alerts
        if (route.size < 2 || !isFinite(driver)) return alerts

        val projection = PolylineProjection(driver, route)
        val driverAlong = projection.project(driver).along
        val turnAlong = turnPoints(route)
            .map { projection.alongOfVertex(it) }
            .filter { it.isFinite() }

        val out = ArrayList<SabreAlert>(alerts.size)
        for (alert in alerts) {
            val target = alert.latLon
            if (!isFinite(target)) continue
            val hit = projection.project(target)
            val behind = driverAlong - hit.along
            if (behind > BEHIND_TOLERANCE_METERS) continue
            val onRoad = hit.distance <= ON_ROAD_METERS
            val nearJunction = hit.distance <= NEAR_JUNCTION_METERS &&
                turnAlong.any { abs(it - hit.along) <= JUNCTION_ZONE_METERS }
            if (onRoad || nearJunction) out += alert
        }
        return out
    }

    // ----------------------------------------------------------------------------------------
    // Free driving: filter against the current road and the forward cone
    // ----------------------------------------------------------------------------------------

    /**
     * Keeps the alerts on the current OSM road ([roads] is the geometry of the roads around the
     * driver) or inside the forward cone. See the class KDoc for the fallbacks.
     */
    fun forRoad(
        driver: LatLon,
        headingDeg: Double?,
        alerts: List<SabreAlert>,
        roads: List<RoadLine>
    ): List<SabreAlert> {
        if (alerts.isEmpty()) return alerts
        if (!isFinite(driver)) return alerts
        val heading = headingDeg?.takeIf { it.isFinite() }
        val currentRoad = nearestDrivableRoad(driver, roads)

        if (currentRoad == null && heading == null) return alerts

        val out = ArrayList<SabreAlert>(alerts.size)
        for (alert in alerts) {
            val target = alert.latLon
            if (!isFinite(target)) continue
            val onRoad = currentRoad != null &&
                distanceToPolyline(target, currentRoad.points) <= ON_ROAD_METERS
            val inCone = heading != null && inForwardCone(driver, heading, target)
            if (onRoad || inCone) out += alert
        }
        return out
    }

    /** True when [target] is within the forward cone of [driver] looking along [headingDeg]. */
    private fun inForwardCone(driver: LatLon, headingDeg: Double, target: LatLon): Boolean {
        val distance = Geo.distanceMeters(driver, target)
        if (!distance.isFinite() || distance > FORWARD_CONE_METERS) return false
        if (distance < 1.0) return true
        val bearing = Geo.bearingDeg(driver, target)
        return abs(Geo.angleDeltaDeg(headingDeg, bearing)) <= FORWARD_CONE_DEGREES
    }

    /** Nearest drivable road to [driver] within [CURRENT_ROAD_METERS], or null. */
    private fun nearestDrivableRoad(driver: LatLon, roads: List<RoadLine>): RoadLine? {
        var best: RoadLine? = null
        var bestDistance = CURRENT_ROAD_METERS
        for (road in roads) {
            if (!SnapMath.isDrivable(road.highway) || road.points.size < 2) continue
            val distance = distanceToPolyline(driver, road.points)
            if (distance < bestDistance) {
                bestDistance = distance
                best = road
            }
        }
        return best
    }

    // ----------------------------------------------------------------------------------------
    // Geometry
    // ----------------------------------------------------------------------------------------

    private fun isFinite(point: LatLon): Boolean = point.lat.isFinite() && point.lon.isFinite()

    /** Index of the route vertices where the heading changes by at least [TURN_MIN_DEGREES]. */
    private fun turnPoints(route: List<LatLon>): List<Int> {
        if (route.size < 3) return emptyList()
        val out = ArrayList<Int>()
        for (i in 1 until route.size - 1) {
            val before = Geo.bearingDeg(route[i - 1], route[i])
            val after = Geo.bearingDeg(route[i], route[i + 1])
            if (abs(Geo.angleDeltaDeg(before, after)) >= TURN_MIN_DEGREES) out += i
        }
        return out
    }

    private fun distanceToPolyline(point: LatLon, line: List<LatLon>): Double {
        if (line.size < 2 || !isFinite(point)) return Double.POSITIVE_INFINITY
        val projection = PolylineProjection(point, line)
        return projection.project(point).distance
    }

    /** Result of projecting a point onto a polyline. */
    data class Projection(
        /** Perpendicular distance from the point to the polyline, metres. */
        val distance: Double,
        /** Distance along the polyline from its first vertex to the closest point, metres. */
        val along: Double
    )

    /**
     * The polyline pre-projected into local metres around an origin point, so a batch of alerts
     * can be projected with plain arithmetic. Good to a few centimetres over the kilometres that
     * matter here (equirectangular approximation, same as [SnapMath]).
     */
    private class PolylineProjection(origin: LatLon, polyline: List<LatLon>) {
        private val originLat = origin.lat
        private val originLon = origin.lon
        private val kx = 111_320.0 * max(0.2, cos(Math.toRadians(origin.lat)))
        private val xs = DoubleArray(polyline.size)
        private val ys = DoubleArray(polyline.size)
        private val along = DoubleArray(polyline.size)

        init {
            for (i in polyline.indices) {
                xs[i] = (polyline[i].lon - originLon) * kx
                ys[i] = (polyline[i].lat - originLat) * KY
                if (i > 0) {
                    val dx = xs[i] - xs[i - 1]
                    val dy = ys[i] - ys[i - 1]
                    along[i] = along[i - 1] + sqrt(dx * dx + dy * dy)
                }
            }
        }

        /** Along-polyline distance of vertex [index] (clamped to the polyline). */
        fun alongOfVertex(index: Int): Double = along[index.coerceIn(0, along.lastIndex)]

        /** Closest point of the polyline to [point]: perpendicular distance + along-polyline position. */
        fun project(point: LatLon): Projection {
            val px = (point.lon - originLon) * kx
            val py = (point.lat - originLat) * KY
            var bestDist2 = Double.POSITIVE_INFINITY
            var bestAlong = 0.0
            for (i in 1 until xs.size) {
                val ax = xs[i - 1]
                val ay = ys[i - 1]
                val dx = xs[i] - ax
                val dy = ys[i] - ay
                val len2 = dx * dx + dy * dy
                val t = if (len2 <= 1e-12) {
                    0.0
                } else {
                    (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
                }
                val ex = px - (ax + dx * t)
                val ey = py - (ay + dy * t)
                val dist2 = ex * ex + ey * ey
                if (dist2 < bestDist2) {
                    bestDist2 = dist2
                    bestAlong = along[i - 1] + (along[i] - along[i - 1]) * t
                }
            }
            return Projection(distance = sqrt(bestDist2), along = bestAlong)
        }

        private companion object {
            const val KY = 111_320.0
        }
    }
}
