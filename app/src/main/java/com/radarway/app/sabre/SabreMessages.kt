package com.radarway.app.sabre

import com.radarway.app.core.AlertType
import com.radarway.app.core.SabreAlert
import com.radarway.app.core.SabreProtocol
import org.json.JSONArray
import org.json.JSONObject

/**
 * SABRE wire messages (protocol v1.2, research/02-sabre-ecosystem.md §3).
 *
 * Pure Kotlin on top of `org.json` (Android framework at runtime, `testImplementation` on the
 * JVM) so every function here is unit-testable without Robolectric. Nothing in this file touches
 * Android classes.
 */

/** Immutable description of a SABRE plugin, parsed from its discovery reply. */
data class PluginInfo(
    val id: String,
    val name: String,
    val packageName: String,
    val version: String? = null,
    val supportedSources: List<String> = emptyList(),
    val requestAction: String,
    val reportAction: String,
    val confirmAction: String? = null,
    val discardAction: String? = null,
    val shutdownAction: String? = null,
    val alternativeStartupActivity: String? = null,
    val protocolVersion: Int? = null
)

/**
 * Host -> plugin discovery handshake message body (sent as the `data` extra).
 *
 * [hostPackage] and [hostName] are optional non-standard fields that newer plugins (SABRE Plus
 * after v1.11.1, WzSabre 2.x) use to address the reply and to run their host-consent prompt.
 */
fun buildHandshakeRequest(hostPackage: String? = null, hostName: String? = null): String {
    val obj = JSONObject()
        .put("protocol_version", SabreProtocol.PROTOCOL_VERSION)
        .put("response_action", SabreProtocol.DISCOVERY_RESPONSE_ACTION)
    if (!hostPackage.isNullOrBlank()) obj.put("host_package", hostPackage)
    if (!hostName.isNullOrBlank()) obj.put("host_name", hostName)
    return obj.toString()
}

/**
 * Discovery reply, validated per research §5.4: `package_name` must start with `app.sabre.` and
 * equal the package we handshook with; `id`, `supported_sources`, `request_action` and
 * `report_action` must be non-empty.
 *
 * `protocol_version` is the major version; a reply with a different major version is rejected
 * (the protocol has no negotiation, v1.x only).
 *
 * Returns `null` for anything malformed; never throws.
 */
fun parseHandshakeResponse(json: String?, handshookPackage: String): PluginInfo? {
    if (json.isNullOrBlank()) return null
    val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null

    val packageName = obj.optStringOrNull("package_name") ?: return null
    if (!packageName.startsWith(SabreProtocol.PLUGIN_PACKAGE_PREFIX)) return null
    if (packageName != handshookPackage) return null

    val id = obj.optStringOrNull("id") ?: return null
    val requestAction = obj.optStringOrNull("request_action") ?: return null
    val reportAction = obj.optStringOrNull("report_action") ?: return null

    val sources = parseSupportedSources(obj.opt("supported_sources"))
    if (sources.isEmpty()) return null

    val protocolVersion = obj.optIntOrNull("protocol_version")
    if (protocolVersion != null && protocolVersion != SabreProtocol.PROTOCOL_VERSION) return null

    return PluginInfo(
        id = id,
        name = obj.optStringOrNull("name") ?: id,
        packageName = packageName,
        version = obj.optStringOrNull("version"),
        supportedSources = sources,
        requestAction = requestAction,
        reportAction = reportAction,
        confirmAction = obj.optStringOrNull("confirm_action"),
        discardAction = obj.optStringOrNull("discard_action"),
        shutdownAction = obj.optStringOrNull("shutdown_action"),
        alternativeStartupActivity = obj.optStringOrNull("alternative_startup_activity"),
        protocolVersion = protocolVersion
    )
}

/**
 * `supported_sources` is specified as an array of `{id, name}` objects; some plugins (and the
 * RadarWay tests) send plain strings. Both are accepted; other entries are skipped.
 */
private fun parseSupportedSources(raw: Any?): List<String> {
    val array = raw as? JSONArray ?: return emptyList()
    val out = LinkedHashSet<String>()
    for (i in 0 until array.length()) {
        when (val entry = array.opt(i)) {
            is String -> entry.trim().takeIf { it.isNotEmpty() }?.let { out += it }
            is JSONObject -> entry.optStringOrNull("id")?.let { out += it }
            else -> Unit
        }
    }
    return out.toList()
}

