package com.radarway.app.data

import com.radarway.app.core.AlertSound
import com.radarway.app.core.AppSettings
import com.radarway.app.core.CarEnergy
import com.radarway.app.core.DirectionsLanguage
import com.radarway.app.core.FuelType
import com.radarway.app.core.ThemeMode
import com.radarway.app.core.VehicleProfile
import com.radarway.app.core.VehicleType
import com.radarway.app.nav.EtaCalibration
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * JSON (de)serialisation of the whole [AppSettings] object.
 *
 * [SettingsStore] persists the result under a single DataStore key. The codec is deliberately
 * forgiving when reading: corrupt JSON, wrong value types, unknown keys, unknown sound names and
 * missing fields all fall back to the [AppSettings] defaults instead of throwing.
 */

/** Serialise these settings to a single JSON object string. */
fun AppSettings.toJson(): String {
    val obj = JSONObject()
    obj.put(KEY_BEEP_ENABLED, beepEnabled)
    obj.put(KEY_BEEP_DISTANCE, beepDistanceMeters)
    obj.put(KEY_BEEP_REPEAT, beepRepeatSeconds)
    obj.put(KEY_VIBRATION_ENABLED, vibrationEnabled)
    obj.put(KEY_RED_DISTANCE, redDistanceMeters)
    obj.put(KEY_ORANGE_DISTANCE, orangeDistanceMeters)
    obj.put(KEY_YELLOW_DISTANCE, yellowDistanceMeters)
    obj.put(KEY_GREEN_DISTANCE, greenDistanceMeters)

    val beep = JSONObject()
    for ((typeCode, enabled) in perAlertBeep) beep.put(typeCode, enabled)
    obj.put(KEY_PER_ALERT_BEEP, beep)

    val sound = JSONObject()
    for ((typeCode, alertSound) in perAlertSound) sound.put(typeCode, alertSound.name)
    obj.put(KEY_PER_ALERT_SOUND, sound)

    obj.put(KEY_SABRE_ENABLED, sabreEnabled)
    obj.put(KEY_SABRE_PLUGIN_PACKAGE, sabrePluginPackage ?: JSONObject.NULL)

    val sources = JSONArray()
    for (source in sabreEnabledSources.sorted()) sources.put(source)
    obj.put(KEY_SABRE_ENABLED_SOURCES, sources)

    obj.put(KEY_FETCH_INTERVAL, fetchIntervalSeconds)
    obj.put(KEY_FOLLOW_DRIVER, followDriver)
    obj.put(KEY_SHOW_OFFICIAL_RADARS, showOfficialRadars)
    obj.put(KEY_SHOW_SABRE_ALERTS, showSabreAlerts)
    obj.put(KEY_SHOW_PROXIMITY_RINGS, showProximityRings)
    obj.put(KEY_BUILDINGS_2D, buildings2d)
    obj.put(KEY_SNAP_TO_ROAD, snapToRoad)
    obj.put(KEY_SHOW_RISK_COUNTER, showRiskCounter)
    obj.put(KEY_CAMERA_BEEP_ONLY_OVERSPEED, cameraBeepOnlyWhenSpeeding)
    obj.put(KEY_OVERSPEED_FLASH_ENABLED, overspeedFlashEnabled)
    obj.put(KEY_OVERSPEED_FLASH_COUNT, overspeedFlashCount)
    obj.put(KEY_OVERSPEED_TOLERANCE, overspeedToleranceKmh)
    obj.put(KEY_SPEED_LIMIT_LOOKUP, speedLimitLookupEnabled)
    obj.put(KEY_AVOID_TOLLS, avoidTolls)
    obj.put(KEY_AVOID_ROAD_CLOSURES, avoidRoadClosures)
    obj.put(KEY_SHOW_RISK_ROUTE, showRiskRoute)
    obj.put(KEY_TRAFFIC_AWARE_ROUTING, trafficAwareRouting)
    obj.put(KEY_OFFLINE_POI_INDEX, offlinePoiIndexEnabled)
    obj.put(KEY_USE_FUSED_LOCATION, useFusedLocation)
    obj.put(KEY_THEME_MODE, themeMode.name)
    obj.put(KEY_ROTATE_MAP_WITH_HEADING, rotateMapWithHeading)
    obj.put(KEY_KEEP_SCREEN_ON, keepScreenOn)
    obj.put(KEY_ONBOARDING_DONE, onboardingDone)
    obj.put(KEY_VOICE_GUIDANCE_ENABLED, voiceGuidanceEnabled)
    obj.put(KEY_VOICE_LESS_CHATTY, voiceLessChatty)
    obj.put(KEY_ALERT_VOICE_ENABLED, alertVoiceEnabled)
    obj.put(KEY_ALERT_VOICE_OUTSIDE_NAV, alertVoiceOutsideNavigation)
    obj.put(KEY_NIGHT_DIMMING_ENABLED, nightDimmingEnabled)
    obj.put(KEY_NOW_PLAYING_BANNER, nowPlayingBanner)
    obj.put(KEY_VOICE_NAME, voiceName ?: JSONObject.NULL)
    obj.put(KEY_DIRECTIONS_LANGUAGE, directionsLanguage.tag)
    obj.put(KEY_UPDATE_CHECK_URL, updateCheckUrl)
    obj.put(KEY_UPDATE_CHECK_TOKEN, updateCheckToken ?: JSONObject.NULL)
    obj.put(KEY_ETA_FACTOR, etaFactor)
    obj.put(KEY_ETA_SAMPLES, etaSamples)
    obj.put(KEY_DRIVER_SCORE_ENABLED, driverScoreEnabled)
    val fuels = JSONArray()
    for (code in fuelTypesEnabled.sorted()) fuels.put(code)
    obj.put(KEY_FUEL_TYPES_ENABLED, fuels)
    obj.put(KEY_FUEL_PRICE_ON_MAP, fuelPriceOnMap)
    obj.put(KEY_FUEL_LONG_TRIP_HOURS, fuelLongTripHours)
    obj.put(KEY_CAR_ENERGY, carEnergy)
    obj.put(KEY_UI_LANGUAGE, uiLanguage)
    obj.put(KEY_TRAFFIC_COLOURS_ON_MAP, trafficColoursOnMap)
    obj.put(KEY_VEHICLE_TYPE, vehicleType)
    obj.put(KEY_VEHICLE_HEIGHT, vehicleHeightM)
    obj.put(KEY_VEHICLE_WIDTH, vehicleWidthM)
    obj.put(KEY_VEHICLE_LENGTH, vehicleLengthM)
    obj.put(KEY_VEHICLE_WEIGHT, vehicleWeightT)
    obj.put(KEY_VEHICLE_AXLE_LOAD, vehicleAxleLoadT)
    obj.put(KEY_VEHICLE_AXLE_COUNT, vehicleAxleCount)
    obj.put(KEY_VEHICLE_HAZMAT, vehicleHazmat)
    return obj.toString()
}

