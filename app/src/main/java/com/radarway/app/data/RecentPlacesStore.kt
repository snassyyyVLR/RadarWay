package com.radarway.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.radarway.app.core.Geo
import com.radarway.app.nav.Place
import com.radarway.app.nav.PlaceKind
import com.radarway.app.nav.PlaceRanking
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray

/**
 * One DataStore instance for recent destinations, Home and Work, stored in
 * `files/datastore/radarway_recent_places.preferences_pb` (separate from the settings store).
 */
private val Context.recentPlacesDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "radarway_recent_places")

/**
 * Persists the user's recent destinations (max [MAX_RECENTS], newest first) plus the optional
 * Home and Work shortcuts.
 *
 * Each [Place] is stored as a small JSON array `[name, displayName, lat, lon, kind, importance]`;
 * the list is a JSON array of those arrays. Decoding is deliberately forgiving: corrupt or
 * missing entries are skipped instead of throwing, and unreadable storage falls back to empty.
 *
 * All flows are cold DataStore flows; writes go through DataStore's atomic [edit].
 */
class RecentPlacesStore(
    context: Context,
    private val scope: CoroutineScope? = null
) {
    private val appContext = context.applicationContext

    private val data: Flow<Preferences> = appContext.recentPlacesDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }

    /** Up to [MAX_RECENTS] recent places, newest first. */
    val recents: Flow<List<Place>> = data.map { preferences -> decodeList(preferences[KEY_RECENTS]) }

    /** Saved Home destination, or null when unset. */
    val home: Flow<Place?> = data.map { preferences -> decodePlace(preferences[KEY_HOME]) }

    /** Saved Work destination, or null when unset. */
    val work: Flow<Place?> = data.map { preferences -> decodePlace(preferences[KEY_WORK]) }

    /**
     * Adds [place] to the front of the recents list. Entries with the same normalised name within
     * ~[SAME_PLACE_METERS] metres are treated as the same place and replaced, then the list is
     * capped at [MAX_RECENTS].
     */
    suspend fun addRecent(place: Place) {
        if (!isValid(place)) return
        appContext.recentPlacesDataStore.edit { preferences ->
            val existing = decodeList(preferences[KEY_RECENTS])
            val remaining = existing.filterNot { samePlace(it, place) }
            val updated = (listOf(place) + remaining).take(MAX_RECENTS)
            preferences[KEY_RECENTS] = encodeList(updated)
        }
    }

    /** Sets (or, with null, clears) the Home shortcut. */
    suspend fun setHome(place: Place?) {
        appContext.recentPlacesDataStore.edit { preferences ->
            if (place == null || !isValid(place)) {
                preferences.remove(KEY_HOME)
            } else {
                preferences[KEY_HOME] = encodePlace(place)
            }
        }
    }

    /** Sets (or, with null, clears) the Work shortcut. */
    suspend fun setWork(place: Place?) {
        appContext.recentPlacesDataStore.edit { preferences ->
            if (place == null || !isValid(place)) {
                preferences.remove(KEY_WORK)
            } else {
                preferences[KEY_WORK] = encodePlace(place)
            }
        }
    }

    companion object {
        const val MAX_RECENTS = 10
        const val SAME_PLACE_METERS = 150.0

        private val KEY_RECENTS = stringPreferencesKey("recents_json")
        private val KEY_HOME = stringPreferencesKey("home_json")
        private val KEY_WORK = stringPreferencesKey("work_json")

        private fun isValid(place: Place): Boolean =
            place.name.isNotBlank() &&
                place.lat.isFinite() && place.lon.isFinite() &&
                place.lat in -90.0..90.0 && place.lon in -180.0..180.0

        private fun samePlace(a: Place, b: Place): Boolean =
            PlaceRanking.normalize(a.name) == PlaceRanking.normalize(b.name) &&
                Geo.distanceMeters(a.latLon, b.latLon) <= SAME_PLACE_METERS

        private fun encodePlace(place: Place): String = JSONArray()
            .put(place.name)
            .put(place.displayName)
            .put(place.lat)
            .put(place.lon)
            .put(place.kind.name)
            .put(place.importance)
            .toString()

        private fun decodePlace(raw: String?): Place? {
            if (raw.isNullOrBlank()) return null
            return try {
                decodePlace(JSONArray(raw))
            } catch (e: Exception) {
                null
            }
        }

        private fun decodePlace(array: JSONArray): Place? {
            return try {
                val name = array.optString(0).trim()
                if (name.isEmpty()) return null
                val displayName = array.optString(1).trim().ifBlank { name }
                val lat = array.optDouble(2, Double.NaN)
                val lon = array.optDouble(3, Double.NaN)
                if (!lat.isFinite() || !lon.isFinite()) return null
                if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
                val kind = try {
                    PlaceKind.valueOf(array.optString(4).trim())
                } catch (e: Exception) {
                    PlaceKind.OTHER
                }
                val importance = array.optDouble(5, 0.0).let { if (it.isFinite()) it else 0.0 }
                Place(
                    name = name,
                    displayName = displayName,
                    lat = lat,
                    lon = lon,
                    kind = kind,
                    importance = importance
                )
            } catch (e: Exception) {
                null
            }
        }

        private fun encodeList(places: List<Place>): String {
            val array = JSONArray()
            for (place in places) {
                try {
                    array.put(JSONArray(encodePlace(place)))
                } catch (_: Exception) {
                    // Skip a place that cannot be serialised rather than failing the whole write.
                }
            }
            return array.toString()
        }

        private fun decodeList(raw: String?): List<Place> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val array = JSONArray(raw)
                val out = ArrayList<Place>(array.length())
                for (i in 0 until array.length()) {
                    if (out.size >= MAX_RECENTS) break
                    val item = array.optJSONArray(i)
                    val place = if (item != null) decodePlace(item) else decodePlace(array.optString(i))
                    if (place != null && isValid(place) && out.none { samePlace(it, place) }) {
                        out += place
                    }
                }
                out
            } catch (e: Exception) {
                emptyList()
            }
        }
    }
}
