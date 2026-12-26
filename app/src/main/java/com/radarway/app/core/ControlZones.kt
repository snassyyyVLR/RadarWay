package com.radarway.app.core

import org.json.JSONObject

/**
 * A generic "Zone de contrôle" of the legal edition: a ROAD SECTION (polyline) around a camera,
 * normalised from the OSM road geometry — never a circle centred on the camera point, and the
 * camera position itself is not part of the displayed geometry (the section midpoint is a plain
 * road point).
 */
data class ControlZone(
    val id: String,
    /** Road polyline [start → end]; at least 2 points. */
    val points: List<LatLon>,
    /** Target half-length of the section around the camera, in metres (1500 fixed, 5000 section). */
    val halfLengthMeters: Double
) {
    val isEmpty: Boolean get() = points.size < 2

    /** Plain road point used as the alert position: the middle vertex of the section. */
    val midpoint: LatLon
        get() = points[points.size / 2]
}

/**
 * Pure zone geometry of the legal edition.
 *
 * The zones themselves come from the generated road-section asset
 * (`assets/data/control-zones-fr.json` for the `legal` flavour: per camera the OSM road polyline
 * section along its road, merged along the same road axis — see `tools/zones/`). This object
 * parses that asset, builds a section for a SABRE camera report from its heading, and answers the
 * distance to the section (0 on the road corridor: inside the zone).
 */
object ControlZones {
    /** Half-length of a fixed / mobile / red-light camera zone. */
    const val FIXED_HALF_M: Double = 1_500.0
    /** Half-length of an average-speed section camera zone. */
    const val SECTION_HALF_M: Double = 5_000.0
    /** Road corridor half-width (metres): the zone is "inside" while the driver is this close to the section. */
    const val CORRIDOR_M: Double = 25.0
    /** Alert source of the generic zone alerts. */
    const val ZONE_ALERT_SOURCE: String = "zone_control"
    /** Id prefix of the zones: "zone:" + radar number. */
    const val ZONE_ID_PREFIX: String = "zone:"