/**
 * Parse settings written by [toJson]. `null`, blank, non-object or corrupt JSON yields
 * [AppSettings] defaults; unknown keys are ignored.
 */
fun settingsFromJson(json: String?): AppSettings {
    if (json.isNullOrBlank()) return AppSettings()
    val obj = try {
        JSONObject(json)
    } catch (e: JSONException) {
        return AppSettings()
    }
    val defaults = AppSettings()
    return AppSettings(
        beepEnabled = obj.bool(KEY_BEEP_ENABLED, defaults.beepEnabled),
        beepDistanceMeters = obj.int(KEY_BEEP_DISTANCE, defaults.beepDistanceMeters),
        beepRepeatSeconds = obj.int(KEY_BEEP_REPEAT, defaults.beepRepeatSeconds),
        vibrationEnabled = obj.bool(KEY_VIBRATION_ENABLED, defaults.vibrationEnabled),
        redDistanceMeters = obj.int(KEY_RED_DISTANCE, defaults.redDistanceMeters),
        orangeDistanceMeters = obj.int(KEY_ORANGE_DISTANCE, defaults.orangeDistanceMeters),
        yellowDistanceMeters = obj.int(KEY_YELLOW_DISTANCE, defaults.yellowDistanceMeters),
        greenDistanceMeters = obj.int(KEY_GREEN_DISTANCE, defaults.greenDistanceMeters),
        perAlertBeep = readBeepMap(obj),
        perAlertSound = readSoundMap(obj),
        sabreEnabled = obj.bool(KEY_SABRE_ENABLED, defaults.sabreEnabled),
        sabrePluginPackage = obj.nullableText(KEY_SABRE_PLUGIN_PACKAGE)?.takeIf { it.isNotBlank() },
        sabreEnabledSources = readSources(obj),
        fetchIntervalSeconds = obj.int(KEY_FETCH_INTERVAL, defaults.fetchIntervalSeconds),
        followDriver = obj.bool(KEY_FOLLOW_DRIVER, defaults.followDriver),
        showOfficialRadars = obj.bool(KEY_SHOW_OFFICIAL_RADARS, defaults.showOfficialRadars),
        showSabreAlerts = obj.bool(KEY_SHOW_SABRE_ALERTS, defaults.showSabreAlerts),
        showProximityRings = obj.bool(KEY_SHOW_PROXIMITY_RINGS, defaults.showProximityRings),
        buildings2d = obj.bool(KEY_BUILDINGS_2D, defaults.buildings2d),
        snapToRoad = obj.bool(KEY_SNAP_TO_ROAD, defaults.snapToRoad),
        showRiskCounter = obj.bool(KEY_SHOW_RISK_COUNTER, defaults.showRiskCounter),
        cameraBeepOnlyWhenSpeeding = obj.bool(KEY_CAMERA_BEEP_ONLY_OVERSPEED, defaults.cameraBeepOnlyWhenSpeeding),
        overspeedFlashEnabled = obj.bool(KEY_OVERSPEED_FLASH_ENABLED, defaults.overspeedFlashEnabled),
        overspeedFlashCount = obj.int(KEY_OVERSPEED_FLASH_COUNT, defaults.overspeedFlashCount).coerceIn(1, 6),
        overspeedToleranceKmh = obj.int(KEY_OVERSPEED_TOLERANCE, defaults.overspeedToleranceKmh).coerceIn(0, 40),
        speedLimitLookupEnabled = obj.bool(KEY_SPEED_LIMIT_LOOKUP, defaults.speedLimitLookupEnabled),
        avoidTolls = obj.bool(KEY_AVOID_TOLLS, defaults.avoidTolls),
        avoidRoadClosures = obj.bool(KEY_AVOID_ROAD_CLOSURES, defaults.avoidRoadClosures),
        showRiskRoute = obj.bool(KEY_SHOW_RISK_ROUTE, defaults.showRiskRoute),
        trafficAwareRouting = obj.bool(KEY_TRAFFIC_AWARE_ROUTING, defaults.trafficAwareRouting),
        offlinePoiIndexEnabled = obj.bool(KEY_OFFLINE_POI_INDEX, defaults.offlinePoiIndexEnabled),
        useFusedLocation = obj.bool(KEY_USE_FUSED_LOCATION, defaults.useFusedLocation),
        themeMode = ThemeMode.fromName(obj.nullableText(KEY_THEME_MODE)),
        rotateMapWithHeading = obj.bool(KEY_ROTATE_MAP_WITH_HEADING, defaults.rotateMapWithHeading),
        keepScreenOn = obj.bool(KEY_KEEP_SCREEN_ON, defaults.keepScreenOn),
        onboardingDone = obj.bool(KEY_ONBOARDING_DONE, defaults.onboardingDone),
        voiceGuidanceEnabled = obj.bool(KEY_VOICE_GUIDANCE_ENABLED, defaults.voiceGuidanceEnabled),
        voiceLessChatty = obj.bool(KEY_VOICE_LESS_CHATTY, defaults.voiceLessChatty),
        alertVoiceEnabled = obj.bool(KEY_ALERT_VOICE_ENABLED, defaults.alertVoiceEnabled),
        alertVoiceOutsideNavigation = obj.bool(KEY_ALERT_VOICE_OUTSIDE_NAV, defaults.alertVoiceOutsideNavigation),
        nightDimmingEnabled = obj.bool(KEY_NIGHT_DIMMING_ENABLED, defaults.nightDimmingEnabled),
        nowPlayingBanner = obj.bool(KEY_NOW_PLAYING_BANNER, defaults.nowPlayingBanner),
        voiceName = obj.nullableText(KEY_VOICE_NAME)?.takeIf { it.isNotBlank() },
        directionsLanguage = DirectionsLanguage.fromTag(obj.nullableText(KEY_DIRECTIONS_LANGUAGE)),
        updateCheckUrl = migrateUpdateCheckUrl(obj.nullableText(KEY_UPDATE_CHECK_URL), defaults.updateCheckUrl),
        updateCheckToken = obj.nullableText(KEY_UPDATE_CHECK_TOKEN)?.trim()?.takeIf { it.isNotBlank() },
        etaFactor = obj.optDouble(KEY_ETA_FACTOR, defaults.etaFactor).let { v ->
            if (v.isFinite()) v.coerceIn(EtaCalibration.MIN_FACTOR, EtaCalibration.MAX_FACTOR) else defaults.etaFactor
        },
        etaSamples = obj.int(KEY_ETA_SAMPLES, defaults.etaSamples).coerceAtLeast(0),
        driverScoreEnabled = obj.bool(KEY_DRIVER_SCORE_ENABLED, defaults.driverScoreEnabled),
        fuelTypesEnabled = readFuelTypes(obj, defaults.fuelTypesEnabled),
        fuelPriceOnMap = obj.bool(KEY_FUEL_PRICE_ON_MAP, defaults.fuelPriceOnMap),
        fuelLongTripHours = obj.int(KEY_FUEL_LONG_TRIP_HOURS, defaults.fuelLongTripHours)
            .coerceIn(FUEL_LONG_TRIP_MIN_HOURS, FUEL_LONG_TRIP_MAX_HOURS),
        carEnergy = CarEnergy.fromCode(obj.nullableText(KEY_CAR_ENERGY)).code,
        uiLanguage = readUiLanguage(obj),
        trafficColoursOnMap = obj.bool(KEY_TRAFFIC_COLOURS_ON_MAP, defaults.trafficColoursOnMap),
        vehicleType = VehicleType.fromCode(obj.nullableText(KEY_VEHICLE_TYPE)).code,
        vehicleHeightM = obj.doubleClamped(KEY_VEHICLE_HEIGHT, defaults.vehicleHeightM, VehicleProfile.MIN_HEIGHT_M, VehicleProfile.MAX_HEIGHT_M),
        vehicleWidthM = obj.doubleClamped(KEY_VEHICLE_WIDTH, defaults.vehicleWidthM, VehicleProfile.MIN_WIDTH_M, VehicleProfile.MAX_WIDTH_M),
        vehicleLengthM = obj.doubleClamped(KEY_VEHICLE_LENGTH, defaults.vehicleLengthM, VehicleProfile.MIN_LENGTH_M, VehicleProfile.MAX_LENGTH_M),
        vehicleWeightT = obj.doubleClamped(KEY_VEHICLE_WEIGHT, defaults.vehicleWeightT, VehicleProfile.MIN_WEIGHT_T, VehicleProfile.MAX_WEIGHT_T),
        vehicleAxleLoadT = obj.doubleClamped(KEY_VEHICLE_AXLE_LOAD, defaults.vehicleAxleLoadT, VehicleProfile.MIN_AXLE_LOAD_T, VehicleProfile.MAX_AXLE_LOAD_T),
        vehicleAxleCount = obj.int(KEY_VEHICLE_AXLE_COUNT, defaults.vehicleAxleCount)
            .coerceIn(VehicleProfile.MIN_AXLE_COUNT, VehicleProfile.MAX_AXLE_COUNT),
        vehicleHazmat = obj.bool(KEY_VEHICLE_HAZMAT, defaults.vehicleHazmat)
    )
}

