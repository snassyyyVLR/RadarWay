package com.radarway.app.core

/**
 * Duplicate SABRE reports around official radars: crowd-sourced police / camera reports that sit
 * next to a fixed radar the app already shows. They stay in the alert list — drawn greyed-out on
 * the map — but are flagged [SabreAlert.hidden] so the proximity banner, the beeper, spoken
 * alerts and the risk score ignore them.
 *
 * Pure Kotlin (no Android), unit-tested in `AlertShadowingTest`.
 */
object AlertShadowing {

    /** A SABRE police / camera report this close to an official radar duplicates it. */
    const val DUPLICATE_RADIUS_METERS = 150.0

    /**
     * True when [alert] duplicates one of [radars]: a SABRE-origin alert of category POLICE or
     * CAMERA within [radiusMeters] of an official radar. Official radars themselves, other
     * categories (hazards, accidents, …) and other origins are never duplicates.
     */
    fun isDuplicate(
        alert: SabreAlert,
        radars: List<Radar>,
        radiusMeters: Double = DUPLICATE_RADIUS_METERS
    ): Boolean {
        if (alert.origin != SabreAlert.Origin.SABRE) return false
        if (alert.category != AlertCategory.POLICE && alert.category != AlertCategory.CAMERA) return false
        if (!alert.lat.isFinite() || !alert.lon.isFinite()) return false
        val radius = if (radiusMeters.isFinite() && radiusMeters > 0.0) radiusMeters else DUPLICATE_RADIUS_METERS
        for (radar in radars) {
            if (!radar.lat.isFinite() || !radar.lon.isFinite()) continue
            if (Geo.distanceMeters(alert.latLon, radar.latLon) <= radius) return true
        }
        return false
    }

    /** Copies of [alerts] with [SabreAlert.hidden] set on the duplicates of [radars]. */
    fun markHidden(
        radars: List<Radar>,
        alerts: List<SabreAlert>,
        radiusMeters: Double = DUPLICATE_RADIUS_METERS
    ): List<SabreAlert> = alerts.map { alert ->
        val hidden = isDuplicate(alert, radars, radiusMeters)
        if (hidden == alert.hidden) alert else alert.copy(hidden = hidden)
    }
}
