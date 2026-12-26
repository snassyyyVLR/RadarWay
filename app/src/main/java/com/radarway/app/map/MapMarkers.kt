package com.radarway.app.map

import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.FuelPrices
import com.radarway.app.core.FuelStation
import com.radarway.app.core.FuelType
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.Radar
import com.radarway.app.core.RadarKind
import com.radarway.app.core.TrafficLevel
import com.radarway.app.core.TrafficSegment
import com.radarway.app.core.TrafficSheet
import com.radarway.app.core.SabreAlert
import com.radarway.app.core.dedupeKey
import org.json.JSONArray
import org.json.JSONObject

/**
 * GeoJSON builders for the map layers.
 *
 * Everything here is pure Kotlin + `org.json` (no Android framework classes) so the JVM unit tests
 * can exercise it directly: the app's `testOptions.unitTests.isReturnDefaultValues = true` turns any
 * stray `android.*` call into a silent zero, and MapLibre itself is not available on the JVM.
 *
 * Coordinates are emitted in GeoJSON order: `[longitude, latitude]`. Altitude is omitted.
 *
 * The layers read `properties.icon` through `iconImage(Expression.get("icon"))`, so the icon id
 * must always name an image registered by `MapSymbols.registerMarkerImages`.
 */
object MapMarkers {
    /** Top-level property marking which builder produced a feature. */
    const val KIND_ALERT = "alert"
    const val KIND_ZONE = "zone"
    const val KIND_RADAR = "radar"
    const val KIND_CURSOR = "cursor"
    const val KIND_RING = "ring"
    const val KIND_ROUTE = "route"
    const val KIND_DESTINATION = "destination"
    const val KIND_MANEUVER = "maneuver"

    /** Level property used when the driver position is unknown or the alert is far away. */
    const val LEVEL_NONE = ""

    /** Icon id used for alerts and radars whose specific image could not be resolved. */
    const val ICON_ALERT_FALLBACK = "rw_alert"
    const val ICON_RADAR_FALLBACK = "rw_radar_other"
}

/** Icon id for an alert category, optionally carrying a proximity level suffix. */
fun alertIconId(category: AlertCategory, level: ProximityLevel?): String {
    val base = "rw_alert_" + category.name.lowercase()
    return if (level == null) base else base + "_" + level.name.lowercase()
}

/** Per-type marker id: `rw_type_<type code>[_<level>]` — the marker shows the type's own icon. */
fun typeIconId(type: AlertType, level: ProximityLevel?, hidden: Boolean = false): String {
    val base = MarkerImages.TYPE_PREFIX + type.code.lowercase()
    return when {
        hidden -> base + MarkerImages.TYPE_HIDDEN_SUFFIX
        level == null -> base
        else -> base + "_" + level.name.lowercase()
    }
}

/** Icon id for an official radar kind. [RadarKind.OTHER] (empty code) maps to `rw_radar_other`. */
fun radarIconId(kind: RadarKind): String {
    val code = kind.code.trim().lowercase()
    return if (code.isEmpty()) MapMarkers.ICON_RADAR_FALLBACK else "rw_radar_$code"
}

/** `rw_alert_<category>` / `rw_alert_<category>_<level>`, resolved from the category name string. */
fun alertIconId(categoryName: String, levelName: String?): String {
    val base = "rw_alert_$categoryName"
    return if (levelName.isNullOrEmpty()) base else "${base}_$levelName"
}

/**
 * Proximity level of [alert] relative to [driver], or `null` when the driver position is unknown or
 * the alert lies beyond the green ring. Uses the same thresholds as the proximity beeper
 * ([AppSettings.levelFor]).
 */
fun alertLevel(alert: SabreAlert, driver: LatLon?, settings: AppSettings): ProximityLevel? {
    if (driver == null) return null
    return settings.levelFor(Geo.distanceMeters(driver, alert.latLon))
}

/**
 * GeoJSON `FeatureCollection` of every SABRE alert, styled for the `rw-alerts` symbol layer.
 *
 * Properties: `kind` (`alert`), `id` (dedupe key), `type` (wire code), `category` (lowercase enum
 * name, e.g. `road_hazard`), `label` (display label), `source`, `level` (`red|orange|yellow|green`
 * or `""`), `icon` (`rw_alert_<category>[_<level>]`).
 *
 * Zone alerts (`AlertType.ZONE_CONTROL`) are areas, not pins: they are skipped here and drawn by
 * [buildZoneFeatureCollection] instead.
 */
