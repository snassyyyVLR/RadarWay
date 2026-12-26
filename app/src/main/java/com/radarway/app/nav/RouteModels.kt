package com.radarway.app.nav

import com.radarway.app.core.LatLon
import kotlin.math.max
import kotlin.math.roundToInt

/** Travel profile for the routing request. */
enum class TravelMode(val label: String) {
    DRIVING("Driving"),
    WALKING("Walking")
}

/** The four route flavours RadarWay always tries to offer for a driving trip. */
enum class RouteKind(val label: String, val description: String) {
    FASTEST("Fastest", "Shortest travel time"),
    SHORTEST("Shortest", "Fewest kilometres"),
    FUEL_SAVING("Fuel saving", "Estimated lowest fuel use"),
    LOWEST_RISK("Lowest risk", "Fewest speed cameras and police reports")
}

/** One turn-by-turn instruction. [beginIndex] is the vertex index in the route geometry where it starts. */
data class RouteStep(
    val instruction: String,
    val name: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val beginIndex: Int,
    val type: Int = 0,
    val verbalInstruction: String = "",
    /** True when this manoeuvre runs on a toll road (Valhalla `maneuver.toll`). */
    val toll: Boolean = false,
    /** Lanes / exit sign of this manoeuvre (Valhalla `maneuver.intersections`). */
    val laneGuidance: LaneGuidance = LaneGuidance()
)

/** A raw route returned by the routing back-end, before RadarWay classifies it. */
data class RouteCandidate(
    val distanceMeters: Double,
    val durationSeconds: Double,
    val geometry: List<LatLon>,
    val steps: List<RouteStep>,
    val hasTolls: Boolean = false,
    val label: String = "",
    /** Total length of toll manoeuvres (metres) — used for the toll price estimate. */
    val tollMeters: Double = 0.0
) {
    /**
     * Cheap identity used to deduplicate candidates coming from several routing requests:
     * distance (rounded to 10 m) + first/last vertex + vertex count. Duration is deliberately
     * excluded — the same road can come back with a one-second difference between requests.
     */
    fun signature(): String {
        val first = geometry.firstOrNull()
        val last = geometry.lastOrNull()
        return "${(distanceMeters / 10.0).roundToInt()}|" +
            "${first?.lat},${first?.lon}|${last?.lat},${last?.lon}|${geometry.size}"
    }
}

/** A candidate presented to the user under one [kind]. */
data class RouteOption(
    val kind: RouteKind,
    val candidate: RouteCandidate,
    val riskPer100Km: Double = 0.0
) {
    val distanceMeters: Double get() = candidate.distanceMeters
    val durationSeconds: Double get() = candidate.durationSeconds
    val geometry: List<LatLon> get() = candidate.geometry
    val steps: List<RouteStep> get() = candidate.steps
    val riskScore: Int get() = riskPer100Km.roundToInt()
    val hasTolls: Boolean get() = candidate.hasTolls
    /** Paid toll distance in metres (0 when toll-free). */
    val tollMeters: Double get() = if (candidate.hasTolls) candidate.tollMeters else 0.0
    /**
     * Estimated class-1 toll price in euros, or null when the route is toll-free or its toll
     * stretch is too short to price (see [TollMath]).
     */
    val tollCostEur: Double? get() = if (candidate.hasTolls) TollMath.estimateEur(candidate.tollMeters) else null
}

/** The result of one routing request: up to four classified options. */
data class RoutePlan(
    val origin: LatLon,
    val stops: List<LatLon>,
    val mode: TravelMode,
    val avoidTolls: Boolean,
    val options: List<RouteOption>,
    val generatedAtMs: Long
) {
    val destination: LatLon? get() = stops.lastOrNull()
    fun option(kind: RouteKind): RouteOption? = options.firstOrNull { it.kind == kind }
}

/** Broad category of a search result, used by [PlaceRanking] and optionally by the UI. */
enum class PlaceKind { CITY, TOWN, VILLAGE, HAMLET, SUBURB, STREET, POI, ADDRESS, OTHER }

