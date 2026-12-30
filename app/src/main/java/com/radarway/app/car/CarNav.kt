package com.radarway.app.car

import androidx.car.app.navigation.model.LaneDirection as CarLaneShape
import androidx.car.app.navigation.model.Maneuver
import com.radarway.app.nav.LaneDirection
import com.radarway.app.nav.LaneGuidance
import com.radarway.app.ui.UiText
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Pure Android Auto model helpers (no Android framework or engine state): Valhalla manoeuvre
 * codes → Car App `Maneuver.TYPE_*`, app lane directions → Car App `LaneDirection.SHAPE_*`,
 * distance / duration / arrival-clock strings and the step cue text.
 *
 * The Car App `TYPE_*` / `SHAPE_*` values are compile-time constants, so this is plain JVM code
 * and is unit-tested in `CarNavTest`.
 */
object CarNav {

    // Valhalla DirectionsType codes (same values as the phone HUD's ui.ManeuverType).
    const val VALHALLA_NONE = 0
    const val VALHALLA_START = 1
    const val VALHALLA_DESTINATION = 4
    const val VALHALLA_BECOMES = 7
    const val VALHALLA_SLIGHT_RIGHT = 9
    const val VALHALLA_RIGHT = 10
    const val VALHALLA_SHARP_RIGHT = 11
    const val VALHALLA_SHARP_LEFT = 14
    const val VALHALLA_LEFT = 15
    const val VALHALLA_SLIGHT_LEFT = 16
    const val VALHALLA_RAMP_STRAIGHT = 17
    const val VALHALLA_RAMP_RIGHT = 18
    const val VALHALLA_ROUNDABOUT_ENTER = 26
    const val VALHALLA_ROUNDABOUT_EXIT = 27
    const val VALHALLA_FERRY_ENTER = 28
    const val VALHALLA_FERRY_EXIT = 29

    /**
     * Valhalla maneuver type → Car App [Maneuver] type. France drives on the right, so a
     * roundabout is entered/exited counter-clockwise (CCW).
     */
    fun carManeuver(valhallaType: Int): Int = when (valhallaType) {
        VALHALLA_NONE -> Maneuver.TYPE_UNKNOWN
        1, 2, 3 -> Maneuver.TYPE_DEPART                          // depart / depart right / left
        4 -> Maneuver.TYPE_DESTINATION
        5 -> Maneuver.TYPE_DESTINATION_RIGHT
        6 -> Maneuver.TYPE_DESTINATION_LEFT
        VALHALLA_BECOMES -> Maneuver.TYPE_NAME_CHANGE
        8 -> Maneuver.TYPE_STRAIGHT                             // continue
        VALHALLA_SLIGHT_RIGHT -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
        VALHALLA_RIGHT -> Maneuver.TYPE_TURN_NORMAL_RIGHT
        VALHALLA_SHARP_RIGHT -> Maneuver.TYPE_TURN_SHARP_RIGHT
        12 -> Maneuver.TYPE_U_TURN_RIGHT
        13 -> Maneuver.TYPE_U_TURN_LEFT
        VALHALLA_SHARP_LEFT -> Maneuver.TYPE_TURN_SHARP_LEFT
        VALHALLA_LEFT -> Maneuver.TYPE_TURN_NORMAL_LEFT
        VALHALLA_SLIGHT_LEFT -> Maneuver.TYPE_TURN_SLIGHT_LEFT
        VALHALLA_RAMP_STRAIGHT -> Maneuver.TYPE_STRAIGHT
        VALHALLA_RAMP_RIGHT -> Maneuver.TYPE_ON_RAMP_NORMAL_RIGHT
        19 -> Maneuver.TYPE_ON_RAMP_NORMAL_LEFT                  // ramp left
        20 -> Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT                // exit right
        21 -> Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT                 // exit left
        22 -> Maneuver.TYPE_STRAIGHT                             // stay straight
        23 -> Maneuver.TYPE_KEEP_RIGHT
        24 -> Maneuver.TYPE_KEEP_LEFT
        25 -> Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED               // merge
        VALHALLA_ROUNDABOUT_ENTER -> Maneuver.TYPE_ROUNDABOUT_ENTER_CCW
        VALHALLA_ROUNDABOUT_EXIT -> Maneuver.TYPE_ROUNDABOUT_EXIT_CCW
        VALHALLA_FERRY_ENTER, VALHALLA_FERRY_EXIT -> Maneuver.TYPE_FERRY_BOAT
        37 -> Maneuver.TYPE_MERGE_RIGHT
        38 -> Maneuver.TYPE_MERGE_LEFT
        else -> Maneuver.TYPE_UNKNOWN
    }