fun buildAlertFeatureCollection(
    alerts: List<SabreAlert>,
    driver: LatLon?,
    settings: AppSettings
): String {
    val features = JSONArray()
    for (alert in alerts) {
        // Legal edition zone alerts are rendered as areas ([buildZoneFeatureCollection]), never
        // as alert pins.
        if (alert.type == AlertType.ZONE_CONTROL) continue
        // Hidden alerts (SABRE duplicates of an official radar) are grey and never carry a
        // proximity-level ring; they are still drawn so the map shows the report exists.
        val level = if (alert.hidden) null else alertLevel(alert, driver, settings)
        val categoryName = alert.category.name.lowercase()
        val levelName = if (level == null) MapMarkers.LEVEL_NONE else level.name.lowercase()
        val properties = JSONObject()
            .put("kind", MapMarkers.KIND_ALERT)
            .put("id", alert.dedupeKey())
            .put("type", alert.type.code)
            .put("category", categoryName)
            .put("label", alert.type.label)
            .put("source", alert.source)
            .put("level", levelName)
            .put("hidden", alert.hidden)
            .put("icon", typeIconId(alert.type, level, hidden = alert.hidden))
        features.put(feature(pointGeometry(alert.lon, alert.lat), properties))
    }
    return featureCollection(features)
}

/**
 * GeoJSON `FeatureCollection` of the legal edition's generic "Zone de contrôle" road sections:
 * one LineString feature per alert whose `type == AlertType.ZONE_CONTROL` and whose `zonePath`
 * holds at least two points (the road section of the zone — never a disc around a camera).
 * Properties: `kind` (`zone`), `id` (alert [dedupeKey]), `label` (the alert type label,
 * "Zone de contrôle"). Alerts of any other type (or without a section) are ignored.
 */
fun buildZoneFeatureCollection(alerts: List<SabreAlert>): String {
    val features = JSONArray()
    for (alert in alerts) {
        if (alert.type != AlertType.ZONE_CONTROL) continue
        val path = alert.zonePath
        if (path.size < 2) continue
        val coords = JSONArray()
        for (p in path) {
            if (!p.lat.isFinite() || !p.lon.isFinite()) continue
            coords.put(JSONArray().put(p.lon).put(p.lat))
        }
        if (coords.length() < 2) continue
        val geometry = JSONObject()
            .put("type", "LineString")
            .put("coordinates", coords)
        val properties = JSONObject()
            .put("kind", MapMarkers.KIND_ZONE)
            .put("id", alert.dedupeKey())
            .put("label", alert.type.label)
        features.put(feature(geometry, properties))
    }
    return featureCollection(features)
}

/**
 * GeoJSON `FeatureCollection` of the traffic-coloured road segments (shared TomTom flow sheet):
 * one LineString feature per [TrafficSegment]; property `level` = "free" / "slow" / "jam" /
 * "closed" (the `rw-traffic` line layer colours by it). Segments with fewer than two valid
 * points are skipped.
 */
fun buildTrafficFeatureCollection(segments: List<TrafficSegment>): String {
    val features = JSONArray()
    for (segment in segments) {
        val coords = JSONArray()
        for (p in segment.points) {
            if (!p.lat.isFinite() || !p.lon.isFinite()) continue
            coords.put(JSONArray().put(p.lon).put(p.lat))
        }
        if (coords.length() < 2) continue
        val geometry = JSONObject()
            .put("type", "LineString")
            .put("coordinates", coords)
        val properties = JSONObject()
            .put("kind", "traffic")
            .put("level", TrafficSheet.levelCode(segment.level))
            .put(
                "color",
                when (segment.level) {
                    TrafficLevel.FREE -> "#2E9E5B"
                    TrafficLevel.SLOW -> "#F2A03D"
                    TrafficLevel.JAM -> "#E53935"
                    TrafficLevel.CLOSED -> "#8E1B1B"
                }
            )
        features.put(feature(geometry, properties))
    }
    return featureCollection(features)
}

/**
 * GeoJSON `FeatureCollection` of the official fixed radars, styled for the `rw-radars` symbol layer.
 *
 * Properties: `kind` (`radar`), `id` (`official:<number>`), `kindCode` (e.g. `ETF`, or `""` for
 * other), `label` (`Radar <kind label>`), `vma` (km/h, `0` when unknown), `icon`
 * (`rw_radar_<kindcode>` or `rw_radar_other`).
 */
