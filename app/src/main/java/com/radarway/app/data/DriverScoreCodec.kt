package com.radarway.app.data

import com.radarway.app.core.DriverProfile
import com.radarway.app.core.DriverProfileColors
import com.radarway.app.core.DriverScoreData
import com.radarway.app.core.ScoredTrip
import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON (de)serialisation of the whole [DriverScoreData] object: profiles, the current profile id
 * and the trip summaries.
 *
 * [DriverScoreStore] persists the result under a single DataStore key. Like [SettingsCodec], the
 * codec is deliberately forgiving when reading: corrupt JSON, wrong value types, unknown keys and
 * missing fields fall back to defaults or skip the broken entry instead of throwing.
 */

/** Current JSON format version written by [toJson]. */
private const val FORMAT_VERSION = 1

/** Serialise driver-score data (profiles, current profile, trip summaries) to one JSON object string. */
fun DriverScoreData.toJson(): String {
    val obj = JSONObject()
    obj.put(KEY_VERSION, FORMAT_VERSION)

    val profileArray = JSONArray()
    for (profile in profiles) {
        val entry = JSONObject()
        entry.put(KEY_ID, profile.id)
        entry.put(KEY_NAME, profile.name)
        entry.put(KEY_COLOR, profile.colorArgb)
        profileArray.put(entry)
    }
    obj.put(KEY_PROFILES, profileArray)

    obj.put(KEY_CURRENT_PROFILE_ID, currentProfileId ?: JSONObject.NULL)

    val tripArray = JSONArray()
    for (trip in trips) {
        val entry = JSONObject()
        entry.put(KEY_ID, trip.id)
        entry.put(KEY_PROFILE_ID, trip.profileId)
        entry.put(KEY_STARTED_AT_MS, trip.startedAtMs)
        entry.put(KEY_ENDED_AT_MS, trip.endedAtMs)
        entry.put(KEY_DISTANCE_METERS, trip.distanceMeters)
        entry.put(KEY_MOVING_SECONDS, trip.movingSeconds)
        entry.put(KEY_SCORE, trip.score)
        entry.put(KEY_OVERSPEED_SECONDS, trip.overspeedSeconds)
        entry.put(KEY_OVERSPEED_EXCESS_KMH_SECONDS, trip.overspeedExcessKmhSeconds)
        entry.put(KEY_HARSH_ACCELERATIONS, trip.harshAccelerations)
        entry.put(KEY_HARSH_BRAKINGS, trip.harshBrakings)
        entry.put(KEY_HARSH_CORNERS, trip.harshCorners)
        tripArray.put(entry)
    }
    obj.put(KEY_TRIPS, tripArray)

    return obj.toString()
}

/**
 * Parse [toJson] output. `null`, blank, non-object or corrupt JSON yields an empty
 * [DriverScoreData]; unknown keys are ignored and malformed entries are skipped. Never throws.
 */
fun driverScoreFromJson(json: String?): DriverScoreData {
    if (json.isNullOrBlank()) return DriverScoreData()
    val obj = try {
        JSONObject(json)
    } catch (e: Exception) {
        return DriverScoreData()
    }
    val profiles = readProfiles(obj)
    val profileIds = profiles.mapTo(HashSet()) { it.id }
    val currentProfileId = obj.textValue(KEY_CURRENT_PROFILE_ID)?.takeIf { it in profileIds }
    return DriverScoreData(
        profiles = profiles,
        currentProfileId = currentProfileId,
        trips = readTrips(obj)
    )
}

/** Object-style entry point mirroring [SettingsCodec]. */
object DriverScoreCodec {
    fun encode(data: DriverScoreData): String = data.toJson()
    fun decode(json: String?): DriverScoreData = driverScoreFromJson(json)
}

// -------------------------------------------------------------------------------------------
// Keys
// -------------------------------------------------------------------------------------------

