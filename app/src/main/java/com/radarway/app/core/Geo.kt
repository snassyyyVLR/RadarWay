package com.radarway.app.core

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** WGS84 latitude/longitude in degrees. */
data class LatLon(val lat: Double, val lon: Double)

/** Spherical geometry helpers shared by the cursor, the proximity engine and the map. */
object Geo {
    private const val EARTH_RADIUS_M = 6_371_008.8
    private const val DEG = Math.PI / 180.0

    fun distanceMeters(a: LatLon, b: LatLon): Double {
        val dLat = (b.lat - a.lat) * DEG
        val dLon = (b.lon - a.lon) * DEG
        val lat1 = a.lat * DEG
        val lat2 = b.lat * DEG
        val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Initial bearing from [from] to [to], degrees clockwise from true north in [0, 360). */
    fun bearingDeg(from: LatLon, to: LatLon): Double {
        val lat1 = from.lat * DEG
        val lat2 = to.lat * DEG
        val dLon = (to.lon - from.lon) * DEG
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return normalizeDeg(Math.toDegrees(atan2(y, x)))
    }

    fun normalizeDeg(deg: Double): Double {
        val m = deg % 360.0
        return if (m < 0) m + 360.0 else m
    }

    /** Signed smallest rotation from [from] to [to] in degrees, in (-180, 180]. */
    fun angleDeltaDeg(from: Double, to: Double): Double {
        var d = normalizeDeg(to) - normalizeDeg(from)
        if (d > 180.0) d -= 360.0
        if (d <= -180.0) d += 360.0
        return d
    }

    /** Linear interpolation between two nearby points (adequate below a few km). */
    fun lerp(a: LatLon, b: LatLon, t: Double): LatLon {
        val c = t.coerceIn(0.0, 1.0)
        return LatLon(a.lat + (b.lat - a.lat) * c, a.lon + (b.lon - a.lon) * c)
    }

    /** Shortest-arc angular interpolation, result in [0, 360). */
    fun lerpAngle(from: Double, to: Double, t: Double): Double {
        return normalizeDeg(from + angleDeltaDeg(from, to) * t.coerceIn(0.0, 1.0))
    }

    /** Great-circle destination from [from] along [bearingDeg] for [distanceMeters]. */
    fun destination(from: LatLon, bearingDeg: Double, distanceMeters: Double): LatLon {
        if (distanceMeters == 0.0) return from
        val d = distanceMeters / EARTH_RADIUS_M
        val br = bearingDeg * DEG
        val lat1 = from.lat * DEG
        val lon1 = from.lon * DEG
        val lat2 = asin((sin(lat1) * cos(d) + cos(lat1) * sin(d) * cos(br)).coerceIn(-1.0, 1.0))
        val lon2 = lon1 + atan2(sin(br) * sin(d) * cos(lat1), cos(d) - sin(lat1) * sin(lat2))
        return LatLon(Math.toDegrees(lat2), normalizeLon(Math.toDegrees(lon2)))
    }

    fun normalizeLon(lon: Double): Double {
        var l = lon
        while (l > 180.0) l -= 360.0
        while (l < -180.0) l += 360.0
        return l
    }

    /** True when [a] and [b] are within [meters]. */
    fun isWithin(a: LatLon, b: LatLon, meters: Double): Boolean = distanceMeters(a, b) <= meters

    /** Absolute angular distance between two headings (0..180). */
    fun headingDifference(a: Double, b: Double): Double = abs(angleDeltaDeg(a, b))
}
