package com.radarway.app.car

import com.radarway.app.core.AlertCategory
import com.radarway.app.core.DriverLocation
import com.radarway.app.core.LatLon
import com.radarway.app.core.Radar
import com.radarway.app.core.SabreAlert
import com.radarway.app.drive.NavHud
import com.radarway.app.nav.RouteOption
import kotlin.math.min

/** Marker families drawn on the car map (camera = red, police = blue, hazard/other = orange). */
enum class CarMarkerKind { CAMERA, POLICE, HAZARD }

/** One marker on the car map. */
data class CarMarker(
    val position: LatLon,
    val kind: CarMarkerKind,
    val distanceMeters: Double = Double.MAX_VALUE
)

/** Everything the car map surface draws in one frame (built from engine state by [CarFrames]). */
data class CarMapFrame(
    val position: LatLon? = null,
    val headingDeg: Double = 0.0,
    val speedMps: Double? = null,
    val route: List<LatLon> = emptyList(),
    /** First route point still ahead of the car (points before it are drawn dimmed). */
    val routeStartIndex: Int = 0,
    val maneuverPoint: LatLon? = null,
    val markers: List<CarMarker> = emptyList(),
    val speedLimitKmh: Int? = null,
    val overSpeed: Boolean = false,
    val navigating: Boolean = false
)

/** Pure builders for the car map frame (no Android, unit-tested in `CarFramesTest`). */
object CarFrames {

    /** Cameras/alerts further than this from the car are left off the map. */
    const val MARKER_HORIZON_METERS = 1_500.0

    fun markerKind(category: AlertCategory): CarMarkerKind = when (category) {
        AlertCategory.CAMERA -> CarMarkerKind.CAMERA
        AlertCategory.POLICE -> CarMarkerKind.POLICE
        AlertCategory.ACCIDENT, AlertCategory.ROAD_HAZARD, AlertCategory.WEATHER,
        AlertCategory.TRAFFIC, AlertCategory.OTHER -> CarMarkerKind.HAZARD
    }

    /**
     * Markers for the car map: official cameras plus SABRE alerts within [maxMeters] of
     * [position], nearest first. Without a position every marker is returned (no distance).
     */
    fun markers(
        radars: List<Radar>,
        alerts: List<SabreAlert>,
        position: LatLon?,
        maxMeters: Double = MARKER_HORIZON_METERS
    ): List<CarMarker> {
        val out = ArrayList<CarMarker>(radars.size + alerts.size)
        for (r in radars) {
            val p = r.latLon
            val d = position?.let { CarProjection.distanceMeters(it, p) } ?: Double.MAX_VALUE
            if (position == null || d <= maxMeters) out += CarMarker(p, CarMarkerKind.CAMERA, d)
        }
        for (a in alerts) {
            val p = a.latLon
            val d = position?.let { CarProjection.distanceMeters(it, p) } ?: Double.MAX_VALUE
            if (position == null || d <= maxMeters) out += CarMarker(p, markerKind(a.category), d)
        }
        return out.sortedBy { it.distanceMeters }
    }

    /**
     * Index of the route point nearest to [position], scanned monotonically from [fromIndex]
     * over [window] points (the car moves forward along the route; looking only a little behind
     * and ahead keeps the marker from jumping to a parallel loop of the route). Returns
     * [fromIndex] when there is no usable position or route.
     */
    fun nearestIndex(
        route: List<LatLon>,
        position: LatLon?,
        fromIndex: Int = 0,
        window: Int = 80
    ): Int {
        if (route.isEmpty() || position == null) return fromIndex.coerceIn(0, maxOf(0, route.size - 1))
        val start = (fromIndex - 5).coerceAtLeast(0)
        val end = min(route.size - 1, fromIndex + window)
        var best = start
        var bestD = Double.MAX_VALUE
        for (i in start..end) {
            val d = CarProjection.distanceMeters(position, route[i])
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        return best
    }

    /** Builds one frame from the engine state the car screen collects. */
    fun build(
        location: DriverLocation?,
        hud: NavHud?,
        option: RouteOption?,
        radars: List<Radar>,
        alerts: List<SabreAlert>,
        speedLimitKmh: Int?,
        overSpeed: Boolean,
        routeStartIndex: Int = 0
    ): CarMapFrame {
        val position = location?.let { LatLon(it.lat, it.lon) }
            ?.takeIf { it.lat.isFinite() && it.lon.isFinite() }
        val route = option?.geometry.orEmpty()
        val start = if (route.isEmpty()) 0 else nearestIndex(route, position, routeStartIndex)
        return CarMapFrame(
            position = position,
            headingDeg = location?.headingDeg?.takeIf { it.isFinite() } ?: 0.0,
            speedMps = location?.speedMps?.takeIf { it.isFinite() }?.toDouble(),
            route = route,
            routeStartIndex = start,
            maneuverPoint = hud?.maneuverPoint,
            markers = markers(radars, alerts, position),
            speedLimitKmh = speedLimitKmh,
            overSpeed = overSpeed,
            navigating = option != null
        )
    }
}
