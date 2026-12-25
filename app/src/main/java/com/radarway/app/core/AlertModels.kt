package com.radarway.app.core

/** High-level family of an alert, used for colour, icon, sound and filtering. */
enum class AlertCategory(val label: String) {
    POLICE("Police"),
    CAMERA("Camera"),
    ACCIDENT("Accident"),
    ROAD_HAZARD("Road hazard"),
    WEATHER("Weather"),
    TRAFFIC("Traffic"),
    OTHER("Other")
}

/**
 * Every SABRE `@alert_type` code (SABRE spec v1.2 §3.4, 31 codes), the RadarWay-only
 * [SECTION_CONTROL] type (average-speed section camera, not reportable via SABRE) plus a
 * catch-all for Waze-vocabulary strings that plugins such as SABRE Plus pass through.
 *
 * The three misspelled spec codes (HARARD_*, HAZRAD_*) are accepted as aliases on input and
 * normalised to their corrected spelling, which is what WzSabre/SABRE Plus emit.
 */
enum class AlertType(
    val code: String,
    val label: String,
    val category: AlertCategory,
    /** True when the SABRE report action accepts this type. */
    val reportable: Boolean = true,
    /** Emitted on the wire (the spec string corrected when the spec has a typo). */
    val wireCode: String = code
) {
    POLICE_VISIBLE("POLICE_VISIBLE", "Police visible", AlertCategory.POLICE),
    POLICE_HIDING("POLICE_HIDING", "Police hiding", AlertCategory.POLICE),
    ACCIDENT_MINOR("ACCIDENT_MINOR", "Minor accident", AlertCategory.ACCIDENT),
    ACCIDENT_MAJOR("ACCIDENT_MAJOR", "Major accident", AlertCategory.ACCIDENT),
    HAZARD_ON_ROAD("HAZARD_ON_ROAD", "Hazard on road", AlertCategory.ROAD_HAZARD),
    HAZARD_ON_SHOULDER("HAZARD_ON_SHOULDER", "Hazard on shoulder", AlertCategory.ROAD_HAZARD),
    HAZARD_WEATHER("HAZARD_WEATHER", "Weather hazard", AlertCategory.WEATHER),
    HAZARD_ON_ROAD_OBJECT("HAZARD_ON_ROAD_OBJECT", "Object on road", AlertCategory.ROAD_HAZARD),
    HAZARD_ON_ROAD_POT_HOLE("HAZARD_ON_ROAD_POT_HOLE", "Pothole", AlertCategory.ROAD_HAZARD),
    HAZARD_ON_ROAD_ROAD_KILL("HAZARD_ON_ROAD_ROAD_KILL", "Roadkill", AlertCategory.ROAD_HAZARD),
    HARARD_ON_ROAD_CAR_STOPPED("HARARD_ON_ROAD_CAR_STOPPED", "Stopped vehicle on road", AlertCategory.TRAFFIC, wireCode = "HAZARD_ON_ROAD_CAR_STOPPED"),
    HAZARD_ON_SHOULDER_CAR_STOPPED("HAZARD_ON_SHOULDER_CAR_STOPPED", "Stopped vehicle on shoulder", AlertCategory.TRAFFIC),
    HAZARD_ON_SHOULDER_ANIMALS("HAZARD_ON_SHOULDER_ANIMALS", "Animals on shoulder", AlertCategory.ROAD_HAZARD),
    HAZARD_ON_SHOULDER_MISSING_SIGN("HAZARD_ON_SHOULDER_MISSING_SIGN", "Missing sign", AlertCategory.ROAD_HAZARD),
    HAZARD_WEATHER_FOG("HAZARD_WEATHER_FOG", "Fog", AlertCategory.WEATHER),
    HAZARD_WEATHER_HAIL("HAZARD_WEATHER_HAIL", "Hail", AlertCategory.WEATHER),
    HAZARD_WEATHER_HEAVY_RAIN("HAZARD_WEATHER_HEAVY_RAIN", "Heavy rain", AlertCategory.WEATHER),
    HAZARD_WEATHER_HEAVY_SNOW("HAZARD_WEATHER_HEAVY_SNOW", "Heavy snow", AlertCategory.WEATHER),
    HAZARD_WEATHER_FLOOD("HAZARD_WEATHER_FLOOD", "Flood", AlertCategory.WEATHER),
    HAZARD_WEATHER_MONSOON("HAZARD_WEATHER_MONSOON", "Monsoon", AlertCategory.WEATHER),
    HAZARD_WEATHER_TORNADO("HAZARD_WEATHER_TORNADO", "Tornado", AlertCategory.WEATHER),
    HAZARD_WEATHER_HEAT_WAVE("HAZARD_WEATHER_HEAT_WAVE", "Heat wave", AlertCategory.WEATHER),
    HAZARD_WEATHER_HURRICANE("HAZARD_WEATHER_HURRICANE", "Hurricane", AlertCategory.WEATHER),
    HAZARD_WEATHER_FREEZING_RAIN("HAZARD_WEATHER_FREEZING_RAIN", "Freezing rain", AlertCategory.WEATHER),
    HARARD_ON_ROAD_LANE_CLOSED("HARARD_ON_ROAD_LANE_CLOSED", "Lane closed", AlertCategory.ROAD_HAZARD, wireCode = "HAZARD_ON_ROAD_LANE_CLOSED"),
    HAZARD_ON_ROAD_OIL("HAZARD_ON_ROAD_OIL", "Oil spill", AlertCategory.ROAD_HAZARD),
    HAZARD_ON_ROAD_ICE("HAZARD_ON_ROAD_ICE", "Ice on road", AlertCategory.ROAD_HAZARD),
    HAZRAD_ON_ROAD_CONSTRUCTION("HAZRAD_ON_ROAD_CONSTRUCTION", "Roadworks", AlertCategory.ROAD_HAZARD, wireCode = "HAZARD_ON_ROAD_CONSTRUCTION"),
    FIXED_CAMERA("FIXED_CAMERA", "Fixed speed camera", AlertCategory.CAMERA),
    MOBILE_CAMERA("MOBILE_CAMERA", "Mobile speed camera", AlertCategory.CAMERA),
    SECTION_CONTROL("SECTION_CONTROL", "Average speed camera", AlertCategory.CAMERA, reportable = false),
    /**
     * Legal edition only: the single generic "Zone de contrôle" alert that replaces every camera
     * (official CSV radars and camera-category SABRE reports). Never reportable, carries no camera
     * kind, speed limit or countdown to a camera point.
     */
    ZONE_CONTROL("ZONE_CONTROL", "Zone de contrôle", AlertCategory.CAMERA, reportable = false),
    END_OF_TAILBACK("END_OF_TAILBACK", "End of tailback", AlertCategory.TRAFFIC, reportable = false),
    UNKNOWN("UNKNOWN", "Hazard", AlertCategory.OTHER);

    companion object {
        private val byCode: Map<String, AlertType> = buildMap {
            // `entries` here is the MutableMap's own entries, so iterate the enum explicitly.
            AlertType.entries.forEach { put(it.code, it) }
            // Corrected spellings emitted by WzSabre / SABRE Plus.
            put("HAZARD_ON_ROAD_CAR_STOPPED", HARARD_ON_ROAD_CAR_STOPPED)
            put("HAZARD_ON_ROAD_LANE_CLOSED", HARARD_ON_ROAD_LANE_CLOSED)
            put("HAZARD_ON_ROAD_CONSTRUCTION", HAZRAD_ON_ROAD_CONSTRUCTION)
            put("POLICE_HIDDEN", POLICE_HIDING)
        }

        /**
         * Reportable SABRE types (all 31 spec codes except END_OF_TAILBACK, which is not a report,
         * and SECTION_CONTROL, which is an official-dataset-only type).
         */
        val reportableTypes: List<AlertType> = entries.filter { it.reportable && it != UNKNOWN }

        /** Lenient parsing of any plugin/Waze string; never returns null. */
        fun fromWire(raw: String?): AlertType {
            val s = raw?.trim()?.uppercase().orEmpty()
            if (s.isEmpty()) return UNKNOWN
            byCode[s]?.let { return it }
            // Waze-style vocabulary passed through by SABRE Plus.
            val key = s.replace(' ', '_').replace('-', '_')
            return when {
                key.startsWith("SECTION") ||
                    (key.contains("RADAR") && key.contains("SECTION")) ||
                    key.contains("AVERAGE_SPEED") ||
                    key.contains("VITESSE_MOYENNE") -> SECTION_CONTROL
                key == "MOBILE" || key.contains("MOBILE_CAMERA") || key.contains("CAMERA_MOBILE") ||
                    key.startsWith("RADAR_MOBILE") -> MOBILE_CAMERA
                key.startsWith("FIXED_CAMERA") || key.startsWith("RADAR_FIXE") ||
                    key.startsWith("FIXED_RADAR") -> FIXED_CAMERA
                s.startsWith("POLICE") -> if (s.contains("HID") || s.contains("MOBILE")) POLICE_HIDING else POLICE_VISIBLE
                s.startsWith("ACCIDENT") || s.startsWith("CRASH") -> ACCIDENT_MAJOR
                s.startsWith("JAM") || s.contains("CONGESTION") || s.contains("TAILBACK") -> HARARD_ON_ROAD_CAR_STOPPED
                s.startsWith("ROAD_CLOSED") || s.contains("LANE_CLOS") || s.contains("LANE_CLOSED") -> HARARD_ON_ROAD_LANE_CLOSED
                s.startsWith("CONSTRUCTION") -> HAZRAD_ON_ROAD_CONSTRUCTION
                s.startsWith("WEATHER") -> HAZARD_WEATHER
                s.startsWith("HAZARD") || s.startsWith("HARARD") || s.startsWith("HAZRAD") -> HAZARD_ON_ROAD
                else -> UNKNOWN
            }
        }
    }
}

/**
 * True for alert types that mean the road (part of it or all of it) is closed: road closures
 * reported through SABRE (`ROAD_CLOSED*` wires map to [AlertType.HARARD_ON_ROAD_LANE_CLOSED]),
 * lane closures and roadworks. Used by "Avoid road closures": routing excludes them and
 * navigation re-routes when one sits on the active route.
 */
val AlertType.isRoadClosure: Boolean
    get() = this == AlertType.HARARD_ON_ROAD_LANE_CLOSED || this == AlertType.HAZRAD_ON_ROAD_CONSTRUCTION
