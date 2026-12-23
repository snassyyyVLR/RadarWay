package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import kotlin.coroutines.cancellation.CancellationException

/**
 * Risk-aware re-routing for the **lowest-risk** option.
 *
 * Valhalla's own alternatives are near-fastest variants of the same corridor: if every one of
 * them passes a speed camera, picking the "least risky alternative" still hands the driver a
 * camera — even when a nearby detour avoids it entirely. This object asks the router again with
 * the hit locations excluded (`exclude_locations`), round after round, until the best candidate
 * inside the detour budget is risk-free, the router stops producing new routes, or [MAX_ROUNDS]
 * is reached.
 *
 * Pure control flow around two injected callbacks ([riskOf], [riskPoints]) and a suspend
 * [request], so it is unit-tested in JVM (`RiskRouteTest`).
 */
object RiskRoute {

    /** Re-routing rounds: each one excludes the hits of the best candidate found so far. */
    const val MAX_ROUNDS = 3

    /** Valhalla `exclude_locations` budget keeps the request small (same cap as the router). */
    const val MAX_EXCLUDE_POINTS = 25

    /** A hit closer than this to an already excluded point is the same location (GPS noise). */
    const val SAME_POINT_METERS = 25.0

    /**
     * Returns [baseCandidates] plus the routes obtained by excluding the radars / police alerts
     * the best candidate passes.
     *
     * The "best" candidate is the one with the lowest [riskOf] among the candidates within
     * [RouteMath.MAX_DETOUR_FACTOR] of the fastest base candidate (falling back to all candidates
     * when none fits). Every round excludes up to [MAX_EXCLUDE_POINTS] hit points in total
     * (skipping points already excluded); a failing [request] or a round that yields no new
     * candidate ends the loop, so the caller always gets at least [baseCandidates] back.
     */
    suspend fun improve(
        baseQuery: RouteQuery,
        baseCandidates: List<RouteCandidate>,
        riskOf: (RouteCandidate) -> Double,
        riskPoints: (RouteCandidate) -> List<LatLon>,
        request: suspend (RouteQuery) -> List<RouteCandidate>,
        maxRounds: Int = MAX_ROUNDS
    ): List<RouteCandidate> {
        if (baseCandidates.isEmpty()) return baseCandidates
        val all = LinkedHashMap<String, RouteCandidate>()
        for (candidate in baseCandidates) all[candidate.signature()] = candidate
        val fastest = baseCandidates.minOf { it.durationSeconds }
        val cap = fastest * RouteMath.MAX_DETOUR_FACTOR
        val excluded = ArrayList<LatLon>(baseQuery.excludeLocations)
        // Risk scoring samples the whole geometry — score every candidate once, not per comparison.
        val riskCache = HashMap<String, Double>()
        fun risk(candidate: RouteCandidate): Double =
            riskCache.getOrPut(candidate.signature()) { riskOf(candidate) }

        var rounds = 0
        while (rounds < maxRounds) {
            rounds++
            val eligible = all.values.filter { it.durationSeconds <= cap }.ifEmpty { all.values.toList() }
            val ordered = eligible.sortedWith(
                compareBy<RouteCandidate> { risk(it) }.thenBy { it.durationSeconds }
            )
            // Lowest-risk candidate first; skip the ones whose hit points are all excluded
            // already (typically the candidate an earlier round was built from) so every round
            // attacks a different set of radars.
            var chosen: List<LatLon>? = null
            for (candidate in ordered) {
                if (risk(candidate) <= 0.0) break
                val fresh = riskPoints(candidate).filter { p ->
                    p.lat.isFinite() && p.lon.isFinite() &&
                        excluded.none { Geo.distanceMeters(it, p) < SAME_POINT_METERS }
                }
                if (fresh.isNotEmpty()) {
                    chosen = fresh
                    break
                }
            }
            val fresh = chosen ?: break
            if (excluded.size >= MAX_EXCLUDE_POINTS) break
            for (p in fresh) {
                if (excluded.size >= MAX_EXCLUDE_POINTS) break
                excluded += p
            }

            val next = try {
                request(baseQuery.copy(excludeLocations = excluded.toList()))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                break
            }
            var added = 0
            for (candidate in next) {
                if (candidate.geometry.size < 2) continue
                if (all.putIfAbsent(candidate.signature(), candidate) == null) added++
            }
            if (added == 0) break
        }
        return all.values.toList()
    }
}