    /** App lane direction → Car App `LaneDirection.SHAPE_*`. */
    fun carLaneShape(direction: LaneDirection): Int = when (direction) {
        LaneDirection.LEFT -> CarLaneShape.SHAPE_NORMAL_LEFT
        LaneDirection.SLIGHT_LEFT -> CarLaneShape.SHAPE_SLIGHT_LEFT
        LaneDirection.STRAIGHT -> CarLaneShape.SHAPE_STRAIGHT
        LaneDirection.SLIGHT_RIGHT -> CarLaneShape.SHAPE_SLIGHT_RIGHT
        LaneDirection.RIGHT -> CarLaneShape.SHAPE_NORMAL_RIGHT
        LaneDirection.SHARP_LEFT -> CarLaneShape.SHAPE_SHARP_LEFT
        LaneDirection.SHARP_RIGHT -> CarLaneShape.SHAPE_SHARP_RIGHT
        LaneDirection.U_TURN -> CarLaneShape.SHAPE_U_TURN_LEFT
        LaneDirection.REVERSE, LaneDirection.MERGE, LaneDirection.UNKNOWN -> CarLaneShape.SHAPE_UNKNOWN
    }

    /**
     * Lanes for the Car App step: per displayed lane, the distinct `shape to recommended` pairs
     * (the lane is recommended when it is [com.radarway.app.nav.LaneInfo.active]). Lanes without a
     * direction are dropped. Empty when the guidance has no lanes.
     */
    fun carLanes(guidance: LaneGuidance): List<List<Pair<Int, Boolean>>> =
        guidance.displayLanes.map { lane ->
            val recommended = lane.active
            lane.directions.map { carLaneShape(it) }.distinct().map { shape -> shape to recommended }
        }.filter { it.isNotEmpty() }

    // -- text ----------------------------------------------------------------------------------

    /** "300 m" below 1 km, "1.2 km" above (Locale.ROOT, same as the phone HUD). */
    fun formatDistance(meters: Double): String {
        if (!meters.isFinite() || meters < 0.0) return "—"
        return if (meters >= 1000.0) {
            String.format(Locale.ROOT, "%.1f km", meters / 1000.0)
        } else {
            "${meters.roundToInt()} m"
        }
    }

    /** "12 min" / "1 h 05" (rounds to the nearest minute, minimum 1 min). */
    fun formatDuration(seconds: Double): String {
        if (!seconds.isFinite() || seconds <= 0.0) return "—"
        val totalMinutes = (seconds / 60.0).roundToInt().coerceAtLeast(1)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours <= 0) "$minutes min" else String.format(Locale.ROOT, "%d h %02d", hours, minutes)
    }

    /** Local wall-clock arrival time "HH:mm" for [remainingSeconds] from now ([nowMs]). */
    fun arrivalClock(nowMs: Long, remainingSeconds: Double, zone: TimeZone = TimeZone.getDefault()): String {
        val secs = if (remainingSeconds.isFinite() && remainingSeconds > 0.0) remainingSeconds else 0.0
        val cal = java.util.Calendar.getInstance(zone)
        cal.timeInMillis = nowMs + (secs * 1000.0).toLong()
        return String.format(Locale.ROOT, "%02d:%02d",
            cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
    }

    /**
     * Connector word before the next manoeuvre ("then …" / "puis …"), following the routing
     * instruction language ([com.radarway.app.core.DirectionsLanguage]) rather than the UI
     * language, so the connector matches the Valhalla instructions next to it.
     */
    fun thenWord(languageCode: String?): String = when (languageCode?.trim()?.lowercase()?.substringBefore('-')) {
        "fr" -> "puis"
        "de" -> "dann"
        "es" -> "luego"
        "it" -> "poi"
        "pt" -> "depois"
        "nl" -> "dan"
        "pl" -> "potem"
        else -> "then"
    }

    /**
     * Cue for the step row: the instruction with the distance folded in when known, e.g.
     * `"In 300 m · Turn right onto Rue X"`. Returns the instruction alone for non-finite/negative
     * distances, and null when there is no instruction text.
     */
    fun stepCue(instruction: String?, distanceMeters: Double): String? {
        val text = instruction?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (!distanceMeters.isFinite() || distanceMeters < 0.0) return text
        return UiText.t(
            "In ${formatDistance(distanceMeters)} · $text",
            "Dans ${formatDistance(distanceMeters)} · $text"
        )
    }
}
