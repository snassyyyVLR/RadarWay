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
    val instruction: String,
    val distanceToManeuverMeters: Double,
    val remainingMeters: Double,
    val remainingSeconds: Double,
    val offRoute: Boolean,
    val maneuverType: Int = 0,
    /** Valhalla type of the NEXT manoeuvre (the arrow shown on the map / in lanes). */
    val nextManeuverType: Int = 0,
    val nextInstruction: String? = null,
    /** Lane / exit-sign guidance for the NEXT manoeuvre (the one the banner counts down to). */
    val lanes: LaneGuidance = LaneGuidance(),
    /** Localised "Exit 12 · Paris" style sign line for the next manoeuvre, or null. */
    val laneSign: String? = null,
    /** Point on the map where the next manoeuvre happens (for the on-map turn arrow marker). */
    val maneuverPoint: LatLon? = null
)