/** Object-style entry point for callers that prefer `SettingsCodec.encode(...)`. */
object SettingsCodec {
    fun encode(settings: AppSettings): String = settings.toJson()
    fun decode(json: String?): AppSettings = settingsFromJson(json)
}

/**
 * Releases live in the main `snassyyyVLR/RadarWay` repository; builds up to 0.17-hotfix-2 stored
 * the old fork repository URL in the persisted settings JSON, which made the update check fail
 * (the fork is private) even after the app switched to the main repository. A stored URL that
 * still points at the fork is replaced by the current default.
 */
private const val LEGACY_UPDATE_REPO_SEGMENT = "/RadarWay-Reskin/"

internal fun migrateUpdateCheckUrl(stored: String?, default: String): String {
    val url = stored?.trim().orEmpty()
    if (url.isEmpty()) return default
    if (url.contains(LEGACY_UPDATE_REPO_SEGMENT, ignoreCase = true)) return default
    return url
}

// -------------------------------------------------------------------------------------------
// Keys
// -------------------------------------------------------------------------------------------

private const val KEY_BEEP_ENABLED = "beepEnabled"
private const val KEY_BEEP_DISTANCE = "beepDistanceMeters"
private const val KEY_BEEP_REPEAT = "beepRepeatSeconds"
private const val KEY_VIBRATION_ENABLED = "vibrationEnabled"
private const val KEY_RED_DISTANCE = "redDistanceMeters"
private const val KEY_ORANGE_DISTANCE = "orangeDistanceMeters"
private const val KEY_YELLOW_DISTANCE = "yellowDistanceMeters"
private const val KEY_GREEN_DISTANCE = "greenDistanceMeters"
private const val KEY_PER_ALERT_BEEP = "perAlertBeep"
private const val KEY_PER_ALERT_SOUND = "perAlertSound"
private const val KEY_SABRE_ENABLED = "sabreEnabled"
private const val KEY_SABRE_PLUGIN_PACKAGE = "sabrePluginPackage"
private const val KEY_SABRE_ENABLED_SOURCES = "sabreEnabledSources"
private const val KEY_FETCH_INTERVAL = "fetchIntervalSeconds"
private const val KEY_FOLLOW_DRIVER = "followDriver"
private const val KEY_SHOW_OFFICIAL_RADARS = "showOfficialRadars"
private const val KEY_SHOW_SABRE_ALERTS = "showSabreAlerts"
private const val KEY_SHOW_PROXIMITY_RINGS = "showProximityRings"
private const val KEY_BUILDINGS_2D = "buildings2d"
private const val KEY_SNAP_TO_ROAD = "snapToRoad"
private const val KEY_SHOW_RISK_COUNTER = "showRiskCounter"
private const val KEY_CAMERA_BEEP_ONLY_OVERSPEED = "cameraBeepOnlyWhenSpeeding"
private const val KEY_OVERSPEED_FLASH_ENABLED = "overspeedFlashEnabled"
private const val KEY_OVERSPEED_FLASH_COUNT = "overspeedFlashCount"
private const val KEY_OVERSPEED_TOLERANCE = "overspeedToleranceKmh"
private const val KEY_SPEED_LIMIT_LOOKUP = "speedLimitLookupEnabled"
private const val KEY_AVOID_TOLLS = "avoidTolls"
private const val KEY_AVOID_ROAD_CLOSURES = "avoidRoadClosures"
private const val KEY_SHOW_RISK_ROUTE = "showRiskRoute"
private const val KEY_USE_FUSED_LOCATION = "useFusedLocation"
private const val KEY_THEME_MODE = "themeMode"
private const val KEY_ROTATE_MAP_WITH_HEADING = "rotateMapWithHeading"
private const val KEY_KEEP_SCREEN_ON = "keepScreenOn"
private const val KEY_ONBOARDING_DONE = "onboardingDone"
private const val KEY_VOICE_GUIDANCE_ENABLED = "voiceGuidanceEnabled"
private const val KEY_VOICE_LESS_CHATTY = "voiceLessChatty"
private const val KEY_ALERT_VOICE_ENABLED = "alertVoiceEnabled"
private const val KEY_ALERT_VOICE_OUTSIDE_NAV = "alertVoiceOutsideNavigation"
private const val KEY_NIGHT_DIMMING_ENABLED = "nightDimmingEnabled"
private const val KEY_NOW_PLAYING_BANNER = "nowPlayingBanner"
private const val KEY_VOICE_NAME = "voiceName"
private const val KEY_DIRECTIONS_LANGUAGE = "directionsLanguage"
private const val KEY_UPDATE_CHECK_URL = "updateCheckUrl"
private const val KEY_UPDATE_CHECK_TOKEN = "updateCheckToken"
private const val KEY_ETA_FACTOR = "etaFactor"
private const val KEY_ETA_SAMPLES = "etaSamples"
private const val KEY_DRIVER_SCORE_ENABLED = "driverScoreEnabled"
private const val KEY_FUEL_TYPES_ENABLED = "fuelTypesEnabled"
private const val KEY_FUEL_PRICE_ON_MAP = "fuelPriceOnMap"
private const val KEY_FUEL_LONG_TRIP_HOURS = "fuelLongTripHours"
private const val KEY_CAR_ENERGY = "carEnergy"
private const val KEY_UI_LANGUAGE = "uiLanguage"
private const val KEY_TRAFFIC_COLOURS_ON_MAP = "trafficColoursOnMap"

