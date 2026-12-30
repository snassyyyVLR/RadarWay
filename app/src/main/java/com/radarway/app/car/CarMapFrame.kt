package com.radarway.app.car

import com.radarway.app.audio.ProximityState
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertType
import com.radarway.app.core.DriverLocation
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.Radar
import com.radarway.app.core.SabreAlert
import com.radarway.app.core.TrafficSegment
import com.radarway.app.drive.NavHud
import com.radarway.app.nav.RouteOption
import com.radarway.app.ui.UiText
import kotlin.math.min

/** Marker families drawn on the car map (camera = red, police = blue, hazard/other = orange). */
enum class CarMarkerKind { CAMERA, POLICE, HAZARD }

/** One marker on the car map. */
data class CarMarker(
    val position: LatLon,
    val kind: CarMarkerKind,
    val distanceMeters: Double = Double.MAX_VALUE
)

/** The proximity alert shown in the car HUD banner (nearest alert inside the rings), or null. */
data class CarAlert(
    val kind: CarMarkerKind,
    val title: String,
    val position: LatLon,
    val distanceMeters: Double,
    val level: ProximityLevel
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
    /** Banner text: the next manoeuvre ("Turn right onto Rue X"), blank when not navigating. */
    val instruction: String = "",
    /** Distance to the end of the current step, NaN when not navigating. */
    val distanceToManeuverMeters: Double = Double.NaN,
    /** Valhalla type of [instruction] (drives the banner arrow). */
    val maneuverType: Int = 0,
    /** The manoeuvre after [instruction] (the "then" line), null when unknown. */
    val nextInstruction: String? = null,
    val nextManeuverType: Int = 0,
    val remainingMeters: Double = Double.NaN,
    val remainingSeconds: Double = Double.NaN,
    val offRoute: Boolean = false,
    val markers: List<CarMarker> = emptyList(),
    val alert: CarAlert? = null,
    val speedLimitKmh: Int? = null,
    val overSpeed: Boolean = false,
    val navigating: Boolean = false,
    /** Connector word before [nextInstruction], in the directions language ("then" / "puis" …). */
    val thenLabel: String = "then",
    /** Traffic-coloured road segments around the driver (empty when the setting is off). */
    val traffic: List<TrafficSegment> = emptyList(),
    /** Fuel price plates around the driver (empty when the setting is off / electric car). */
    val fuel: List<CarFuelMarker> = emptyList()
)

/** Pure builders for the car map frame (no Android, unit-tested in `CarFramesTest`). */
object CarFrames {