    /**
     * Parses the generated zone asset (`{"zones":[{"id":"zone:12001","pts":[[lat,lon],...]}]}`)
     * into zones: `id` non-blank, at least 2 valid points (lat -90..90, lon -180..180), other
     * fields optional (`half_m`, default [FIXED_HALF_M]). Never throws: null / blank / corrupt
     * JSON or malformed entries are skipped; duplicate ids keep the first.
     */
    fun parseZones(json: String?): List<ControlZone> {
        if (json.isNullOrBlank()) return emptyList()
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return emptyList()
        }
        val array = root.optJSONArray("zones") ?: return emptyList()
        val out = ArrayList<ControlZone>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            if (id.isEmpty() || !seen.add(id)) continue
            val pts = obj.optJSONArray("pts") ?: continue
            val points = ArrayList<LatLon>(pts.length())
            for (j in 0 until pts.length()) {
                val pair = pts.optJSONArray(j) ?: continue
                val lat = pair.optDouble(0, Double.NaN)
                val lon = pair.optDouble(1, Double.NaN)
                if (lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
                    points += LatLon(lat, lon)
                }
            }
            if (points.size < 2) continue
            val half = obj.optDouble("half_m", FIXED_HALF_M).let { if (it.isFinite() && it > 0.0) it else FIXED_HALF_M }
            out += ControlZone(id = id, points = points, halfLengthMeters = half)
        }
        return out
    }

    /** The zone of an official radar from the parsed asset index (null when it has no road section). */
    fun zoneForRadar(radar: Radar, byId: Map<String, ControlZone>): ControlZone? =
        byId["$ZONE_ID_PREFIX${radar.number}"]

    /**
     * Zone of a SABRE camera report: a straight road section along the report's [headingDeg]
     * (bearings 0–360 clockwise from north) — half-length [FIXED_HALF_M], or [SECTION_HALF_M]
     * for a SECTION_CONTROL report. Null when the heading is unknown (no geometry, no zone).
     */
    fun fromCameraAlert(alert: SabreAlert): ControlZone? {
        if (alert.category != AlertCategory.CAMERA) return null
        val heading = alert.headingDeg?.takeIf { it.isFinite() } ?: return null
        val center = alert.latLon
        if (!center.lat.isFinite() || !center.lon.isFinite()) return null
        val half = if (alert.type == AlertType.SECTION_CONTROL) SECTION_HALF_M else FIXED_HALF_M
        val start = Geo.destination(center, heading + 180.0, half)
        val end = Geo.destination(center, heading, half)
        return ControlZone(
            id = "zone:sabre:${alert.id}",
            points = listOf(start, center, end),
            halfLengthMeters = half
        )
    }

    /**
     * Distance in metres from [driver] to the polyline [points] (closest point on any segment).
     * POSITIVE_INFINITY for fewer than 2 points or non-finite inputs. Planar approximation in a
     * local equirectangular frame around the driver's latitude (consistent with [Geo.distanceMeters]).
     */
    fun distanceToPath(driver: LatLon, points: List<LatLon>): Double {
        if (points.size < 2 || !driver.lat.isFinite() || !driver.lon.isFinite()) {
            return Double.POSITIVE_INFINITY
        }
        val metersPerDegLat = 111_194.9
        val metersPerDegLon = metersPerDegLat * Math.cos(Math.toRadians(driver.lat))
        var best = Double.POSITIVE_INFINITY
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val bx = (b.lon - a.lon) * metersPerDegLon
            val by = (b.lat - a.lat) * metersPerDegLat
            val px = (driver.lon - a.lon) * metersPerDegLon
            val py = (driver.lat - a.lat) * metersPerDegLat
            val lenSq = bx * bx + by * by
            val t = if (lenSq > 0.0) ((px * bx + py * by) / lenSq).coerceIn(0.0, 1.0) else 0.0
            val dx = px - bx * t
            val dy = py - by * t
            val d = kotlin.math.sqrt(dx * dx + dy * dy)
            if (d < best) best = d
        }
        return best
    }

    /**
     * Distance from [driver] to the zone: 0 while inside the road corridor of the section
     * (within [CORRIDOR_M] of the polyline), otherwise the distance to the section minus the
     * corridor. POSITIVE_INFINITY for an empty zone / non-finite driver.
     */
    fun distanceTo(driver: LatLon, zone: ControlZone): Double {
        val raw = distanceToPath(driver, zone.points)
        if (!raw.isFinite()) return Double.POSITIVE_INFINITY
        return (raw - CORRIDOR_M).coerceAtLeast(0.0)
    }

    /** True when [driver] is inside the zone (on the road corridor of the section). */
    fun contains(driver: LatLon, zone: ControlZone): Boolean = distanceTo(driver, zone) <= 0.0

    /**
     * The single generic zone alert for [zone]: source = ZONE_ALERT_SOURCE, id = zone.id, type =
     * AlertType.ZONE_CONTROL, rawType = "ZONE_CONTROL", lat/lon = the section midpoint (a plain
     * road point, not a camera position), zonePath = the section points, headingDeg = null,
     * streetName = "", reportTs = 0, confirmTs = null, speedLimitKmh = null, origin =
     * SabreAlert.Origin.OFFICIAL_CSV, hidden = false. Every zone alert is identical apart from
     * its road section.
     */
    fun toAlert(zone: ControlZone): SabreAlert {
        val mid = zone.midpoint
        return SabreAlert(
            source = ZONE_ALERT_SOURCE,
            id = zone.id,
            type = AlertType.ZONE_CONTROL,
            rawType = "ZONE_CONTROL",
            lat = mid.lat,
            lon = mid.lon,
            headingDeg = null,
            streetName = "",
            reportTs = 0L,
            confirmTs = null,
            nConfirmations = null,
            responseAccepted = null,
            speedLimitKmh = null,
            origin = SabreAlert.Origin.OFFICIAL_CSV,
            hidden = false,
            zonePath = zone.points
        )
    }
}