/** UI language code: "system", "en" or "fr"; anything else falls back to "system". */
private fun readUiLanguage(obj: JSONObject): String {
    val raw = obj.nullableText(KEY_UI_LANGUAGE)?.trim()?.lowercase()
    return if (raw == "en" || raw == "fr" || raw == "system") raw else "system"
}
private const val KEY_VEHICLE_TYPE = "vehicleType"
private const val KEY_VEHICLE_HEIGHT = "vehicleHeightM"
private const val KEY_VEHICLE_WIDTH = "vehicleWidthM"
private const val KEY_VEHICLE_LENGTH = "vehicleLengthM"
private const val KEY_VEHICLE_WEIGHT = "vehicleWeightT"
private const val KEY_VEHICLE_AXLE_LOAD = "vehicleAxleLoadT"
private const val KEY_VEHICLE_AXLE_COUNT = "vehicleAxleCount"
private const val KEY_VEHICLE_HAZMAT = "vehicleHazmat"

/** A finite JSON number clamped to [min]..[max]; anything missing or unreadable gives [fallback]. */
private fun JSONObject.doubleClamped(key: String, fallback: Double, min: Double, max: Double): Double {
    val value = if (has(key) && !isNull(key)) optDouble(key, Double.NaN) else Double.NaN
    return if (value.isFinite()) value.coerceIn(min, max) else fallback
}