/** A geocoded place (search result or destination). */
data class Place(
    val name: String,
    val displayName: String,
    val lat: Double,
    val lon: Double,
    val kind: PlaceKind = PlaceKind.OTHER,
    /** Source-provided importance (Nominatim/Photon), 0 when unknown; kept for ranking context. */
    val importance: Double = 0.0,
    /** Raw OSM `opening_hours` of a POI-index place, null when unknown. */
    val openingHours: String? = null
) {
    val latLon: LatLon get() = LatLon(lat, lon)
}

/** Input of a routing request. [stops] are the waypoints in order; the last one is the destination. */
data class RouteQuery(
    val origin: LatLon,
    val stops: List<LatLon>,
    val mode: TravelMode,
    val avoidTolls: Boolean,
    val alternatives: Int = 3,
    /**
     * Locations (closed roads, reported road closures) the router must avoid: sent to Valhalla as
     * `exclude_locations`. Empty = no exclusion.
     */
    val excludeLocations: List<LatLon> = emptyList()
)

/**
 * Pure route post-processing: fuel estimate, deduplication and classification of raw candidates
 * into the four user-facing option kinds. No Android, no network, unit-testable.
 */
object RouteMath {

    /**
     * Valhalla's `auto` costing assumes slow default speeds on roads without an OSM `maxspeed`
     * tag (in France many D-roads have none: it estimates ~36 km/h on an 80 km/h road). Calibrated
     * against Google Maps / Waze on the reference trip Sergines → Évry (89140): Valhalla 16.4 min
     * vs 12 / 11 min real → factor ≈ 0.72. Applied to driving durations only, never to walking.
     */
    const val DRIVING_TIME_FACTOR: Double = 0.72

    /** Fuel-saving and lowest-risk options are not allowed to be more than 35 % slower than the fastest route. */
    const val MAX_DETOUR_FACTOR: Double = 1.35

    /**
     * Applies the driving calibration to a candidate's durations (trip and steps):
     * `DRIVING_TIME_FACTOR × timeFactor`. [timeFactor] is the learned residual correction from
     * [EtaCalibration] (1.0 = the factory factor only); invalid values fall back to 1.0.
     */
    fun calibrate(candidate: RouteCandidate, mode: TravelMode, timeFactor: Double = 1.0): RouteCandidate {
        if (mode != TravelMode.DRIVING) return candidate
        val tf = if (timeFactor.isFinite() && timeFactor > 0.0) timeFactor else 1.0
        val factor = DRIVING_TIME_FACTOR * tf
        return candidate.copy(
            durationSeconds = candidate.durationSeconds * factor,
            steps = candidate.steps.map { it.copy(durationSeconds = it.durationSeconds * factor) }
        )
    }

    /**
     * Rough fuel estimate in litres for a candidate, from distance and average speed:
     * 6.5 L/100 km base, a penalty above 70 km/h (aerodynamic drag) and a small penalty for
     * slow stop-and-go averages. Deliberately simple and monotonic, good enough to rank routes.
     */
    /**
     * Unitless relative fuel-use index (lower is better): distance weighted by a penalty for high
     * average speeds and for stop-and-go. It only ranks candidates — RadarWay has no engine
     * consumption data, so it never shows litres.
     */
    fun fuelUseIndex(candidate: RouteCandidate): Double {
        val km = candidate.distanceMeters / 1000.0
        if (km <= 0.0) return 0.0
        val hours = candidate.durationSeconds / 3600.0
        val avgKmh = if (hours > 0.0) km / hours else 0.0
        val speedPenalty = max(0.0, avgKmh - 70.0) * 0.09
        val slowPenalty = if (avgKmh > 0.0 && avgKmh < 25.0) (25.0 - avgKmh) * 0.06 else 0.0
        return km * (6.5 + speedPenalty + slowPenalty)
    }