fun buildRadarFeatureCollection(radars: List<Radar>): String {
    val features = JSONArray()
    for (radar in radars) {
        val properties = JSONObject()
            .put("kind", MapMarkers.KIND_RADAR)
            .put("id", radar.id)
            .put("kindCode", radar.kind.code)
            .put("label", "Radar ${radar.kind.label}")
            .put("vma", radar.vmaKmh ?: 0)
            .put("icon", radarIconId(radar.kind))
        features.put(feature(pointGeometry(radar.lon, radar.lat), properties))
    }
    return featureCollection(features)
}

/**
 * GeoJSON `FeatureCollection` holding the single driver cursor point.
 *
 * Properties: `kind` (`cursor`), `heading` (degrees clockwise from true north, [0, 360); `0` when
 * the heading is unknown so the arrow stays north-up), `accuracy` (metres, or `-1` when unknown).
 *
 * Always emitted at [cursor] position; when [cursor] has non-finite values the last known good
 * shape is produced with a 0/0 placeholder so the source never receives invalid JSON.
 */
fun buildCursorFeatureCollection(
    cursor: LatLon,
    headingDeg: Double?,
    accuracyM: Float? = null
): String {
    val hasHeading = headingDeg != null && headingDeg.isFinite()
    val heading = if (hasHeading) Geo.normalizeDeg(headingDeg!!) else 0.0
    val lat = if (cursor.lat.isFinite()) cursor.lat else 0.0
    val lon = if (cursor.lon.isFinite()) cursor.lon else 0.0
    val accuracy = if (accuracyM != null && accuracyM.isFinite()) accuracyM.toDouble() else -1.0
    val properties = JSONObject()
        .put("kind", MapMarkers.KIND_CURSOR)
        .put("heading", heading)
        .put("accuracy", accuracy)
    val features = JSONArray().put(feature(pointGeometry(lon, lat), properties))
    return featureCollection(features)
}

/**
 * GeoJSON `Feature` (a `LineString`) that draws a short "heading" whisker from the cursor in the
 * direction the driver is travelling. Used by the `rw-driver-line` layer so the direction of travel
 * is readable even when the cursor icon itself is small.
 */
fun buildDriverPolyline(
    cursor: LatLon,
    headingDeg: Double,
    lengthM: Double = 90.0
): String {
    val heading = if (headingDeg.isFinite()) Geo.normalizeDeg(headingDeg) else 0.0
    val length = if (lengthM.isFinite()) lengthM.coerceIn(1.0, 5_000.0) else 90.0
    val tip = Geo.destination(cursor, heading, length)
    val coordinates = JSONArray()
        .put(JSONArray().put(cursor.lon).put(cursor.lat))
        .put(JSONArray().put(tip.lon).put(tip.lat))
    val geometry = JSONObject()
        .put("type", "LineString")
        .put("coordinates", coordinates)
    val properties = JSONObject()
        .put("kind", MapMarkers.KIND_CURSOR)
        .put("heading", heading)
    return JSONObject()
        .put("type", "Feature")
        .put("properties", properties)
        .put("geometry", geometry)
        .toString()
}

/** Empty `FeatureCollection`, used to clear the alert/radar sources. */
fun emptyFeatureCollection(): String = featureCollection(JSONArray())

/** Distance in metres between two driver positions below which the alert colours need no rebuild. */
const val LEVEL_REBUILD_THRESHOLD_M: Double = 15.0

/**
 * True when the two [buildAlertFeatureCollection] outputs can be considered identical: the same
 * alert set (same dedupe keys, same order) and the driver has not moved enough to change any
 * alert's proximity level. Pure geometry so it is unit-testable.
 */
fun alertsNeedRebuild(
    previous: List<SabreAlert>?,
    previousDriver: LatLon?,
    alerts: List<SabreAlert>,
    driver: LatLon?,
    settings: AppSettings
): Boolean {
    if (previous == null) return true
    if (previous.size != alerts.size) return true
    for (i in alerts.indices) {
        if (previous[i].dedupeKey() != alerts[i].dedupeKey()) return true
        if (previous[i].hidden != alerts[i].hidden) return true
    }
    if (driver == null || previousDriver == null) return driver != previousDriver
    if (Geo.distanceMeters(previousDriver, driver) >= LEVEL_REBUILD_THRESHOLD_M) return true
    // Same position bucket: only a level change can alter the rendering.
    for (alert in alerts) {
        if (alertLevel(alert, previousDriver, settings) != alertLevel(alert, driver, settings)) return true
    }
    return false
}

