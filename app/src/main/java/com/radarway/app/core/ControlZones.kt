package com.radarway.app.core

/**
 * A generic "Zone de contrôle" of the legal edition: a road area around a camera point that is
 * shown and announced instead of the camera itself (no camera point pin, no camera kind).
 *
 * @property id stable zone id: `zone:<radar.number>` for an official CSV radar,
 * `zone:sabre:<alert.id>` for a SABRE camera report.
 * @property center WGS84 centre of the zone (the camera point).
 * @property radiusMeters radius of the area around [center], in metres.
 */
data class ControlZone(
    val id: String,
    val center: LatLon,
    val radiusMeters: Double
)

/**
 * Pure derivation of the legal edition's zones from the official CSV radars and from the SABRE
 * camera reports, plus the zone geometry helpers and the generic zone alert conversion.
 */
object ControlZones {
    /** Radius of a fixed / mobile / red-light camera zone. */
    const val FIXED_RADIUS_M: Double = 400.0

    /** Radius of an average-speed section zone (the section around the camera point). */
    const val SECTION_RADIUS_M: Double = 2_000.0

    /** Two zones whose centres are closer than this factor × (r1 + r2) are the same zone. */
    const val MERGE_FACTOR: Double = 0.6

    /** Id prefix of zones derived from official CSV radars: "zone:" + radar.number. */
    const val ZONE_ID_PREFIX: String = "zone:"

    /** Id prefix of zones derived from SABRE camera reports: "zone:sabre:" + alert.id. */
    const val SABRE_ZONE_ID_PREFIX: String = "zone:sabre:"

    /** Alert source of the generic zone alerts. */
    const val ZONE_ALERT_SOURCE: String = "zone_control"

    /**
     * Radius of an official radar: [SECTION_RADIUS_M] for average-speed section cameras
     * (kind [RadarKind.ETVM] or raw kind mentioning `ETVM` / `section`), [FIXED_RADIUS_M] otherwise.
     */
    fun radiusFor(radar: Radar): Double {
        val isSection = radar.kind == RadarKind.ETVM ||
            radar.rawKind.contains("etvm", ignoreCase = true) ||
            radar.rawKind.contains("section", ignoreCase = true)
        return if (isSection) SECTION_RADIUS_M else FIXED_RADIUS_M
    }

    /** Radius of a SABRE alert type: [SECTION_RADIUS_M] for [AlertType.SECTION_CONTROL], [FIXED_RADIUS_M] otherwise. */
    fun radiusFor(type: AlertType): Double =
        if (type == AlertType.SECTION_CONTROL) SECTION_RADIUS_M else FIXED_RADIUS_M

    /**
     * One zone per official radar (id "zone:" + radar.number), in input order; a radar whose
     * centre lies within [MERGE_FACTOR] × (r + existing.r) of an already kept zone is skipped
     * (same zone). Radars with non-finite coordinates are skipped.
     */
    fun fromRadars(radars: List<Radar>): List<ControlZone> {
        val kept = ArrayList<ControlZone>()
        for (radar in radars) {
            if (!radar.lat.isFinite() || !radar.lon.isFinite()) continue
            val zone = ControlZone(
                id = ZONE_ID_PREFIX + radar.number,
                center = radar.latLon,
                radiusMeters = radiusFor(radar)
            )
            if (kept.none { overlaps(zone, it) }) kept += zone
        }
        return kept
    }

    /**
     * One zone per camera-category, non-hidden SABRE alert (ids "zone:sabre:" + alert.id),
     * skipping overlaps with [existing] and with the zones kept earlier in the call (same merge
     * rule). Alerts of other categories, hidden alerts and alerts with non-finite coordinates
     * are ignored.
     */
    fun fromCameraAlerts(
        alerts: List<SabreAlert>,
        existing: List<ControlZone> = emptyList()
    ): List<ControlZone> {
        val kept = ArrayList<ControlZone>()
        for (alert in alerts) {
            if (alert.type.category != AlertCategory.CAMERA) continue
            if (alert.hidden) continue
            if (!alert.lat.isFinite() || !alert.lon.isFinite()) continue
            val zone = ControlZone(
                id = SABRE_ZONE_ID_PREFIX + alert.id,
                center = alert.latLon,
                radiusMeters = radiusFor(alert.type)
            )
            if (existing.none { overlaps(zone, it) } && kept.none { overlaps(zone, it) }) {
                kept += zone
            }
        }
        return kept
    }

    /**
     * Distance in metres from [driver] to the zone boundary: 0 while inside the zone, else
     * (distance to the centre − radius), never negative. Non-finite inputs →
     * [Double.POSITIVE_INFINITY].
     */
    fun distanceTo(driver: LatLon, zone: ControlZone): Double {
        if (!isFinite(driver) || !isFinite(zone)) return Double.POSITIVE_INFINITY
        val distance = Geo.distanceMeters(driver, zone.center)
        if (!distance.isFinite()) return Double.POSITIVE_INFINITY
        return (distance - zone.radiusMeters).coerceAtLeast(0.0)
    }

    /** True when [driver] is inside the zone (distance to the centre ≤ radius). */
    fun contains(driver: LatLon, zone: ControlZone): Boolean {
        if (!isFinite(driver) || !isFinite(zone)) return false
        return Geo.distanceMeters(driver, zone.center) <= zone.radiusMeters
    }

    /**
     * The single generic zone alert for [zone]: source = [ZONE_ALERT_SOURCE], id = zone.id,
     * type = [AlertType.ZONE_CONTROL], rawType = "ZONE_CONTROL", lat/lon = the centre,
     * headingDeg = null, streetName = "", reportTs = 0, confirmTs = null, speedLimitKmh = null,
     * zoneRadiusMeters = zone.radiusMeters, origin = [SabreAlert.Origin.OFFICIAL_CSV],
     * hidden = false. Nothing else (no speed limit, no camera kind) is copied: every zone alert
     * is identical apart from its position and radius.
     */
    fun toAlert(zone: ControlZone): SabreAlert = SabreAlert(
        source = ZONE_ALERT_SOURCE,
        id = zone.id,
        type = AlertType.ZONE_CONTROL,
        rawType = "ZONE_CONTROL",
        lat = zone.center.lat,
        lon = zone.center.lon,
        headingDeg = null,
        streetName = "",
        reportTs = 0L,
        confirmTs = null,
        nConfirmations = null,
        responseAccepted = null,
        speedLimitKmh = null,
        origin = SabreAlert.Origin.OFFICIAL_CSV,
        hidden = false,
        zoneRadiusMeters = zone.radiusMeters
    )

    /** Overlap test: centres within [MERGE_FACTOR] × (r1 + r2), boundary included. */
    private fun overlaps(a: ControlZone, b: ControlZone): Boolean =
        Geo.distanceMeters(a.center, b.center) <= MERGE_FACTOR * (a.radiusMeters + b.radiusMeters)

    private fun isFinite(point: LatLon): Boolean = point.lat.isFinite() && point.lon.isFinite()

    private fun isFinite(zone: ControlZone): Boolean =
        isFinite(zone.center) && zone.radiusMeters.isFinite()
}