/** Fuel types enabled for the fuel-price display (unknown codes ignored). */
private fun readFuelTypes(obj: JSONObject, fallback: Set<String>): Set<String> {
    val array = obj.optJSONArray(KEY_FUEL_TYPES_ENABLED) ?: return fallback
    val known = FuelType.entries.map { it.code }.toSet()
    val result = LinkedHashSet<String>()
    for (i in 0 until array.length()) {
        val code = (array.opt(i) as? String)?.trim()?.lowercase() ?: continue
        if (code in known) result.add(code)
    }
    return result
}

internal const val FUEL_LONG_TRIP_MIN_HOURS = 1
internal const val FUEL_LONG_TRIP_MAX_HOURS = 12
private const val KEY_TRAFFIC_AWARE_ROUTING = "trafficAwareRouting"
private const val KEY_OFFLINE_POI_INDEX = "offlinePoiIndexEnabled"

// -------------------------------------------------------------------------------------------
// Field readers: wrong types behave like missing fields (default is returned)
// -------------------------------------------------------------------------------------------

private fun JSONObject.value(key: String): Any? = if (has(key) && !isNull(key)) opt(key) else null

private fun JSONObject.bool(key: String, fallback: Boolean): Boolean = when (val v = value(key)) {
    is Boolean -> v
    is String -> v.trim().lowercase().toBooleanStrictOrNull() ?: fallback
    else -> fallback
}