/** True when the radar list differs (ids or order). */
fun radarsNeedRebuild(previous: List<Radar>?, radars: List<Radar>): Boolean {
    if (previous == null) return true
    if (previous.size != radars.size) return true
    for (i in radars.indices) {
        if (previous[i].id != radars[i].id) return true
    }
    return false
}

/**
 * Icon id of a fuel price plate: [MarkerImages.FUEL_PREFIX] + fuel code + "_" + price digits
 * (e.g. "rw_fuel_gazole_1852"). The digits are [FuelPrices.formatShort] with the decimal dot
 * removed, so 1.879 → 1879 and 2.0 → 2000.
 */
fun fuelIconId(fuel: FuelType, priceEur: Double): String =
    MarkerImages.FUEL_PREFIX + fuel.code + "_" + FuelPrices.formatShort(priceEur).replace(".", "")

/**
 * Icon id → (fuel label, short price text) for every station that has an enabled price, using the
 * same first-enabled-fuel rule as [buildFuelFeatureCollection]. Feeds the runtime bitmap
 * registration in the map controller (`MapSymbols.createFuelPriceIcon`).
 *
 * Insertion-ordered (station order, first station wins for a repeated id) so the result is
 * deterministic. Labels are trimmed and capped at [MapSymbols.FUEL_LABEL_MAX_CHARS] characters.
 */
fun fuelIconSpecs(stations: List<FuelStation>, fuels: List<FuelType>): Map<String, Pair<String, String>> {
    val specs = LinkedHashMap<String, Pair<String, String>>()
    for (station in stations) {
        val fuel = fuels.firstOrNull { station.price(it) != null } ?: continue
        val price = station.price(fuel) ?: continue
        val id = fuelIconId(fuel, price)
        if (id !in specs) {
            val label = fuel.label.trim().take(MapSymbols.FUEL_LABEL_MAX_CHARS)
            specs[id] = label to FuelPrices.formatShort(price)
        }
    }
    return specs
}

/**
 * GeoJSON `FeatureCollection` of fuel-price sign plates for the map layer: one point feature per
 * station that has at least one enabled fuel price. The first fuel of [fuels] the station sells
 * leads the plate (callers pass the enabled fuels with the My Car primary fuel first; the
 * remaining fuels are fallbacks only). [limit] stations nearest to [near] are kept (all, in input
 * order, when [near] is null); stations without an enabled price are skipped. Empty collection
 * when nothing fits.
 *
 * Properties: `label` (display text, e.g. "Gazole 1.879"), `id` (station id), `price` (short
 * price string of the chosen fuel, e.g. `1.879`), `icon` (price plate image id, see
 * [fuelIconId] and [fuelIconSpecs]).
 */
fun buildFuelFeatureCollection(
    stations: List<FuelStation>,
    fuels: List<FuelType>,
    near: LatLon?,
    limit: Int = 25
): String {
    if (limit <= 0) return emptyFeatureCollection()
    // The first fuel of `fuels` the station sells leads the label (callers pass the enabled fuels
    // with the My Car primary fuel first); the remaining fuels are fallbacks only.
    val candidates = ArrayList<FuelFeatureCandidate>()
    for (station in stations) {
        val fuel = fuels.firstOrNull { station.price(it) != null } ?: continue
        val price = station.price(fuel) ?: continue
        candidates += FuelFeatureCandidate(
            station,
            fuel,
            "${fuel.label} ${FuelPrices.formatShort(price)}",
            price
        )
    }
    val selected = if (near == null) {
        candidates
    } else {
        candidates.sortedBy { candidate -> Geo.distanceMeters(near, candidate.station.latLon) }
    }
    val features = JSONArray()
    for (candidate in selected.take(limit)) {
        val station = candidate.station
        val properties = JSONObject()
            .put("id", station.id)
            .put("label", candidate.label)
            .put("price", FuelPrices.formatShort(candidate.price))
            .put("icon", fuelIconId(candidate.fuel, candidate.price))
        features.put(feature(pointGeometry(station.lon, station.lat), properties))
    }
    return featureCollection(features)
}