    /**
     * Cameras/alerts further than this from the car never reach the frame. The renderer culls
     * the list to the visible viewport of the current camera, and a manually zoomed-out camera
     * can see ~20 km around, so the horizon sits just above that.
     */
    const val MARKER_HORIZON_METERS = 20_000.0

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
        val out = ArrayList<CarMarker>(min(radars.size + alerts.size, 512))
        // Cheap bounding box first: most cameras / alerts are far outside the horizon, so a
        // pair of degree comparisons rejects them without any trigonometry.
        val dLat = if (position != null) maxMeters / CarProjection.METERS_PER_DEG_LAT else 0.0
        val dLon = if (position != null) {
            dLat / kotlin.math.cos(Math.toRadians(position.lat)).coerceAtLeast(0.02)
        } else 0.0
        for (r in radars) {
            val p = r.latLon
            if (position != null) {
                if (kotlin.math.abs(p.lat - position.lat) > dLat ||
                    kotlin.math.abs(p.lon - position.lon) > dLon
                ) continue
                val d = CarProjection.distanceMeters(position, p)
                if (d <= maxMeters) out += CarMarker(p, CarMarkerKind.CAMERA, d)
            } else {
                out += CarMarker(p, CarMarkerKind.CAMERA, Double.MAX_VALUE)
            }
        }
        for (a in alerts) {
            val p = a.latLon
            if (position != null) {
                if (kotlin.math.abs(p.lat - position.lat) > dLat ||
                    kotlin.math.abs(p.lon - position.lon) > dLon
                ) continue
                val d = CarProjection.distanceMeters(position, p)
                if (d <= maxMeters) out += CarMarker(p, markerKind(a.category), d)
            } else {
                out += CarMarker(p, markerKind(a.category), Double.MAX_VALUE)
            }
        }
        return out.sortedBy { it.distanceMeters }
    }

    /**
     * HUD banner for the nearest proximity alert: camera vs police vs hazard, with the name the
     * phone banner uses ("Radar fixe", "Radar signalé", "Police", hazard family) and the level
     * ring colour.
     */
    fun alertOf(state: ProximityState?): CarAlert? {
        val alert = state?.alert ?: return null
        val kind = markerKind(alert.category)
        val title = when {
            alert.type == AlertType.ZONE_CONTROL -> UiText.t("Control zone", "Zone de contrôle")
            alert.category == AlertCategory.CAMERA &&
                alert.origin == SabreAlert.Origin.OFFICIAL_CSV -> UiText.t("Speed camera", "Radar fixe")
            alert.category == AlertCategory.CAMERA -> UiText.t("Camera report", "Radar signalé")
            alert.category == AlertCategory.POLICE -> UiText.t("Police", "Police")
            alert.category == AlertCategory.ACCIDENT -> UiText.t("Accident", "Accident")
            alert.category == AlertCategory.ROAD_HAZARD -> UiText.t("Road hazard", "Danger")
            alert.category == AlertCategory.WEATHER -> UiText.t("Weather", "Météo")
            alert.category == AlertCategory.TRAFFIC -> UiText.t("Traffic", "Circulation")
            else -> UiText.t("Hazard", "Danger")
        }
        return CarAlert(kind, title, LatLon(alert.lat, alert.lon), state.distanceMeters, state.level)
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
        routeStartIndex: Int = 0,
        proximityStates: List<ProximityState> = emptyList(),
        markerCache: CarMarkerCache? = null,
        thenLabel: String = "then",
        traffic: List<TrafficSegment> = emptyList(),
        fuel: List<CarFuelMarker> = emptyList()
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
            instruction = hud?.instruction?.trim().orEmpty(),
            distanceToManeuverMeters = hud?.distanceToManeuverMeters ?: Double.NaN,
            maneuverType = hud?.maneuverType ?: 0,
            nextInstruction = hud?.nextInstruction?.trim()?.takeIf { it.isNotEmpty() },
            nextManeuverType = hud?.nextManeuverType ?: 0,
            remainingMeters = hud?.remainingMeters ?: Double.NaN,
            remainingSeconds = hud?.remainingSeconds ?: Double.NaN,
            offRoute = hud?.offRoute ?: false,
            markers = markerCache?.markers(radars, alerts, position) ?: markers(radars, alerts, position),
            alert = alertOf(proximityStates.firstOrNull()),
            speedLimitKmh = speedLimitKmh,
            overSpeed = overSpeed,
            navigating = option != null,
            thenLabel = thenLabel,
            traffic = traffic,
            fuel = fuel
        )
    }
}

/**
 * Memoises the horizon marker selection of [CarFrames.markers] for the car screen, which builds
 * a frame on every collected engine flow emission (10+ flows, mostly at 1 Hz, some faster).
 *
 * The cache is keyed on the identity of the radar / alert lists and on the car position cell
 * (≈ 500 m): the list is rebuilt only when one of them changes. Distances in a cached list are
 * measured from the cell centre, which is fine because the renderer only uses position and kind.
 *
 * Pure Kotlin, unit-tested in `CarFramesTest`.
 */
class CarMarkerCache(
    private val cellDeg: Double = 0.005,
    private val maxMeters: Double = CarFrames.MARKER_HORIZON_METERS
) {
    private var cachedRadars: List<Radar>? = null
    private var cachedAlerts: List<SabreAlert>? = null
    private var cachedCellLat: Double = Double.NaN
    private var cachedCellLon: Double = Double.NaN
    private var cached: List<CarMarker>? = null

    fun markers(radars: List<Radar>, alerts: List<SabreAlert>, position: LatLon?): List<CarMarker> {
        if (position == null) return CarFrames.markers(radars, alerts, null, maxMeters)
        val cellLat = Math.round(position.lat / cellDeg) * cellDeg
        val cellLon = Math.round(position.lon / cellDeg) * cellDeg
        val hit = cached != null &&
            radars === cachedRadars &&
            alerts === cachedAlerts &&
            cellLat == cachedCellLat &&
            cellLon == cachedCellLon
        if (hit) return cached!!
        val list = CarFrames.markers(radars, alerts, LatLon(cellLat, cellLon), maxMeters)
        cachedRadars = radars
        cachedAlerts = alerts
        cachedCellLat = cellLat
        cachedCellLon = cellLon
        cached = list
        return list
    }
}