/** Host -> plugin fetch request body. */
fun buildFetchRequest(
    requestId: String,
    lat: Double,
    lon: Double,
    radiusM: Double,
    responseAction: String
): String =
    JSONObject()
        .put("request_id", requestId)
        .put("lat", lat)
        .put("lon", lon)
        .put("radius_m", radiusM)
        .put("response_action", responseAction)
        .toString()

/** Plugin -> host fetch reply, either one batch or a terminal error. */
sealed interface FetchReply {
    data class Batch(
        val requestId: String,
        val nBatches: Int,
        val batchId: Int,
        val alerts: List<SabreAlert>
    ) : FetchReply

    data class Error(val requestId: String, val message: String) : FetchReply
}

/**
 * Parses one fetch reply. Exactly one of `error_message` (non-empty string) and `response`
 * must be present; a reply for another `request_id` or a malformed body yields `null`.
 */
fun parseFetchReply(json: String?, expectedRequestId: String): FetchReply? {
    if (json.isNullOrBlank()) return null
    val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
    val requestId = obj.optStringOrNull("request_id") ?: return null
    if (requestId != expectedRequestId) return null

    // `error_message` is `null` in every good reply: read it as a nullable String (org.json's
    // optString turns JSON null into the string "null", which used to reject every valid batch).
    val errorMessage = (obj.opt("error_message") as? String)?.trim()?.takeIf { it.isNotEmpty() }
    val response = obj.opt("response") as? JSONObject

    return when {
        errorMessage != null && response != null -> null
        errorMessage != null -> FetchReply.Error(requestId, errorMessage)
        response != null -> {
            val nBatches = response.optIntOrNull("n_batches") ?: return null
            val batchId = response.optIntOrNull("batch_id") ?: return null
            if (nBatches < 1 || batchId < 0) return null
            val alerts = AlertWireParser().parseAlerts(response.opt("alerts") as? JSONArray ?: JSONArray())
            FetchReply.Batch(requestId, nBatches, batchId, alerts)
        }
        else -> null
    }
}

/**
 * Lenient parser for inbound SABRE alerts (plugins such as SABRE Plus add fields and omit
 * optional ones). Required fields: `alert_source`, `alert_id`, `type` (any string), finite
 * `lat`/`lon`. Anything invalid makes [parseAlert] return `null` so the caller can skip the
 * alert and keep the rest of the batch.
 */
class AlertWireParser {

    fun parseAlert(obj: JSONObject?): SabreAlert? {
        if (obj == null) return null
        val source = obj.optStringOrNull("alert_source") ?: return null
        val id = optId(obj.opt("alert_id")) ?: return null
        val rawType = runCatching { obj.opt("type") }.getOrNull()?.let { wireString(it) }.orEmpty()
        if (rawType.isBlank()) return null
        val lat = optFiniteDouble(obj.opt("lat")) ?: return null
        val lon = optFiniteDouble(obj.opt("lon")) ?: return null

        return SabreAlert(
            source = source,
            id = id,
            type = AlertType.fromWire(rawType),
            rawType = rawType,
            lat = lat,
            lon = lon,
            headingDeg = normalizeHeading(optFiniteDouble(obj.opt("heading_deg"))),
            streetName = runCatching { obj.opt("street_name") }.getOrNull()?.let { wireString(it) }.orEmpty(),
            reportTs = epochMillis(obj.opt("report_ts")) ?: 0L,
            confirmTs = epochMillis(obj.opt("confirm_ts")),
            nConfirmations = obj.optIntOrNull("n_confirmations")?.takeIf { it >= 0 },
            responseAccepted = optBoolean(obj.opt("is_response_accepted")),
            speedLimitKmh = optFiniteDouble(obj.opt("speed_limit"))?.let { Math.round(it).toInt() },
            origin = SabreAlert.Origin.SABRE
        )
    }

    fun parseAlerts(arr: JSONArray?): List<SabreAlert> {
        if (arr == null) return emptyList()
        val out = ArrayList<SabreAlert>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.opt(i) as? JSONObject ?: continue
            parseAlert(item)?.let { out += it }
        }
        return out
    }
}

/** `heading_deg` normalization: `-720.0`, out-of-range, NaN or absent becomes `null`. */
internal fun normalizeHeading(deg: Double?): Double? {
    if (deg == null || deg.isNaN() || deg.isInfinite()) return null
    if (deg == SabreProtocol.HEADING_UNKNOWN) return null
    if (deg < -360.0 || deg > 360.0) return null
    val normalized = ((deg % 360.0) + 360.0) % 360.0
    return if (normalized == 0.0) 0.0 else normalized
}

