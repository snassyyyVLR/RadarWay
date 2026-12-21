package com.radarway.app.drive

import com.radarway.app.core.LatLon
import com.radarway.app.nav.LaneGuidance
import com.radarway.app.nav.RouteOption
import com.radarway.app.nav.RoutePlan

/** Navigation session: the chosen route plus the plan it came from. */
data class ActiveNavigation(
    val plan: RoutePlan,
    val option: RouteOption,
    val startedAtMs: Long
)

/** Values shown in the navigation instruction banner. */
data class NavHud(
    /** What to do next (the upcoming manoeuvre, or the current instruction on the last leg). */
    val instruction: String,
    val distanceToManeuverMeters: Double,
    val remainingMeters: Double,
    val remainingSeconds: Double,
    val offRoute: Boolean,
    /** Valhalla type of the instruction shown in [instruction] (drives the banner arrow). */
    val maneuverType: Int = 0,
    /** Valhalla type of the manoeuvre AFTER [instruction] (the arrow of the "THEN" row). */
    val nextManeuverType: Int = 0,
    val nextInstruction: String? = null,
    /** Lane / exit-sign guidance for [instruction] (the manoeuvre the banner counts down to). */
    val lanes: LaneGuidance = LaneGuidance(),
    /** Localised "Exit 12 · Paris" style sign line for the next manoeuvre, or null. */
    val laneSign: String? = null,
    /** Point on the map where the next manoeuvre happens (for the on-road turn arrow). */
    val maneuverPoint: LatLon? = null,
    /** Heading (degrees clockwise from north) of the road approached before the manoeuvre. */
    val maneuverRotationDeg: Double = 0.0,
    /** Vertex index of the manoeuvre in the active route geometry (for the on-road arrow polygon). */
    val maneuverIndex: Int = -1
)
