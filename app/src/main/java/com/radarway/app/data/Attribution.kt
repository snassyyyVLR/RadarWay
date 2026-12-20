package com.radarway.app.data

import com.radarway.app.core.RadarDatasetMeta

/** Attribution required when official radar data is displayed (Licence Ouverte 2.0). */
const val OFFICIAL_RADAR_ATTRIBUTION: String =
    "Source : Ministère de l'Intérieur / data.gouv.fr — Licence Ouverte 2.0"

/** Attribution required when OpenStreetMap-derived map data is displayed (ODbL). */
const val OSM_ATTRIBUTION: String = "© OpenStreetMap contributors (ODbL)"

/** Attribution of the raster/vector tiles served by the default MapLibre style. */
const val MAPLIBRE_STYLE_ATTRIBUTION: String = "OpenFreeMap / OpenMapTiles © OpenStreetMap contributors"

/**
 * Short label for the loaded official dataset, e.g. `Radars fixes — France (mise à jour 2025-12-30)`.
 *
 * The date comes from [RadarDatasetMeta.updated] (ISO-8601 prefix) and falls back to
 * [RadarDatasetMeta.fetchedAt]; when neither carries a date the label has no date suffix.
 */
fun radarDatasetLabel(meta: RadarDatasetMeta): String {
    val date = isoDatePart(meta.updated).ifEmpty { isoDatePart(meta.fetchedAt) }
    return if (date.isEmpty()) {
        "Radars fixes — France"
    } else {
        "Radars fixes — France (mise à jour $date)"
    }
}

/** Display-ready attribution for [meta], falling back to [OFFICIAL_RADAR_ATTRIBUTION]. */
fun radarAttribution(meta: RadarDatasetMeta): String = OfficialRadarParser.attribute(meta.attribution)

/**
 * First 10 characters of an ISO-8601 date-time when they look like `yyyy-MM-dd`, else `""`.
 */
fun isoDatePart(timestamp: String?): String {
    val text = timestamp?.trim().orEmpty()
    if (text.length < 10) return ""
    val head = text.substring(0, 10)
    val digits = head.count { it.isDigit() }
    val shapeOk = head[4] == '-' && head[7] == '-' && digits == 8
    return if (shapeOk) head else ""
}
