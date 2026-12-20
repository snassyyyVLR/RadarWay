package com.radarway.app.data

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.Radar

/**
 * Pure-Kotlin spatial helpers over official [Radar] rows. No Android dependency, so it is directly
 * unit-testable; [RadarRepository.findNearest] delegates here.
 */
object RadarMath {

    /**
     * Nearest radar to [at] among [radars] when its great-circle distance is `<= maxMeters`.
     *
     * Returns null when [radars] is empty, [maxMeters] is not positive, no radar is within
     * [maxMeters], or [at] is not a finite coordinate. Ties keep the first radar in list order.
     */
    fun findNearest(radars: List<Radar>, at: LatLon, maxMeters: Double): Radar? {
        if (radars.isEmpty()) return null
        if (!(maxMeters > 0.0) || maxMeters.isNaN()) return null
        if (!at.lat.isFinite() || !at.lon.isFinite()) return null

        var best: Radar? = null
        var bestDistance = Double.POSITIVE_INFINITY
        for (radar in radars) {
            if (!radar.lat.isFinite() || !radar.lon.isFinite()) continue
            val distance = Geo.distanceMeters(radar.latLon, at)
            if (distance <= maxMeters && distance < bestDistance) {
                best = radar
                bestDistance = distance
            }
        }
        return best
    }

    /**
     * Radars within [radiusMeters] of [at], sorted by ascending distance (nearest first).
     * A non-positive radius yields an empty list.
     */
    fun findWithin(radars: List<Radar>, at: LatLon, radiusMeters: Double): List<Pair<Radar, Double>> {
        if (radars.isEmpty() || !(radiusMeters > 0.0) || radiusMeters.isNaN()) return emptyList()
        if (!at.lat.isFinite() || !at.lon.isFinite()) return emptyList()
        val hits = ArrayList<Pair<Radar, Double>>()
        for (radar in radars) {
            if (!radar.lat.isFinite() || !radar.lon.isFinite()) continue
            val distance = Geo.distanceMeters(radar.latLon, at)
            if (distance <= radiusMeters) hits.add(radar to distance)
        }
        hits.sortBy { it.second }
        return hits
    }
}
