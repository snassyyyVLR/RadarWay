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
 * Head-up projection of the car map surface: [center] is the ground point drawn at
 * ([anchorX], [anchorY]), heading [headingDeg] points up, the ground is scaled by
 * [metersPerPixel] (equirectangular around [center] — accurate enough for the few hundred
 * metres to a couple of kilometres the car map shows).
 *
 * The MapLibre snapshot uses the same [center] as its camera target, so overlays and the base
 * map share one origin: a follow camera computes [center] with [centreFor] (the car then sits
 * at [CAR_Y_FRACTION]); a panned camera passes the user's centre with the default
 * [CENTER_Y_FRACTION].
 *
 * Pure Kotlin (no Android types), unit-tested in `CarProjectionTest`.
 */
data class CarProjection(
    val center: LatLon,
    val headingDeg: Double,
    val metersPerPixel: Double,
    val widthPx: Float,
    val heightPx: Float,
    /**
     * Vertical position of [center] as a fraction of the height. A follow camera passes
     * [CAR_Y_FRACTION] and a centre computed by [centreFor], which puts the car itself at
     * [CAR_Y_FRACTION] and leaves more road ahead; a manually panned camera keeps [CENTER_Y_FRACTION].
     */
    val anchorYFraction: Double = CENTER_Y_FRACTION,
    /**
     * The area of the surface the app actually shows (the host's visible area when it reports
     * one, e.g. a small multi-view window on a full-display surface). The projection anchor is
     * the centre of this area (or of the surface when null), at [anchorYFraction] vertically, so
     * the car is centred inside the visible window and not on a clipped surface.
     */
    val viewport: CarBox? = null
) {
    val anchorX: Float get() = viewport?.centerX ?: (widthPx * 0.5f)
    val anchorY: Float get() =
        viewport?.let { (it.top + it.height * anchorYFraction).toFloat() } ?: (heightPx * anchorYFraction).toFloat()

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

        /** The camera target is drawn at the screen centre by default. */
        const val CENTER_Y_FRACTION = 0.5

        /** Where the car sits on the surface in follow mode (> 0.5 keeps more road ahead). */
        const val CAR_Y_FRACTION = 0.62

        /**
         * Geo point drawn at the centre of the surface when [anchor] sits at [anchorYFraction]
         * of the height, heading-up ([headingDeg] clockwise from north) and scaled by
         * [metersPerPixel]. A follow camera uses this as its [center]; with the centre at the
         * screen centre the anchor (the car) then lands exactly on [anchorYFraction].
         */
        fun centreFor(
            anchor: LatLon,
            headingDeg: Double,
            metersPerPixel: Double,
            heightPx: Float,
            anchorYFraction: Double = CAR_Y_FRACTION
        ): LatLon {
            val aheadMeters = (anchorYFraction - CENTER_Y_FRACTION) * heightPx * metersPerPixel
            return offsetMeters(anchor, headingDeg, rightMeters = 0.0, forwardMeters = aheadMeters)
        }

        /**
         * Moves [point] on the ground by [rightMeters] to the right and [forwardMeters] ahead of
         * the heading direction ([headingDeg] clockwise from north, equirectangular around the
         * point — the same approximation [project] inverts).
         */
        fun offsetMeters(point: LatLon, headingDeg: Double, rightMeters: Double, forwardMeters: Double): LatLon {
            val h = Math.toRadians(headingDeg)
            val east = rightMeters * cos(h) + forwardMeters * sin(h)
            val north = -rightMeters * sin(h) + forwardMeters * cos(h)
            val lat = point.lat + north / METERS_PER_DEG_LAT
            val cosLat = cos(Math.toRadians(point.lat)).coerceAtLeast(0.02)
            val lon = point.lon + east / (METERS_PER_DEG_LAT * cosLat)
            return LatLon(lat, lon)
        }

        /**
         * A heading-up camera panned by a finger drag: the map content moves by ([dxPx], [dyPx])
         * on screen (positive right / down), so the camera target moves by the opposite.
         */
        fun panned(centre: LatLon, dxPx: Float, dyPx: Float, headingDeg: Double, metersPerPixel: Double): LatLon =
            offsetMeters(
                centre,
                headingDeg,
                rightMeters = -dxPx * metersPerPixel,
                forwardMeters = dyPx * metersPerPixel
            )

        /**
         * Pinch-zoom around the finger focus: the ground point under ([focusX], [focusY]) stays
         * under it while the scale changes to [metersPerPixel] / [scaleFactor].
         */
        fun zoomedAround(
            centre: LatLon,
            focusX: Float,
            focusY: Float,
            scaleFactor: Float,
            headingDeg: Double,
            metersPerPixel: Double,
            widthPx: Float,
            heightPx: Float,
            anchorX: Float = widthPx / 2f,
            anchorY: Float = heightPx / 2f
        ): LatLon {
            val factor = scaleFactor.takeIf { it.isFinite() && it > 0f }?.toDouble() ?: 1.0
            val newMpp = metersPerPixel / factor
            val dxPx = focusX - anchorX
            val dyPx = focusY - anchorY
            // The ground point under the focus, measured from the centre.
            val right = dxPx * metersPerPixel
            val forward = -dyPx * metersPerPixel
            val focusPoint = offsetMeters(centre, headingDeg, right, forward)
            // Same point, now drawn at its new distance from the centre.
            return offsetMeters(focusPoint, headingDeg, -dxPx * newMpp, dyPx * newMpp)
        }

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
