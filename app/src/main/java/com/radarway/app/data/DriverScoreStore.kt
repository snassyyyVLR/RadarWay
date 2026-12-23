package com.radarway.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.radarway.app.core.DriverProfile
import com.radarway.app.core.DriverScoreData
import com.radarway.app.core.ScoredTrip
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * One DataStore instance per application context, stored in
 * `files/datastore/radarway_driver_score.preferences_pb` (separate from the settings store).
 */
val Context.driverScoreDataStore: DataStore<Preferences> by preferencesDataStore(name = "radarway_driver_score")

/**
 * Persists the whole [DriverScoreData] object (profiles, current profile, trip summaries) as a
 * single JSON string ([KEY_DRIVER_SCORE_JSON]) inside DataStore Preferences.
 *
 * Read side: [data] is a [StateFlow] starting at `DriverScoreData()` and updated after every
 * write. Write side: [update] is the atomic read-modify-write primitive; every mutator is a thin
 * wrapper around it. Trips are appended only when a scored drive finishes — never per GPS fix.
 *
 * Unreadable storage (corrupt preferences file) falls back to empty data instead of crashing.
 */
class DriverScoreStore(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val dataFlow: Flow<DriverScoreData> = context.driverScoreDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> driverScoreFromJson(preferences[KEY_DRIVER_SCORE_JSON]) }

    /** Live data, starting with [DriverScoreData] until the first stored value is read. */
    val data: StateFlow<DriverScoreData> =
        dataFlow.stateIn(scope, SharingStarted.Eagerly, DriverScoreData())

    /** Current data from the underlying flow. */
    suspend fun current(): DriverScoreData = dataFlow.first()

    /**
     * Atomically read the stored data, apply [transform] and persist the result.
     * @return the persisted data.
     */
    private suspend fun update(transform: (DriverScoreData) -> DriverScoreData): DriverScoreData {
        var updated = DriverScoreData()
        context.driverScoreDataStore.edit { preferences ->
            val current = driverScoreFromJson(preferences[KEY_DRIVER_SCORE_JSON])
            val next = transform(current)
            updated = next
            preferences[KEY_DRIVER_SCORE_JSON] = next.toJson()
        }
        return updated
    }

    // ---------------------------------------------------------------------------------------
    // Profile writers
    // ---------------------------------------------------------------------------------------

    /**
     * Adds a profile with a freshly generated id. The name is trimmed; a blank name stores
     * nothing and returns null. The new profile becomes current when no current profile is set.
     */
    suspend fun addProfile(name: String, colorArgb: Int): DriverProfile? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val profile = DriverProfile(id = ScoredTrip.newProfileId(), name = trimmed, colorArgb = colorArgb)
        update { current ->
            current.copy(
                profiles = current.profiles + profile,
                currentProfileId = current.currentProfileId ?: profile.id
            )
        }
        return profile
    }

    /** Renames a profile; a blank name or unknown id is ignored. */
    suspend fun renameProfile(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        update { current ->
            if (current.profiles.none { it.id == id }) {
                current
            } else {
                current.copy(
                    profiles = current.profiles.map { profile ->
                        if (profile.id == id) profile.copy(name = trimmed) else profile
                    }
                )
            }
        }
    }

    suspend fun setProfileColor(id: String, colorArgb: Int) {
        update { current ->
            current.copy(
                profiles = current.profiles.map { profile ->
                    if (profile.id == id) profile.copy(colorArgb = colorArgb) else profile
                }
            )
        }
    }

    /** Deletes the profile and all its trips; clears [DriverScoreData.currentProfileId] when it was that profile. */
    suspend fun deleteProfile(id: String) {
        update { current ->
            current.copy(
                profiles = current.profiles.filterNot { it.id == id },
                trips = current.trips.filterNot { it.profileId == id },
                currentProfileId = if (current.currentProfileId == id) null else current.currentProfileId
            )
        }
    }

    /** Sets the current profile id; null clears it; an id that does not exist keeps the current value. */
    suspend fun setCurrentProfile(id: String?) {
        update { current ->
            when {
                id == null -> current.copy(currentProfileId = null)
                current.profiles.any { it.id == id } -> current.copy(currentProfileId = id)
                else -> current
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Trip writers
    // ---------------------------------------------------------------------------------------

    /**
     * Appends a trip summary unless a trip with the same id already exists. Once written a trip
     * is never rewritten here (no per-fix writes — call only when a trip is finalised).
     */
    suspend fun addTrip(trip: ScoredTrip) {
        update { current ->
            if (current.trips.any { it.id == trip.id }) {
                current
            } else {
                current.copy(trips = current.trips + trip)
            }
        }
    }

    /** Moves a trip to another existing profile (trip-review "wasn't me"); unknown trip/profile is ignored. */
    suspend fun reassignTrip(tripId: String, profileId: String) {
        update { current ->
            if (current.trips.none { it.id == tripId } || current.profiles.none { it.id == profileId }) {
                current
            } else {
                current.copy(
                    trips = current.trips.map { trip ->
                        if (trip.id == tripId) trip.copy(profileId = profileId) else trip
                    }
                )
            }
        }
    }

    suspend fun deleteTrip(tripId: String) {
        update { current -> current.copy(trips = current.trips.filterNot { it.id == tripId }) }
    }

    /** Cancels the internal scope keeping [data] hot. Call when the store is no longer needed. */
    fun close() {
        scope.cancel()
    }

    private companion object {
        val KEY_DRIVER_SCORE_JSON = stringPreferencesKey("driver_score_json")
    }
}
