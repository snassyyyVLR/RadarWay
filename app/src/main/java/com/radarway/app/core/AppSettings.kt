package com.radarway.app.core

/** Proximity levels, mirroring Highway Radar's colour scheme (red = closest/danger). */
enum class ProximityLevel(val label: String, val rank: Int) {
    GREEN("Green", 0),
    YELLOW("Yellow", 1),
    ORANGE("Orange", 2),
    RED("Red", 3)
}

/** Spoken-directions verbosity, chosen from the map's "Spoken directions" sheet. */
enum class VoiceMode(val label: String) {
    NORMAL("Normal"),
    LESS_CHATTY("Less chatty"),
    ONLY_ALERTS("Only alerts"),
    OFF("Off")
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
 * [AUTO] follows the sun: night palette and night map style between sunset and sunrise (local
 * solar time computed from the driver's position; falls back to the system dark-mode flag when
 * there is no fix); [DAY] forces the light palette and the day map style; [NIGHT] forces the dark
 * palette and the night map style; [DYNAMIC] is like [AUTO] but tints the palette from the time of
 * day (dawn / day / dusk / night) and the current weather.
 */
enum class ThemeMode(val label: String) {
    AUTO("Automatic (sunset)"),
    DAY("Day"),
    NIGHT("Night"),
    DYNAMIC("Dynamic (weather & time)");

    /**
     * Whether the dark palette/map style applies. [sunIsNight] is the sunset-based night flag for
     * the driver's location (null when unknown → falls back to [systemDark]).
     */
    fun isDark(systemDark: Boolean, sunIsNight: Boolean? = null): Boolean = when (this) {
        AUTO -> sunIsNight ?: systemDark
        DAY -> false
        NIGHT -> true
        DYNAMIC -> sunIsNight ?: systemDark
    }

    /** Next mode in the Settings stepper cycle. */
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
 * Language of the routing instructions (Valhalla `directions_options.language`) and of the spoken
 * voice guidance (TTS voice + phrase templates). The app UI itself stays English.
 */
enum class DirectionsLanguage(val tag: String, val label: String) {
    FRENCH("fr-FR", "Français"),
    ENGLISH("en-US", "English"),
    GERMAN("de-DE", "Deutsch"),
    SPANISH("es-ES", "Español"),
    ITALIAN("it-IT", "Italiano"),
    PORTUGUESE("pt-PT", "Português"),
    DUTCH("nl-NL", "Nederlands"),
    POLISH("pl-PL", "Polski");

    /** ISO-639-1 code used for phrase templates and TTS voice lookup. */
    val languageCode: String get() = tag.substringBefore('-').lowercase()

    /** Next language in the Settings stepper cycle. */
    fun next(): DirectionsLanguage = entries[(ordinal + 1) % entries.size]

    /** Previous language in the Settings stepper cycle. */
    fun previous(): DirectionsLanguage = entries[(ordinal + entries.size - 1) % entries.size]