private const val KEY_VERSION = "version"
private const val KEY_PROFILES = "profiles"
private const val KEY_CURRENT_PROFILE_ID = "currentProfileId"
private const val KEY_TRIPS = "trips"
private const val KEY_ID = "id"
private const val KEY_PROFILE_ID = "profileId"
private const val KEY_NAME = "name"
private const val KEY_COLOR = "color"
private const val KEY_STARTED_AT_MS = "startedAtMs"
private const val KEY_ENDED_AT_MS = "endedAtMs"
private const val KEY_DISTANCE_METERS = "distanceMeters"
private const val KEY_MOVING_SECONDS = "movingSeconds"
private const val KEY_SCORE = "score"
private const val KEY_OVERSPEED_SECONDS = "overspeedSeconds"
private const val KEY_OVERSPEED_EXCESS_KMH_SECONDS = "overspeedExcessKmhSeconds"
private const val KEY_HARSH_ACCELERATIONS = "harshAccelerations"
private const val KEY_HARSH_BRAKINGS = "harshBrakings"
private const val KEY_HARSH_CORNERS = "harshCorners"

// -------------------------------------------------------------------------------------------
// Entry readers: wrong types behave like missing fields (the default is used)
// -------------------------------------------------------------------------------------------

private fun readProfiles(obj: JSONObject): List<DriverProfile> {
    val array = obj.optJSONArray(KEY_PROFILES) ?: return emptyList()
    val result = ArrayList<DriverProfile>()
    val seenIds = HashSet<String>()
    for (i in 0 until array.length()) {
        val entry = array.optJSONObject(i) ?: continue
        val id = entry.textValue(KEY_ID)?.takeIf { it.isNotBlank() } ?: continue
        val name = entry.textValue(KEY_NAME)?.takeIf { it.isNotBlank() } ?: continue
        if (!seenIds.add(id)) continue
        val color = entry.numberValue(KEY_COLOR)?.toInt() ?: DriverProfileColors.PALETTE.first()
        result.add(DriverProfile(id = id, name = name, colorArgb = color))
    }
    return result
}

private fun readTrips(obj: JSONObject): List<ScoredTrip> {
    val array = obj.optJSONArray(KEY_TRIPS) ?: return emptyList()
    val result = ArrayList<ScoredTrip>()
    val seenIds = HashSet<String>()
    for (i in 0 until array.length()) {
        val entry = array.optJSONObject(i) ?: continue
        val id = entry.textValue(KEY_ID)?.takeIf { it.isNotBlank() } ?: continue
        val profileId = entry.textValue(KEY_PROFILE_ID)?.takeIf { it.isNotBlank() } ?: continue
        if (!seenIds.add(id)) continue
        result.add(
            ScoredTrip(
                id = id,
                profileId = profileId,
                startedAtMs = entry.nonNegativeLong(KEY_STARTED_AT_MS),
                endedAtMs = entry.nonNegativeLong(KEY_ENDED_AT_MS),
                distanceMeters = entry.nonNegativeDouble(KEY_DISTANCE_METERS),
                movingSeconds = entry.nonNegativeDouble(KEY_MOVING_SECONDS),
                score = entry.intInRange(KEY_SCORE, 0, 100),
                overspeedSeconds = entry.nonNegativeDouble(KEY_OVERSPEED_SECONDS),
                overspeedExcessKmhSeconds = entry.nonNegativeDouble(KEY_OVERSPEED_EXCESS_KMH_SECONDS),
                harshAccelerations = entry.intInRange(KEY_HARSH_ACCELERATIONS, 0, Int.MAX_VALUE),
                harshBrakings = entry.intInRange(KEY_HARSH_BRAKINGS, 0, Int.MAX_VALUE),
                harshCorners = entry.intInRange(KEY_HARSH_CORNERS, 0, Int.MAX_VALUE)
            )
        )
    }
    return result
}

private fun JSONObject.rawValue(key: String): Any? = if (has(key) && !isNull(key)) opt(key) else null

private fun JSONObject.textValue(key: String): String? = rawValue(key) as? String

private fun JSONObject.numberValue(key: String): Number? = rawValue(key) as? Number

private fun JSONObject.nonNegativeDouble(key: String): Double {
    val value = numberValue(key)?.toDouble() ?: return 0.0
    if (!value.isFinite()) return 0.0
    return value.coerceAtLeast(0.0)
}

private fun JSONObject.nonNegativeLong(key: String): Long {
    val number = numberValue(key) ?: return 0L
    if (!number.toDouble().isFinite()) return 0L
    return number.toLong().coerceAtLeast(0L)
}

private fun JSONObject.intInRange(key: String, min: Int, max: Int): Int {
    val number = numberValue(key) ?: return 0.coerceIn(min, max)
    val value = number.toDouble()
    if (!value.isFinite()) return 0.coerceIn(min, max)
    return value.coerceIn(min.toDouble(), max.toDouble()).toInt()
}