private fun JSONObject.int(key: String, fallback: Int): Int = when (val v = value(key)) {
    is Number -> v.toInt()
    is String -> v.trim().toIntOrNull() ?: fallback
    else -> fallback
}

private fun JSONObject.nullableText(key: String): String? = when (val v = value(key)) {
    is String -> v
    is Number, is Boolean -> v.toString()
    else -> null
}

private fun readBeepMap(obj: JSONObject): Map<String, Boolean> {
    val map = obj.optJSONObject(KEY_PER_ALERT_BEEP) ?: return emptyMap()
    val result = LinkedHashMap<String, Boolean>()
    for (key in map.keys()) {
        if (key.isBlank() || map.isNull(key)) continue
        val v = map.opt(key)
        val enabled = when (v) {
            is Boolean -> v
            is String -> v.trim().lowercase().toBooleanStrictOrNull() ?: continue
            else -> continue
        }
        result[key] = enabled
    }
    return result
}

private fun readSoundMap(obj: JSONObject): Map<String, AlertSound> {
    val map = obj.optJSONObject(KEY_PER_ALERT_SOUND) ?: return emptyMap()
    val result = LinkedHashMap<String, AlertSound>()
    for (key in map.keys()) {
        if (key.isBlank() || map.isNull(key)) continue
        val raw = map.opt(key) as? String ?: continue
        // Unknown or blank sound names fall back to CLASSIC_BEEP via AlertSound.fromName.
        result[key] = AlertSound.fromName(raw.trim())
    }
    return result
}

private fun readSources(obj: JSONObject): Set<String> {
    val array = obj.optJSONArray(KEY_SABRE_ENABLED_SOURCES) ?: return emptySet()
    val result = LinkedHashSet<String>()
    for (i in 0 until array.length()) {
        val source = array.opt(i) as? String ?: continue
        if (source.isNotBlank()) result.add(source)
    }
    return result
}
