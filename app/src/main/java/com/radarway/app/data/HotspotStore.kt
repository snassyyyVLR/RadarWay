package com.radarway.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.radarway.app.core.HotspotEvent
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** One DataStore per application context, `files/datastore/radarway_hotspot_log.preferences_pb`. */
val Context.hotspotLogDataStore: DataStore<Preferences> by preferencesDataStore(name = "radarway_hotspot_log")

private val KEY_HOTSPOT_EVENTS = stringPreferencesKey("hotspot_events_json")

/**
 * Local-only log of the SABRE police / camera reports the app receives (full edition only — the
 * generic Serein zones are never logged). Stored as one JSON string in DataStore Preferences;
 * nothing is ever uploaded.
 *
 * [add] de-duplicates by event id (a report already seen is not counted twice), keeps the newest
 * [MAX_EVENTS] events and never stores invalid entries. Unreadable storage falls back to an empty
 * log instead of crashing.
 */
class HotspotStore(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val eventsFlow: Flow<List<HotspotEvent>> = context.hotspotLogDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> HotspotCodec.fromJson(preferences[KEY_HOTSPOT_EVENTS]) }

    /** Live log, starting empty until the stored value is read. */
    val events: StateFlow<List<HotspotEvent>> =
        eventsFlow.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /**
     * Appends [newEvents] to the log: events whose id is already stored (or repeated in the
     * batch) are ignored, then the oldest events are dropped beyond [MAX_EVENTS].
     */
    suspend fun add(newEvents: List<HotspotEvent>) {
        if (newEvents.isEmpty()) return
        context.hotspotLogDataStore.edit { preferences ->
            val current = HotspotCodec.fromJson(preferences[KEY_HOTSPOT_EVENTS])
            val ids = HashSet<String>(current.size + newEvents.size)
            current.mapTo(ids) { it.id }
            val merged = ArrayList<HotspotEvent>(current.size + newEvents.size)
            merged += current
            for (e in newEvents) {
                if (e.id.isBlank() || !e.lat.isFinite() || !e.lon.isFinite()) continue
                if (e.lat !in -90.0..90.0 || e.lon !in -180.0..180.0) continue
                if (!ids.add(e.id)) continue
                merged += e
            }
            val trimmed = if (merged.size > MAX_EVENTS) {
                merged.sortedByDescending { it.reportTsMs }.take(MAX_EVENTS)
            } else {
                merged
            }
            preferences[KEY_HOTSPOT_EVENTS] = HotspotCodec.toJson(trimmed)
        }
    }

    /** Deletes the whole log. */
    suspend fun clear() {
        context.hotspotLogDataStore.edit { preferences ->
            preferences.remove(KEY_HOTSPOT_EVENTS)
        }
    }

    companion object {
        /** Oldest events are dropped beyond this many (keeps clustering and the file small). */
        const val MAX_EVENTS: Int = 4_000
    }
}