    /** Removes invalid and duplicate candidates (same signature), keeping the first occurrence. */
    fun dedupe(candidates: List<RouteCandidate>): List<RouteCandidate> {
        val seen = HashSet<String>()
        val out = ArrayList<RouteCandidate>()
        for (candidate in candidates) {
            if (candidate.geometry.size < 2) continue
            if (!candidate.distanceMeters.isFinite() || candidate.distanceMeters <= 0.0) continue
            if (!candidate.durationSeconds.isFinite() || candidate.durationSeconds < 0.0) continue
            if (seen.add(candidate.signature())) out += candidate
        }
        return out
    }

    /**
     * Classifies [candidates] into the options shown to the user.
     *
     * Driving always yields the four kinds ([RouteKind.FASTEST], [RouteKind.SHORTEST],
     * [RouteKind.FUEL_SAVING] and — when [includeRisk] — [RouteKind.LOWEST_RISK]); each kind takes
     * the best *unused* candidate for its metric, and when the back-end returned fewer distinct
     * candidates than kinds, the best overall candidate is reused so all four remain available.
     * Walking yields FASTEST and SHORTEST only.
     *
     * [riskPer100Km] must be pure and fast; it is called once per distinct candidate.
     */
    fun buildOptions(
        candidates: List<RouteCandidate>,
        mode: TravelMode,
        includeRisk: Boolean,
        avoidTolls: Boolean = false,
        timeFactor: Double = 1.0,
        riskPer100Km: (RouteCandidate) -> Double
    ): List<RouteOption> {
        val calibrated = dedupe(candidates.map { calibrate(it, mode, timeFactor) })
        // "Avoid tolls": Valhalla's use_tolls=0 still leaks toll roads through its *alternates*, so
        // any toll-free candidate removes every tolled one from the options.
        val unique = if (avoidTolls && mode == TravelMode.DRIVING) {
            calibrated.filter { !it.hasTolls }.ifEmpty { calibrated }
        } else {
            calibrated
        }
        if (unique.isEmpty()) return emptyList()
        val used = HashSet<String>()
        val options = ArrayList<RouteOption>()
        val fastestDuration = unique.minOf { it.durationSeconds }
        val maxDetourDuration = fastestDuration * MAX_DETOUR_FACTOR

        /**
         * Picks the best candidate by [metric]. When [capToDetour] is set, candidates more than
         * [MAX_DETOUR_FACTOR] slower than the fastest route are not eligible at all, so the "fuel
         * saving" and "lowest risk" options can never turn a 12-minute trip into a 50-minute
         * detour: if every remaining candidate is too slow the best eligible one is reused.
         */
        fun pick(kind: RouteKind, capToDetour: Boolean = false, metric: (RouteCandidate) -> Double) {
            val unused = unique.filter { it.signature() !in used }
            val eligible = if (capToDetour) {
                unique.filter { it.durationSeconds <= maxDetourDuration }
            } else {
                unique
            }
            val unusedEligible = unused.filter { candidate -> eligible.any { it.signature() == candidate.signature() } }
            val pool = when {
                unusedEligible.isNotEmpty() -> unusedEligible
                capToDetour -> eligible.ifEmpty { listOfNotNull(unique.minByOrNull { it.durationSeconds }) }
                else -> unused.ifEmpty { unique }
            }
            val best = pool.minByOrNull(metric) ?: return
            used += best.signature()
            options += RouteOption(
                kind = kind,
                candidate = best,
                riskPer100Km = riskPer100Km(best)
            )
        }

        pick(RouteKind.FASTEST) { it.durationSeconds }
        pick(RouteKind.SHORTEST) { it.distanceMeters }
        if (mode == TravelMode.DRIVING) {
            pick(RouteKind.FUEL_SAVING, capToDetour = true) { fuelUseIndex(it) }
            if (includeRisk) pick(RouteKind.LOWEST_RISK, capToDetour = true) { riskPer100Km(it) }
        }
        return options
    }
}
