package com.radarway.app.core

/**
 * Normalised alert coming from a SABRE plugin (inbound) or from the local fixed-radar CSV, or
 * created locally when the user reports something.
 *
 * @property source SABRE `alert_source` (plugin-declared source id), e.g. `waze`, `chp`, `lcs`.
 * @property id SABRE `alert_id` unique within [source].
 * @property rawType the wire `type` string as received (kept for debugging/forwarding).
 * @property headingDeg `null` when the plugin sent `-720.0` (unknown direction).
 * @property reportTs epoch milliseconds (SABRE wire value is epoch seconds; converted on parse).
 * @property confirmTs epoch milliseconds of the last confirmation, or null.
 * @property nConfirmations SABRE v1.1 optional field, null when absent.
 * @property responseAccepted SABRE v1.1 optional field `is_response_accepted`, null when absent.
 * @property speedLimitKmh SABRE v1.1 optional field, null when absent.
 * @property category high-level family for colour/icon/sound.
 * @property origin where the alert came from: SABRE plugin, official CSV, or local report.
 */
data class SabreAlert(
    val source: String,
    val id: String,
    val type: AlertType,
    val rawType: String,
    val lat: Double,
    val lon: Double,
    val headingDeg: Double?,
    val streetName: String,
    val reportTs: Long,
    val confirmTs: Long?,
    val nConfirmations: Int? = null,
    val responseAccepted: Boolean? = null,
    val speedLimitKmh: Int? = null,
    val origin: Origin = Origin.SABRE,
    /**
     * Duplicate of an official radar (crowd-sourced police / camera report next to it, see
     * [AlertShadowing]): drawn greyed on the map, ignored by the proximity banner, the beeper,
     * spoken alerts and the risk score.
     */
    val hidden: Boolean = false,
    /**
     * Legal edition zone alert: radius in metres of the generic "Zone de contrôle" area around
     * [lat]/[lon]. 0 for every normal (point) alert — the proximity distance is then measured to
     * the point; with a radius it is measured to the zone boundary (0 while inside the zone).
     * Superseded by [zonePath] when a road section is known.
     */
    val zoneRadiusMeters: Double = 0.0,
    /**
     * Legal edition zone alert: the road section polyline of the zone (start → end). When it has
     * at least two points the proximity distance is measured to this section (0 on the road
     * corridor, i.e. inside the zone).
     */
    val zonePath: List<LatLon> = emptyList()
) {
    enum class Origin { SABRE, OFFICIAL_CSV, LOCAL_REPORT }

    val latLon: LatLon get() = LatLon(lat, lon)
    val category: AlertCategory get() = type.category
}

/** Stable dedupe key for SABRE alerts: `(alert_source, alert_id)`. */
fun SabreAlert.dedupeKey(): String = "$source\u0000$id"
