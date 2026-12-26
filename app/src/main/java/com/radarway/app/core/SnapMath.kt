package com.radarway.app.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/** Result of projecting a position onto a road or route polyline. */
data class SnapResult(
    val snapped: LatLon,
    /** Distance in metres between the original position and [snapped]. */
    val distanceMeters: Double,
    /** Direction of the matched segment, degrees clockwise from true north. */
    val roadBearingDeg: Double
)

/** A drivable road polyline (OSM way), used to snap the cursor to the road it is on. */
data class RoadLine(
    val id: String,
    val highway: String,
    val name: String?,
    val points: List<LatLon>
)

/**
 * Pure map-matching helpers: project a GPS position onto a road (or route) polyline.
 * Uses a local equirectangular projection around the point, which is accurate to a few
 * centimetres over the tens of metres that matter here.
 */
object SnapMath {

    /** Beyond this distance the cursor is not snapped (parking lot, tunnel, parallel street). */
    const val DEFAULT_MAX_SNAP_METERS = 30.0

    /** A road whose travel direction deviates more than this from the heading is not a snap candidate. */
    const val MAX_SNAP_ANGLE_DEG = 45.0

    /** OSM `highway` classes a car may drive on: no footways, cycleways, paths, tracks or steps. */
    val DRIVABLE_CLASSES: Set<String> = setOf(
        "motorway", "trunk", "primary", "secondary", "tertiary", "unclassified",
        "residential", "living_street", "service",
        "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link"
    )

    fun isDrivable(highway: String?): Boolean = highway?.trim()?.lowercase() in DRIVABLE_CLASSES

    /** Closest point of the segment [a]–[b] to [point]. Always returns a value. */
    fun nearestPointOnSegment(point: LatLon, a: LatLon, b: LatLon): SnapResult {
        val kx = 111_320.0 * maxOf(0.2, cos(Math.toRadians(point.lat)))
        val ky = 111_320.0
        val ax = (a.lon - point.lon) * kx
        val ay = (a.lat - point.lat) * ky
        val bx = (b.lon - point.lon) * kx
        val by = (b.lat - point.lat) * ky
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 <= 1e-9) {
            0.0
        } else {
            ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
        }
        val px = ax + dx * t
        val py = ay + dy * t
        val distance = sqrt(px * px + py * py)
        val snapped = LatLon(point.lat + py / ky, point.lon + px / kx)
        val bearing = if (len2 <= 1e-9) {
            Geo.bearingDeg(a, b)
        } else {
            Geo.normalizeDeg(Math.toDegrees(atan2(dx, dy)))
        }
        return SnapResult(snapped = snapped, distanceMeters = distance, roadBearingDeg = bearing)
    }

    /** Closest point of [line] to [point], or null when the polyline has fewer than 2 points or is farther than [maxDistanceMeters]. */
    fun nearestPointOnPolyline(
        point: LatLon,
        line: List<LatLon>,
        maxDistanceMeters: Double = DEFAULT_MAX_SNAP_METERS
    ): SnapResult? {
        if (line.size < 2) return null
        var best: SnapResult? = null
        for (i in 1 until line.size) {
            val candidate = nearestPointOnSegment(point, line[i - 1], line[i])
            if (best == null || candidate.distanceMeters < best.distanceMeters) best = candidate
        }
        val result = best ?: return null
        return if (result.distanceMeters <= maxDistanceMeters) result else null
    }

    /**
     * Snaps [point] to the nearest drivable road among [roads], or null when none is within
     * [maxDistanceMeters]. Non-drivable classes (footways, cycleways, steps…) are ignored.
     *
     * With a known [headingDeg], only roads whose travel direction (aligned to the heading) is
     * within [maxAngleDeg] of it are candidates: at an intersection the crossing street — often
     * just as close — is never picked over the road the driver is actually following, and the
     * snapped road's bearing can no longer swing the cursor/map onto the side street.
     */
    fun snapToRoads(
        point: LatLon,
        roads: List<RoadLine>,
        maxDistanceMeters: Double = DEFAULT_MAX_SNAP_METERS,
        headingDeg: Double? = null,
        maxAngleDeg: Double = MAX_SNAP_ANGLE_DEG
    ): SnapResult? {
        val heading = headingDeg?.takeIf { it.isFinite() }
        var best: SnapResult? = null
        for (road in roads) {
            if (!isDrivable(road.highway)) continue
            val candidate = nearestPointOnPolyline(point, road.points, maxDistanceMeters) ?: continue
            if (heading != null) {
                val travelBearing = alignBearing(candidate.roadBearingDeg, heading)
                if (Geo.headingDifference(travelBearing, heading) > maxAngleDeg) continue
            }
            if (best == null || candidate.distanceMeters < best.distanceMeters) best = candidate
        }
        return best
    }

    /**
     * Aligns a road bearing with the direction of travel: the road's bearing is used when the
     * heading is unknown or within 90° of it, otherwise the opposite direction of the road.
     */
    fun alignBearing(roadBearingDeg: Double, headingDeg: Double?): Double {
        if (headingDeg == null || !headingDeg.isFinite()) return Geo.normalizeDeg(roadBearingDeg)
        return if (Geo.headingDifference(roadBearingDeg, headingDeg) <= 90.0) {
            Geo.normalizeDeg(roadBearingDeg)
        } else {
            Geo.normalizeDeg(roadBearingDeg + 180.0)
        }
    }
}
