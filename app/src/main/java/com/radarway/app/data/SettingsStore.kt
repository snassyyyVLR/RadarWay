package com.radarway.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.radarway.app.core.AlertSound
import com.radarway.app.core.AppSettings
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
 * One DataStore instance per application context, stored in `files/datastore/radarway_settings.preferences_pb`.
 */
val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "radarway_settings")

/**
 * Persists the whole [AppSettings] object as a single JSON string ([settings_json]) inside
 * DataStore Preferences.
 *
 * Read side: [settings] is a [StateFlow] (hence a [Flow]) starting at `AppSettings()` and updated
 * after every write, whatever the writer. Write side: [update] is the atomic read-modify-write
 * primitive; the `set...` helpers are thin wrappers around it.
 *
 * Unreadable storage (corrupt preferences file) falls back to defaults instead of crashing.
 */
class SettingsStore(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Live settings, starting with [AppSettings] defaults until the first stored value is read. */
    val settings: StateFlow<AppSettings> = context.dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> settingsFromJson(preferences[KEY_SETTINGS_JSON]) }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    /** Cold flow variant of [settings] for callers that do not need a hot state holder. */
    val settingsFlow: Flow<AppSettings> = context.dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> settingsFromJson(preferences[KEY_SETTINGS_JSON]) }

    /** Current settings: the first value of the underlying DataStore flow. */
    suspend fun current(): AppSettings = settingsFlow.first()

    /**
     * Atomically read the stored settings, apply [transform] and persist the result.
     * @return the persisted settings.
     */
    suspend fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        var updated = AppSettings()
        context.dataStore.edit { preferences ->
            val current = settingsFromJson(preferences[KEY_SETTINGS_JSON])
            updated = transform(current)
            preferences[KEY_SETTINGS_JSON] = updated.toJson()
        }
        return updated
    }

    /** Restore every preference to its default value. */
    suspend fun resetToDefaults(): AppSettings = update { AppSettings() }

    // ---------------------------------------------------------------------------------------
    // Convenience writers
    // ---------------------------------------------------------------------------------------

    suspend fun setBeepEnabled(enabled: Boolean) = update { it.copy(beepEnabled = enabled) }

    suspend fun setBeepDistanceMeters(meters: Int) = update { it.copy(beepDistanceMeters = meters) }

    suspend fun setBeepRepeatSeconds(seconds: Int) = update { it.copy(beepRepeatSeconds = seconds) }

    suspend fun setVibrationEnabled(enabled: Boolean) = update { it.copy(vibrationEnabled = enabled) }

    suspend fun setRedDistanceMeters(meters: Int) = update { it.copy(redDistanceMeters = meters) }

    suspend fun setOrangeDistanceMeters(meters: Int) = update { it.copy(orangeDistanceMeters = meters) }

    suspend fun setYellowDistanceMeters(meters: Int) = update { it.copy(yellowDistanceMeters = meters) }

    suspend fun setGreenDistanceMeters(meters: Int) = update { it.copy(greenDistanceMeters = meters) }

    suspend fun setSabreEnabled(enabled: Boolean) = update { it.copy(sabreEnabled = enabled) }

    /** Chosen SABRE plugin package; blank or null clears the choice. */
    suspend fun setSabrePlugin(packageName: String?) = update {
        it.copy(sabrePluginPackage = packageName?.trim()?.takeIf { value -> value.isNotEmpty() })
    }

    /**
     * Enabled SABRE plugin sources. An empty set means "all sources enabled" (see
     * [AppSettings.isSabreSourceEnabled]).
     */
    suspend fun setEnabledSources(sources: Set<String>) = update {
        it.copy(sabreEnabledSources = sources.filter { source -> source.isNotBlank() }.toSet())
    }

    /**
     * Per-alert-type beep switch. `true` removes the override (the default is beep enabled);
     * `false` stores an explicit opt-out for [typeCode].
     */
    suspend fun setPerAlertBeep(typeCode: String, enabled: Boolean) = update { current ->
        val map = current.perAlertBeep.toMutableMap()
        if (enabled) map.remove(typeCode) else map[typeCode] = false
        current.copy(perAlertBeep = map)
    }

    suspend fun setPerAlertSound(typeCode: String, sound: AlertSound) = update { current ->
        current.copy(perAlertSound = current.perAlertSound + (typeCode to sound))
    }

    suspend fun setFetchIntervalSeconds(seconds: Int) = update { it.copy(fetchIntervalSeconds = seconds) }

    suspend fun setFollowDriver(follow: Boolean) = update { it.copy(followDriver = follow) }

    suspend fun setShowOfficialRadars(show: Boolean) = update { it.copy(showOfficialRadars = show) }

    suspend fun setShowSabreAlerts(show: Boolean) = update { it.copy(showSabreAlerts = show) }

    /** Cancel the internal scope that keeps [settings] hot. Call when the store is no longer needed. */
    fun close() {
        scope.cancel()
    }

    private companion object {
        val KEY_SETTINGS_JSON = stringPreferencesKey("settings_json")
    }
}
