package com.radarway.app.core

/** Proximity levels, mirroring Highway Radar's colour scheme (red = closest/danger). */
enum class ProximityLevel(val label: String, val rank: Int) {
    GREEN("Green", 0),
    YELLOW("Yellow", 1),
    ORANGE("Orange", 2),
    RED("Red", 3)
}

/** Selectable alert sounds. */
enum class AlertSound(val label: String, val description: String) {
    CLASSIC_BEEP("Classic beep", "Single short tone"),
    DOUBLE_BEEP("Double beep", "Two short tones"),
    HIGH_PITCH("High pitch", "High-frequency warning tone"),
    LOW_PITCH("Low pitch", "Low-frequency warning tone"),
    SIREN("Siren", "Rising siren"),
    ALARM("Alarm", "Two-tone alarm"),
    NOTIFICATION("Notification", "System notification sound"),
    ALARM_CLOCK("Alarm clock", "System alarm sound"),
    SILENT("Silent", "Vibrate only");

    companion object {
        fun fromName(raw: String?): AlertSound = entries.firstOrNull { it.name == raw } ?: CLASSIC_BEEP
    }
}

/**
 * Day/night appearance of the map and of the whole UI.
 *
 * [AUTO] follows the system dark-mode setting; [DAY] forces the light palette and the unmodified
 * Liberty (day) map style; [NIGHT] forces the dark palette and RadarWay's night map style.
 */
enum class ThemeMode(val label: String) {
    AUTO("Automatic"),
    DAY("Day"),
    NIGHT("Night");

    /** Whether the dark palette/map style applies, given the system's dark-mode flag. */
    fun isDark(systemDark: Boolean): Boolean = when (this) {
        AUTO -> systemDark
        DAY -> false
        NIGHT -> true
    }

    /** Next mode in the [AUTO] → [DAY] → [NIGHT] cycle (for the Settings stepper). */
    fun next(): ThemeMode = entries[(ordinal + 1) % entries.size]

    /** Previous mode in the cycle (for the Settings stepper). */
    fun previous(): ThemeMode = entries[(ordinal + entries.size - 1) % entries.size]

    companion object {
        /** Forgiving parse: unknown/blank text falls back to [AUTO]. */
        fun fromName(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw?.trim()?.uppercase() } ?: AUTO
    }
}

/**
 * All user preferences. Defaults are the values used before the user changes anything.
 *
 * Proximity thresholds, in metres: an alert at distance <= [redDistanceMeters] is RED,
 * <= [orangeDistanceMeters] ORANGE, <= [yellowDistanceMeters] YELLOW, <= [greenDistanceMeters]
 * GREEN; farther away it is not shown in the proximity panel.
 *
 * @property beepEnabled master switch for the proximity beeper.
 * @property beepDistanceMeters distance (metres) at which an alert starts beeping; configurable in Settings.
 * @property beepRepeatSeconds how often an active alert re-beeps while inside [beepDistanceMeters].
 * @property vibrationEnabled vibrate together with the beep.
 * @property perAlertBeep type code → master per-alert beep toggle (missing = enabled).
 * @property perAlertSound type code → chosen sound for that alert type.
 * @property sabreEnabled master switch for SABRE plugin integration.
 * @property sabrePluginPackage chosen plugin package, or null when none chosen.
 * @property sabreEnabledSources plugin source ids the user has enabled (empty = all).
 * @property fetchIntervalSeconds how often the SABRE alert fetch loop runs.
 * @property followDriver when true the camera follows the driver cursor.
 * @property showOfficialRadars when true official CSV radars are rendered and trigger proximity alerts.
 * @property showSabreAlerts when true SABRE alerts are rendered and trigger proximity alerts.
 */
data class AppSettings(
    val beepEnabled: Boolean = true,
    val beepDistanceMeters: Int = 500,
    val beepRepeatSeconds: Int = 10,
    val vibrationEnabled: Boolean = true,
    val redDistanceMeters: Int = 200,
    val orangeDistanceMeters: Int = 500,
    val yellowDistanceMeters: Int = 1000,
    val greenDistanceMeters: Int = 2000,
    val perAlertBeep: Map<String, Boolean> = emptyMap(),
    val perAlertSound: Map<String, AlertSound> = emptyMap(),
    val sabreEnabled: Boolean = true,
    val sabrePluginPackage: String? = null,
    val sabreEnabledSources: Set<String> = emptySet(),
    val fetchIntervalSeconds: Int = 30,
    val followDriver: Boolean = true,
    val showOfficialRadars: Boolean = true,
    val showSabreAlerts: Boolean = true,
    /** Draw the RED/ORANGE/YELLOW/GREEN proximity rings around the driver cursor on the map. */
    val showProximityRings: Boolean = true,
    /** Render buildings as flat 2D footprints (no 3D extrusions). */
    val buildings2d: Boolean = true,
    /** Snap the cursor (and its heading) to the road while driving; never while walking. */
    val snapToRoad: Boolean = true,
    /** Show the estimated-risk chip on the map HUD. */
    val showRiskCounter: Boolean = true,
    /** Speed cameras (official radars and camera alerts) only beep while the driver is over the limit. */
    val cameraBeepOnlyWhenSpeeding: Boolean = true,
    /** When over the speed limit: screen brightness to max + flash the screen. */
    val overspeedFlashEnabled: Boolean = true,
    /** Number of screen flashes per overspeed event (1..6). */
    val overspeedFlashCount: Int = 3,
    /** How many km/h over the limit before the overspeed flash trips. */
    val overspeedToleranceKmh: Int = 5,
    /** Look up the current road's speed limit from OpenStreetMap (Overpass API). */
    val speedLimitLookupEnabled: Boolean = true,
    /** Navigation: avoid toll roads. */
    val avoidTolls: Boolean = true,
    /** Navigation: also compute the lowest police/radar-risk route option. */
    val showRiskRoute: Boolean = true,
    /**
     * Location: use the Google Play Services fused location provider when it is installed (it
     * fuses GPS, Wi-Fi and sensors and keeps reporting at walking pace). Ignored — with a silent
     * fallback to the platform `LocationManager` — on devices without Play Services.
     */
    val useFusedLocation: Boolean = true,
    /** Day/night appearance: map style and UI palette. Automatic follows the system setting. */
    val themeMode: ThemeMode = ThemeMode.AUTO,
    /**
     * Waze-style bearing-up map: the map rotates so the direction of travel points up, also when
     * not navigating. The camera bearing chases the heading with a short lag, so the arrow and
     * the map rotate together without being rigidly glued (the arrow leads a turn slightly).
     */
    val rotateMapWithHeading: Boolean = true
) {
    fun isBeepEnabledFor(type: AlertType): Boolean = perAlertBeep[type.code] ?: true
    fun soundFor(type: AlertType): AlertSound = perAlertSound[type.code] ?: AlertSound.CLASSIC_BEEP
    fun isSabreSourceEnabled(source: String): Boolean = sabreEnabledSources.isEmpty() || source in sabreEnabledSources

    /** Level for an alert at [distanceMeters], or null when beyond the green ring. */
    fun levelFor(distanceMeters: Double): ProximityLevel? = when {
        distanceMeters <= redDistanceMeters -> ProximityLevel.RED
        distanceMeters <= orangeDistanceMeters -> ProximityLevel.ORANGE
        distanceMeters <= yellowDistanceMeters -> ProximityLevel.YELLOW
        distanceMeters <= greenDistanceMeters -> ProximityLevel.GREEN
        else -> null
    }
}