/** One fuel feature candidate: the station, the enabled fuel that leads its plate, and its price. */
private class FuelFeatureCandidate(
    val station: FuelStation,
    val fuel: FuelType,
    val label: String,
    val price: Double
)

/**
 * GeoJSON `FeatureCollection` of the four proximity rings (RED/ORANGE/YELLOW/GREEN) as closed
 * polygon rings around [center]. Features are emitted largest first so the smaller rings stay on
 * top. Properties: `kind` (`ring`), `level` (`red|orange|yellow|green`), `radius` (metres),
 * `color` (CSS hex, read by the ring layers through `toColor(get("color"))`).
 */
fun buildRingFeatureCollection(
    center: LatLon,
    settings: AppSettings,
    points: Int = 72
): String {
    val rings = listOf(
        ProximityLevel.RED to settings.redDistanceMeters,
        ProximityLevel.ORANGE to settings.orangeDistanceMeters,
        ProximityLevel.YELLOW to settings.yellowDistanceMeters,
        ProximityLevel.GREEN to settings.greenDistanceMeters
    ).filter { (_, radius) -> radius > 0 }.sortedByDescending { (_, radius) -> radius }

    val features = JSONArray()
    for ((level, radius) in rings) {
        val ring = JSONArray()
        for (i in 0..points) {
            val bearing = 360.0 * i / points
            val point = Geo.destination(center, bearing, radius.toDouble())
            ring.put(JSONArray().put(point.lon).put(point.lat))
        }
        val geometry = JSONObject()
            .put("type", "Polygon")
            // GeoJSON Polygon: an array of linear rings; each linear ring is an array of positions.
            .put("coordinates", JSONArray().put(ring))
        val properties = JSONObject()
            .put("kind", MapMarkers.KIND_RING)
            .put("level", level.name.lowercase())
            .put("radius", radius)
            .put("color", ringColorHex(level))
        features.put(feature(geometry, properties))
    }
    return featureCollection(features)
}

/** CSS hex colour of a proximity level — the Signage LevelColors (ui/Theme.kt), shared with the map markers. */
fun ringColorHex(level: ProximityLevel): String = when (level) {
    ProximityLevel.RED -> "#D93025"
    ProximityLevel.ORANGE -> "#E8641B"
    ProximityLevel.YELLOW -> "#E9B100"
    ProximityLevel.GREEN -> "#1E8E4E"
}

/** GeoJSON `FeatureCollection` of `LineString` features, one per polyline in [lines]. */
fun buildLineFeatureCollection(lines: List<List<LatLon>>): String {
    val features = JSONArray()
    for (line in lines) {
        if (line.size < 2) continue
        val coordinates = JSONArray()
        for (point in line) {
            if (!point.lat.isFinite() || !point.lon.isFinite()) continue
            coordinates.put(JSONArray().put(point.lon).put(point.lat))
        }
        if (coordinates.length() < 2) continue
        val geometry = JSONObject()
            .put("type", "LineString")
            .put("coordinates", coordinates)
        val properties = JSONObject().put("kind", MapMarkers.KIND_ROUTE)
        features.put(feature(geometry, properties))
    }
    return featureCollection(features)
}

/**
 * GeoJSON `FeatureCollection` of alternative-route `LineString` features, one per
 * [RadarWayMapController.AltRoute] with at least two finite points. Every feature carries
 * `"id": alt.id` (read back on tap by `queryRenderedFeatures(point, LAYER_ROUTE_ALT)`) plus
 * `kind` (`route`).
 */
fun buildAltRouteFeatureCollection(
    alternatives: List<RadarWayMapController.AltRoute>
): String {
    val features = JSONArray()
    for (alt in alternatives) {
        if (alt.geometry.size < 2) continue
        val coordinates = JSONArray()
        for (point in alt.geometry) {
            if (!point.lat.isFinite() || !point.lon.isFinite()) continue
            coordinates.put(JSONArray().put(point.lon).put(point.lat))
        }
        if (coordinates.length() < 2) continue
        val geometry = JSONObject()
            .put("type", "LineString")
            .put("coordinates", coordinates)
        val properties = JSONObject()
            .put("kind", MapMarkers.KIND_ROUTE)
            .put("id", alt.id)
        features.put(feature(geometry, properties))
    }
    return featureCollection(features)
}