/** SABRE timestamps are epoch seconds (some plugins send millis); output is epoch millis. */
internal fun epochMillis(raw: Any?): Long? {
    val value: Long = when (raw) {
        null, JSONObject.NULL -> return null
        is Number -> raw.toLong()
        is String -> raw.trim().toLongOrNull() ?: return null
        else -> return null
    }
    if (value <= 0L) return null
    return if (value > MILLIS_THRESHOLD) value else value * 1000L
}

private const val MILLIS_THRESHOLD = 100_000_000_000L

/** Host -> plugin report body. `type` is the corrected wire code ([AlertType.wireCode]). */
fun buildReportRequest(
    lat: Double,
    lon: Double,
    headingDeg: Double,
    altitudeM: Double,
    type: AlertType,
    isOpposite: Boolean,
    timeDeltaS: Int,
    test: Boolean
): String =
    JSONObject()
        .put("lat", lat)
        .put("lon", lon)
        .put("heading_deg", headingDeg)
        .put("altitude_m", altitudeM)
        .put("type", type.wireCode)
        .put("is_opposite", isOpposite)
        .put("time_delta_s", timeDeltaS)
        .put("test", test)
        .toString()

/** Host -> plugin confirmation body; `alert_id` must be one received in a fetch reply. */
fun buildConfirmRequest(lat: Double, lon: Double, alertId: String, test: Boolean): String =
    buildAcknowledgeRequest(lat, lon, alertId, test)

/** Host -> plugin discard body. */
fun buildDiscardRequest(lat: Double, lon: Double, alertId: String, test: Boolean): String =
    buildAcknowledgeRequest(lat, lon, alertId, test)

private fun buildAcknowledgeRequest(lat: Double, lon: Double, alertId: String, test: Boolean): String =
    JSONObject()
        .put("lat", lat)
        .put("lon", lon)
        .put("alert_id", alertId)
        .put("test", test)
        .toString()

/**
 * Shutdown is an *empty* broadcast on the plugin's `shutdown_action` (research §3.6), so there is
 * no JSON body. Kept as a function so callers use the same `data` extra path for every message.
 */
fun buildShutdownExtra(): String = ""

/** Discovery handshake and the startup "extra" are the same message (spec §3.1/§3.2). */
fun buildDiscoveryHandshakeRequestExtra(): String = buildHandshakeRequest()

// ---------------------------------------------------------------------------------------------
// Small lenient JSON accessors
// ---------------------------------------------------------------------------------------------

/** Trimmed non-empty string value, or `null` when absent / JSON null / blank / not a string. */
private fun JSONObject.optStringOrNull(key: String): String? {
    val value = runCatching { opt(key) }.getOrNull() ?: return null
    val s = when (value) {
        is String -> value
        else -> return null
    }
    return s.trim().takeIf { it.isNotEmpty() }
}

/** Int value only when the key is present with a numeric (or numeric string) value. */
private fun JSONObject.optIntOrNull(key: String): Int? {
    val value = runCatching { opt(key) }.getOrNull() ?: return null
    return when (value) {
        is Number -> value.toInt()
        is String -> value.trim().toIntOrNull()
        else -> null
    }
}

/** `alert_id` may be a string or a number (plugins differ); both become a non-blank string. */
private fun optId(raw: Any?): String? = when (raw) {
    null, JSONObject.NULL -> null
    is String -> raw.trim().takeIf { it.isNotEmpty() }
    is Number -> raw.toString().takeIf { it.isNotBlank() }
    else -> null
}

/** Lenient numeric read: JSON numbers and numeric strings; NaN/infinities are rejected. */
private fun optFiniteDouble(raw: Any?): Double? {
    val d = when (raw) {
        null, JSONObject.NULL -> return null
        is Number -> raw.toDouble()
        is String -> raw.trim().toDoubleOrNull() ?: return null
        else -> return null
    }
    return d.takeIf { it.isFinite() }
}

private fun optBoolean(raw: Any?): Boolean? = when (raw) {
    null, JSONObject.NULL -> null
    is Boolean -> raw
    is String -> when (raw.trim().lowercase()) {
        "true" -> true
        "false" -> false
        else -> null
    }
    else -> null
}

private fun wireString(raw: Any?): String = when (raw) {
    null, JSONObject.NULL -> ""
    is String -> raw.trim()
    else -> raw.toString().trim()
}
