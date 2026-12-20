package com.radarway.app.core

/** SABRE broadcast protocol v1.2 constants (see research/02-sabre-ecosystem.md §3). */
object SabreProtocol {
    const val HANDSHAKE_ACTION = "app.sabre.HANDSHAKE"
    const val DISCOVERY_RESPONSE_ACTION = "app.sabre.DISCOVERY_RESPONSE"
    const val FETCH_RESPONSE_ACTION = "app.sabre.FETCH_RESPONSE"
    const val PROTOCOL_VERSION = 1
    const val PLUGIN_PACKAGE_PREFIX = "app.sabre."
    const val RECEIVER_CLASS_SUFFIX = ".MainBroadcastReceiver"

    /** `heading_deg` value meaning "unknown direction" (Highway Radar convention). */
    const val HEADING_UNKNOWN = -720.0

    /** Per-batch reply timeout used by the host while collecting `n_batches` messages. */
    const val BATCH_TIMEOUT_MS = 12_000L

    /** Handshake reply timeout. */
    const val HANDSHAKE_TIMEOUT_MS = 5_000L
}

/** Driver position as delivered by the location layer (smoothed cursor target). */
data class DriverLocation(
    val lat: Double,
    val lon: Double,
    val headingDeg: Double?,
    val speedMps: Float?,
    val altitudeM: Double?,
    val accuracyM: Float?,
    val timestampMs: Long
) {
    val latLon: LatLon get() = LatLon(lat, lon)
}
