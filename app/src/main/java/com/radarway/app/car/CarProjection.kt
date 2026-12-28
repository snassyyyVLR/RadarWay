package com.radarway.app.car

import com.radarway.app.core.LatLon
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A pixel position on the car map surface. */
data class ScreenPoint(val x: Float, val y: Float)

/**
 * Head-up projection for the Car App map surface: the car sits at [anchorX]/[anchorY], its
 * heading points up, and the ground is scaled by [metersPerPixel] (equirectangular around the
 * car — accurate enough for the few hundred metres to a couple of kilometres the car map shows).
 *
 * Pure Kotlin (no Android types), unit-tested in `CarProjectionTest`.
 */
data class CarProjection(
    val center: LatLon,
    val headingDeg: Double,
    val metersPerPixel: Double,
    val widthPx: Float,
    val heightPx: Float,
    /** Vertical position of the car as a fraction of the height (> 0.5 keeps more road ahead). */
    val anchorYFraction: Double = 0.62
) {
    val anchorX: Float get() = widthPx * 0.5f
    val anchorY: Float get() = (heightPx * anchorYFraction).toFloat()

    /** Heading in radians, clockwise from north. */
    private val headingRad: Double get() = Math.toRadians(headingDeg)

    /** Projects a geographic point onto the surface (pixels, origin top-left). */
    fun project(point: LatLon): ScreenPoint {
        val lat0 = center.lat
        val east = (point.lon - center.lon) * cos(Math.toRadians(lat0)) * METERS_PER_DEG_LAT
        val north = (point.lat - center.lat) * METERS_PER_DEG_LAT
        val h = headingRad
        val right = east * cos(h) - north * sin(h)
        val forward = east * sin(h) + north * cos(h)
        val scale = 1.0 / metersPerPixel.coerceAtLeast(0.01)
        return ScreenPoint(
            x = (anchorX + right * scale).toFloat(),
            y = (anchorY - forward * scale).toFloat()
        )
    }

    /** True when [p] is inside the surface (optionally grown by [marginPx]). */
    fun onScreen(p: ScreenPoint, marginPx: Float = 0f): Boolean =
        p.x >= -marginPx && p.y >= -marginPx && p.x <= widthPx + marginPx && p.y <= heightPx + marginPx

    /** Ground distance covered by [pixels] at the current scale, in metres. */
    fun metersFor(pixels: Float): Double = pixels * metersPerPixel

    companion object {
        const val METERS_PER_DEG_LAT = 111_320.0

        /**
         * Web-Mercator zoom for a [metersPerPixel] scale at [latDeg] (MapLibre uses 512 px
         * tiles: `metres per pixel = 78271.5 · cos(lat) / 2^zoom`).
         */
        fun zoomFor(latDeg: Double, metersPerPixel: Double): Double {
            val mpp = metersPerPixel.coerceAtLeast(0.05)
            val world = 40075016.686 / 512.0
            val cosLat = cos(Math.toRadians(latDeg.coerceIn(-85.0, 85.0))).coerceAtLeast(0.02)
            return ln(world * cosLat / mpp) / ln(2.0)
        }

        /** Metres per pixel of a Web-Mercator [zoom] at [latDeg] — the inverse of [zoomFor]. */
        fun metersPerPixelForZoom(latDeg: Double, zoom: Double): Double {
            val world = 40075016.686 / 512.0
            val cosLat = cos(Math.toRadians(latDeg.coerceIn(-85.0, 85.0))).coerceAtLeast(0.02)
            return world * cosLat / 2.0.pow(zoom)
        }

        /**
         * Scale of the car map for a driving speed: the visible window ahead grows with speed
         * (about 8 seconds of travel plus a margin), clamped to 1.2 – 4.0 m per pixel.
         */
        fun metersPerPixelForSpeed(speedMps: Double?): Double {
            val v = speedMps?.takeIf { it.isFinite() && it > 0.0 }?.toDouble()
            val raw = if (v == null) 1.8 else (v * 8.0 + 160.0) / 256.0
            return raw.coerceIn(1.2, 4.0)
        }

        /** Straight-line distance in metres between two points (spherical haversine). */
        fun distanceMeters(a: LatLon, b: LatLon): Double {
            val r = 6371008.8
            val lat1 = Math.toRadians(a.lat)
            val lat2 = Math.toRadians(b.lat)
            val dLat = lat2 - lat1
            val dLon = Math.toRadians(b.lon - a.lon)
            val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
            return 2 * r * kotlin.math.asin(min(1.0, sqrt(h)))
        }
    }
}
