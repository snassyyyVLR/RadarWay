package com.radarway.app.nav

import com.radarway.app.core.LatLon
import com.radarway.app.core.SnapMath

/**
 * Pure geometry for "avoid road closures": which closure points (reported road closures, lane
 * closures, roadworks) sit on a route geometry.
 */
object ClosureMath {
    /** A closure this close to the route counts as being on the path. */
    const val ON_PATH_METERS = 60.0

    /**
     * Points of [closures] lying within [meters] of any segment of [geometry]. Empty when the
     * geometry has fewer than two usable points or [closures] is empty. Closure points keep their
     * input order; invalid (non-finite) coordinates are skipped.
     */
    fun closuresOnPath(
        closures: List<LatLon>,
        geometry: List<LatLon>,
        meters: Double = ON_PATH_METERS
    ): List<LatLon> {
        if (closures.isEmpty()) return emptyList()
        val line = geometry.filter { it.lat.isFinite() && it.lon.isFinite() }
        if (line.size < 2) return emptyList()
        val tolerance = if (meters.isFinite() && meters > 0.0) meters else ON_PATH_METERS
        val out = ArrayList<LatLon>()
        for (closure in closures) {
            if (!closure.lat.isFinite() || !closure.lon.isFinite()) continue
            if (distanceToPath(closure, line) <= tolerance) out += closure
        }
        return out
    }

    /**
     * Points of [closures] within [meters] of the geometry from vertex [fromIndex] onwards (the
     * part of the route still ahead). A [fromIndex] outside the geometry falls back to the whole
     * geometry; the last vertex uses the final segment so the polyline always has ≥ 2 points.
     */
    fun closuresAhead(
        closures: List<LatLon>,
        geometry: List<LatLon>,
        fromIndex: Int,
        meters: Double = ON_PATH_METERS
    ): List<LatLon> {
        if (closures.isEmpty()) return emptyList()
        if (geometry.size < 2) return emptyList()
        val start = if (fromIndex !in geometry.indices) 0 else fromIndex.coerceAtMost(geometry.lastIndex - 1)
        return closuresOnPath(closures, geometry.subList(start, geometry.size), meters)
    }

    /** Shortest distance (metres) between [point] and the polyline [line]; infinity when unusable. */
    fun distanceToPath(point: LatLon, line: List<LatLon>): Double {
        if (line.size < 2) return Double.POSITIVE_INFINITY
        if (!point.lat.isFinite() || !point.lon.isFinite()) return Double.POSITIVE_INFINITY
        var best = Double.POSITIVE_INFINITY
        for (i in 1 until line.size) {
            val a = line[i - 1]
            val b = line[i]
            if (!a.lat.isFinite() || !a.lon.isFinite() || !b.lat.isFinite() || !b.lon.isFinite()) continue
            val d = SnapMath.nearestPointOnSegment(point, a, b).distanceMeters
            if (d < best) best = d
        }
        return best
    }
}
