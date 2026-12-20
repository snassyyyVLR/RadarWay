package com.radarway.app.core

/** Kind of fixed device in the official "Liste des radars fixes en France" CSV. */
enum class RadarKind(val code: String, val label: String) {
    ETF("ETF", "Fixed speed camera"),
    ETD("ETD", "Discriminating speed camera (heavy vehicles)"),
    ETT("ETT", "New-generation fixed camera (speed or red light)"),
    ETU("ETU", "Urban new-generation fixed camera"),
    ETVM("ETVM", "Average-speed section camera"),
    ETFR("ETFR", "Red-light camera"),
    ETPN("ETPN", "Level-crossing camera"),
    OTHER("", "Other radar");

    companion object {
        fun fromCode(raw: String?): RadarKind {
            val s = raw?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.code == s && it != OTHER } ?: OTHER
        }
    }
}

/**
 * One row of the official dataset.
 *
 * The CSV has no direction/road fields; [lat]/[lon] are WGS84 decimal degrees.
 * [commissioned] is the raw `Date de mise en service` string (`dd/MM/yyyy HH:mm`).
 */
data class Radar(
    val number: String,
    val kind: RadarKind,
    val rawKind: String,
    val commissionedRaw: String,
    val vmaKmh: Int?,
    val lat: Double,
    val lon: Double
) {
    val latLon: LatLon get() = LatLon(lat, lon)
    val id: String get() = "official:$number"
}

/** Metadata shipped next to the CSV in `assets/data/radars-fixes-france.meta.json`. */
data class RadarDatasetMeta(
    val title: String = "",
    val source: String = "",
    val datasetUrl: String = "",
    val resourceUrl: String = "",
    val license: String = "",
    val attribution: String = "",
    val updated: String = "",
    val fetchedAt: String = "",
    val bytes: Long = 0,
    val sha256: String = ""
)

/** Aggregate of an imported dataset. */
data class RadarImportSummary(
    val totalRows: Int,
    val parsed: Int,
    val skipped: Int,
    val byKind: Map<RadarKind, Int>,
    val meta: RadarDatasetMeta
)
