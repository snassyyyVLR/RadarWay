package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon

/**
 * Pure geometry helpers for the white turn arrow drawn on the road at the upcoming manoeuvre.
 *
 * The arrow glyph is drawn pointing "up" (the turn relative to the direction of travel) and is
 * rotated by [approachHeadingDeg] on the map, so its stem follows the road being driven and its
 * head shows where the turn goes.
 */
object TurnArrowMath {
    /** How far back along the route the approach heading is measured from. */
    const val DEFAULT_LOOK_BACK_METERS = 30.0

    /**
     * Heading (degrees clockwise from true north) of the road approached just before
     * `geometry[index]`: the bearing from the point of the polyline roughly [lookBackMeters]
     * before [index] towards the vertex at [index].
     *
     * Returns null when the geometry has fewer than two usable points, the index is not inside
     * the polyline, the vertex at [index] is the very first one (no approach road), or the
     * approach is degenerate (zero length / non-finite).
     */
    fun approachHeadingDeg(
        geometry: List<LatLon>,
        index: Int,
        lookBackMeters: Double = DEFAULT_LOOK_BACK_METERS
    ): Double? {
        if (geometry.size < 2) return null
        if (index !in geometry.indices) return null
        if (index == 0) return null
        val target = geometry[index]
        if (!target.lat.isFinite() || !target.lon.isFinite()) return null
        val lookBack = if (lookBackMeters.isFinite() && lookBackMeters > 0.0) lookBackMeters else DEFAULT_LOOK_BACK_METERS

        var accumulated = 0.0
        var candidate = -1
        var i = index - 1
        while (i >= 0) {
            val current = geometry[i]
            val next = geometry[i + 1]
            if (current.lat.isFinite() && current.lon.isFinite() && next.lat.isFinite() && next.lon.isFinite()) {
                accumulated += Geo.distanceMeters(current, next)
                candidate = i
            }
            if (accumulated >= lookBack) break
            if (i == 0) break
            i -= 1
        }
        if (candidate < 0) return null
        val from = geometry[candidate]
        if (!from.lat.isFinite() || !from.lon.isFinite()) return null
        if (Geo.distanceMeters(from, target) < 1.0) return null
        val heading = Geo.bearingDeg(from, target)
        return if (heading.isFinite()) Geo.normalizeDeg(heading) else null
    }
}