    companion object {
        /** Forgiving parse: full tag (`fr-FR`), bare code (`fr`) or anything unknown → French. */
        fun fromTag(raw: String?): DirectionsLanguage {
            val cleaned = raw?.trim()?.replace('_', '-').orEmpty()
            if (cleaned.isEmpty()) return FRENCH
            entries.firstOrNull { it.tag.equals(cleaned, ignoreCase = true) }?.let { return it }
            val code = cleaned.substringBefore('-').lowercase()
            return entries.firstOrNull { it.languageCode == code } ?: FRENCH
        }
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
    /**
     * Navigation: avoid reported road closures sitting on the path (SABRE road-closed / lane-closed
     * hazards). Routing excludes closures on the path and navigation re-routes automatically when a
     * closure is detected on the active route. Settings-only option, on by default.
     */
    val avoidRoadClosures: Boolean = true,
    /** Navigation: also compute the lowest police/radar-risk route option. */
    val showRiskRoute: Boolean = true,
    /**
     * Navigation: time-dependent (traffic-aware) routing. When on, every driving route request
     * carries the departure time (`date_time`) so the routing server uses the predicted / live
     * traffic speeds for that time of day — ETA, route choice and alternatives follow it.
     * Off = plain free-flow routing. On by default.
     */
    val trafficAwareRouting: Boolean = true,
    /**
     * Use the on-device POI index for category searches ("station service", "pharmacie"…) when it
     * is installed (Settings → About & licences → offline places index). Off, or with no index
     * installed, category queries go through Photon like named queries. On by default.
     */
    val offlinePoiIndexEnabled: Boolean = true,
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
    val rotateMapWithHeading: Boolean = true,
    /** Keep the screen on while the RadarWay window is in front. */
    val keepScreenOn: Boolean = true,
    /** First-run onboarding / permission screen completed. */
    val onboardingDone: Boolean = false,
    /** Spoken turn-by-turn guidance (TextToSpeech). Opt-in, off by default. */
    val voiceGuidanceEnabled: Boolean = false,
    /** "Less chatty" spoken directions: only the close cue and the turn itself, no early cue. */
    val voiceLessChatty: Boolean = false,
    /** Spoken alerts for speed cameras & police reports (uses the same TTS voice). Opt-in. */
    val alertVoiceEnabled: Boolean = false,
    /** Also speak alert announcements when not navigating (free driving). Opt-in. */
    val alertVoiceOutsideNavigation: Boolean = false,
    /** Dim the screen at night (when the theme is in night mode) while the app is in front. */
    val nightDimmingEnabled: Boolean = false,
    /**
     * Show a short "Now Playing" banner (title, artist, previous / play-pause / next) over the map
     * whenever the music track changes. Reads Android's media session, so it works with any music
     * app; needs RadarWay to be allowed under Android's "Notification access" settings.
     */
    val nowPlayingBanner: Boolean = true,
    /** Chosen TTS voice id (`android.speech.tts.Voice.name`); null = best French voice automatically. */
    val voiceName: String? = null,
    /** Directions / voice guidance language (routing instructions + TTS); the UI stays English. */
    val directionsLanguage: DirectionsLanguage = DirectionsLanguage.FRENCH,
    /**
     * Update-check endpoint: the GitHub "latest release" API JSON (or a simple JSON manifest
     * `{ "version", "name", "notes", "url", "apk_url" }`). Blank disables the check.
     */
    val updateCheckUrl: String = DEFAULT_UPDATE_CHECK_URL,
    /**
     * Optional GitHub token for a **private** release repository, sent as
     * `Authorization: Bearer …` on the update check. Use a fine-grained PAT with read-only
     * "Contents" access to the repo. Stored only in the app's private settings store (never in the
     * APK, never logged); leave blank for public repos.
     */
    val updateCheckToken: String? = null,
    /**
     * Learned ETA calibration: residual multiplier applied on top of [RouteMath.DRIVING_TIME_FACTOR]
     * (1.0 = no correction). Updated by the drive engine from completed trips — see
     * [com.radarway.app.nav.EtaCalibration].
     */
    val etaFactor: Double = 1.0,
    /** Number of completed trips the [etaFactor] was learned from (0 = the fixed factory factor). */
    val etaSamples: Int = 0,
    /**
     * Driver Score: record scored trips for the current driver profile. Opt-in, off by default —
     * while off nothing is recorded. The profiles, trips and averages live in their own local
     * store (`data/DriverScoreStore.kt`), never in this settings blob.
     */
    val driverScoreEnabled: Boolean = false,
    /**
     * Fuel prices: enabled fuel types (codes of [FuelType], default all six). Only the enabled
     * fuels appear in the pre-trip fuel popup, on the map and for fuel-station destinations.
     */
    val fuelTypesEnabled: Set<String> = FuelType.DEFAULT_ENABLED,
    /** Show fuel prices of nearby stations on the map (off = no labels, no map fetch). */
    val fuelPriceOnMap: Boolean = true,
    /**
     * Trips whose estimated duration is at least this many hours show the cheapest stations along
     * the route in the pre-trip fuel popup (1..12, default 3).
     */
    val fuelLongTripHours: Int = 3,
    /**
     * My Car: the car's energy, a [CarEnergy] code ("" = not set). Its primary fuel is listed
     * first among the enabled fuel types and drives the map label; Electric hides the fuel popup
     * and the map prices.
     */
    val carEnergy: String = CarEnergy.NOT_SET.code,
    /**
     * UI language: "system" (follows the device locale), "en" or "fr" (see `ui.UiLanguage`).
     * Routing instructions and the voice have their own language setting ([directionsLanguage]).
     */
    val uiLanguage: String = "system",
    /**
     * Traffic colours on the map: roads coloured by traffic density from the shared TomTom flow
     * sheet (green / orange / red / closed). Off by default (the sheet is a few MB).
     */
    val trafficColoursOnMap: Boolean = false,
    /**
     * Vehicle profile used for routing: a [VehicleType] code (car, van, truck, bus). Van / Truck
     * route with Valhalla's `truck` costing and the dimensions below; Bus with the `bus` costing.
     */
    val vehicleType: String = VehicleType.CAR.code,
    /** Truck / van height in metres (bridge and tunnel clearances). */
    val vehicleHeightM: Double = VehicleProfile.preset(VehicleType.TRUCK).heightM,
    val vehicleWidthM: Double = VehicleProfile.preset(VehicleType.TRUCK).widthM,
    val vehicleLengthM: Double = VehicleProfile.preset(VehicleType.TRUCK).lengthM,
    /** Maximum gross weight in metric tons. */
    val vehicleWeightT: Double = VehicleProfile.preset(VehicleType.TRUCK).weightT,
    /** Maximum axle load in metric tons. */
    val vehicleAxleLoadT: Double = VehicleProfile.preset(VehicleType.TRUCK).axleLoadT,
    val vehicleAxleCount: Int = VehicleProfile.preset(VehicleType.TRUCK).axleCount,
    /** Truck / van carries hazardous materials (hazmat restrictions apply). */
    val vehicleHazmat: Boolean = false
) {
    /** The routing profile built from the vehicle settings, clamped to their bounds. */
    val vehicleProfile: VehicleProfile
        get() = VehicleProfile(
            type = VehicleType.fromCode(vehicleType),
            heightM = vehicleHeightM,
            widthM = vehicleWidthM,
            lengthM = vehicleLengthM,
            weightT = vehicleWeightT,
            axleLoadT = vehicleAxleLoadT,
            axleCount = vehicleAxleCount,
            hazmat = vehicleHazmat
        ).clamped()

    /**
     * Spoken-directions mode shown in the map's "Spoken directions" sheet, derived from the
     * voice switches: Normal (directions + alerts), Less chatty (directions with fewer cues),
     * Only alerts (no turn-by-turn), Off (nothing spoken).
     */
    val voiceMode: VoiceMode
        get() = when {
            voiceGuidanceEnabled && voiceLessChatty -> VoiceMode.LESS_CHATTY
            voiceGuidanceEnabled -> VoiceMode.NORMAL
            alertVoiceEnabled -> VoiceMode.ONLY_ALERTS
            else -> VoiceMode.OFF
        }

    /** Returns a copy with the voice switches set for [mode] (see [voiceMode]). */
    fun withVoiceMode(mode: VoiceMode): AppSettings = when (mode) {
        VoiceMode.NORMAL -> copy(voiceGuidanceEnabled = true, voiceLessChatty = false, alertVoiceEnabled = true)
        VoiceMode.LESS_CHATTY -> copy(voiceGuidanceEnabled = true, voiceLessChatty = true, alertVoiceEnabled = true)
        VoiceMode.ONLY_ALERTS -> copy(voiceGuidanceEnabled = false, voiceLessChatty = false, alertVoiceEnabled = true)
        VoiceMode.OFF -> copy(voiceGuidanceEnabled = false, voiceLessChatty = false, alertVoiceEnabled = false)
    }

    companion object {
        /**
         * Default endpoint: the releases list of the RadarWay repository. The list (not
         * `/releases/latest`) is used because the same repository publishes data releases with
         * other tag prefixes (`poi-fr-…`), which would otherwise shadow the newest app release.
         */
        const val DEFAULT_UPDATE_CHECK_URL =
            "https://api.github.com/repos/snassyyyVLR/RadarWay/releases?per_page=30"
    }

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