/**
 * GeoJSON `FeatureCollection` holding the single upcoming-manoeuvre point.
 *
 * Properties: `kind` (`maneuver`), `type` (raw Valhalla maneuver type), `rotation` (degrees
 * clockwise from true north the white arrow glyph is rotated to — the approach road heading),
 * `icon` (marker image id resolved by [MapSymbols.markerIconId] and registered by
 * [MapSymbols.registerMarkerImages]).
 */
fun buildManeuverFeatureCollection(
    point: LatLon,
    type: Int,
    iconId: String,
    rotationDeg: Double = 0.0
): String {
    val lat = if (point.lat.isFinite()) point.lat else 0.0
    val lon = if (point.lon.isFinite()) point.lon else 0.0
    val rotation = if (rotationDeg.isFinite()) ((rotationDeg % 360.0) + 360.0) % 360.0 else 0.0
    val properties = JSONObject()
        .put("kind", MapMarkers.KIND_MANEUVER)
        .put("type", type)
        .put("rotation", rotation)
        .put("icon", iconId)
    val feature = feature(pointGeometry(lon, lat), properties)
    return featureCollection(JSONArray().put(feature))
}

/**
 * GeoJSON `FeatureCollection` holding the on-road turn arrow as one `Polygon` feature (a single
 * linear ring). Used by the `rw-maneuver` white fill layer and the `rw-maneuver-outline` dark
 * outline layer; the polygon comes from [TurnArrowShape.arrowPolygon]. Returns an empty
 * collection when the polygon has fewer than three usable points.
 */
fun buildTurnArrowFeatureCollection(polygon: List<LatLon>): String {
    val ring = JSONArray()
    for (p in polygon) {
        if (!p.lat.isFinite() || !p.lon.isFinite()) continue
        ring.put(JSONArray().put(p.lon).put(p.lat))
    }
    if (ring.length() < 3) return emptyFeatureCollection()
    // GeoJSON polygons need an explicitly closed ring.
    val first = ring.optJSONArray(0)
    val last = ring.optJSONArray(ring.length() - 1)
    if (first != null && last != null &&
        (first.optDouble(0) != last.optDouble(0) || first.optDouble(1) != last.optDouble(1))
    ) {
        ring.put(JSONArray().put(first.optDouble(0)).put(first.optDouble(1)))
    }
    val geometry = JSONObject()
        .put("type", "Polygon")
        .put("coordinates", JSONArray().put(ring))
    val properties = JSONObject().put("kind", MapMarkers.KIND_MANEUVER)
    return featureCollection(JSONArray().put(feature(geometry, properties)))
}

/** GeoJSON `FeatureCollection` holding the navigation destination pin. */
fun buildDestinationFeatureCollection(point: LatLon): String {
    val properties = JSONObject()
        .put("kind", MapMarkers.KIND_DESTINATION)
        .put("icon", MarkerImages.DESTINATION)
    val feature = feature(pointGeometry(point.lon, point.lat), properties)
    return featureCollection(JSONArray().put(feature))
}

// --- JSON plumbing -----------------------------------------------------------------------------

private fun featureCollection(features: JSONArray): String = JSONObject()
    .put("type", "FeatureCollection")
    .put("features", features)
    .toString()

private fun feature(geometry: JSONObject, properties: JSONObject): JSONObject = JSONObject()
    .put("type", "Feature")
    .put("properties", properties)
    .put("geometry", geometry)

private fun pointGeometry(lon: Double, lat: Double): JSONObject = JSONObject()
    .put("type", "Point")
    .put("coordinates", JSONArray().put(lon).put(lat))

/** Sanity helper used by tests: every [AlertType] × level maps to an id registered in [MarkerImages]. */
internal fun allAlertIconIds(): List<String> {
    val out = ArrayList<String>()
    for (type in AlertType.entries) {
        out.add(typeIconId(type, null))
        for (level in ProximityLevel.entries) out.add(typeIconId(type, level))
    }
    return out
}

/** Every radar icon id the radar layer can ask for. */
internal fun allRadarIconIds(): List<String> = RadarKind.entries.map { radarIconId(it) }.distinct()

/** Convenience for tests and callers: number of distinct [AlertType] values (31 + UNKNOWN). */
internal fun alertTypeCount(): Int = AlertType.entries.size
