package com.radarway.app.nav

import com.radarway.app.core.LatLon
import com.radarway.app.core.VehicleProfile
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Thrown when a route request is invalid or the routing back-end yields no usable candidate. */
class RouteException(message: String) : Exception(message)

/**
 * Client for a Valhalla `/route` endpoint (POST JSON).
 *
 * [route] issues the primary request and, for driving trips that yielded fewer than four distinct
 * candidates, one extra request tuned for shorter / less-motorway routes. The [post] lambda is
 * injectable so unit tests never touch the network.
 *
 * Default endpoint: RadarWay's self-hosted Valhalla (`https://valhalla.snassyyy.eu/route`, France
 * tiles, time-dependent routing). When it cannot be reached at all the request falls back once to
 * the public Valhalla instance so a self-hosting outage never leaves the app without routes.
 * Driving requests carry `date_time` (depart now, local time) so Valhalla uses its time-dependent
 * speeds (predicted / live traffic when the graph has them) instead of plain free-flow.
 */
class ValhallaRouter(
    private val post: suspend (url: String, body: String) -> String = { url, body ->
        withContext(Dispatchers.IO) {
            Http.post(
                url,
                body,
                mapOf(
                    "Content-Type" to "application/json",
                    "User-Agent" to "RadarWay/0.15 (Android prototype)"
                )
            )
        }
    },
    private val endpoint: String = DEFAULT_ENDPOINT
) {

    /** Endpoints tried in order: the self-hosted Valhalla first, the public instance as a fallback. */
    private val endpoints: List<String> = listOf(endpoint, FALLBACK_ENDPOINT).filter { it.isNotBlank() }.distinct()

    /**
     * Language of the turn-by-turn instructions (`directions_options.language`); the directions
     * language setting writes it (e.g. `fr-FR`, `en-US`). The public Valhalla server supports
     * fr-FR, en-US, de-DE, es-ES, it-IT, nl-NL, pt-PT, pl-PL and more.
     */
    var language: String = "fr-FR"

    /**
     * Time-dependent (traffic-aware) routing: when true, driving requests carry `date_time`
     * (depart now) so Valhalla applies its predicted / live speeds for the departure time. Bound
     * to the "Traffic-aware routing" Settings switch (AppSettings.trafficAwareRouting).
     */
    var trafficAware: Boolean = true

    /**
     * Vehicle profile of driving routes (Settings › Vehicle): a car uses the `auto` costing, a
     * van / truck the `truck` costing with its height / width / length / weight / axle limits
     * (and hazmat restrictions when set), a bus the `bus` costing (bus access on the roads).
     * Walking trips always use `pedestrian`.
     */
    var vehicle: VehicleProfile = VehicleProfile()

    /**
     * Requests routes for [query] and returns every distinct candidate: the primary trip first,
     * then its alternates, then the candidates of one extra "shortest" request when this is a
     * [TravelMode.DRIVING] trip with fewer than four distinct candidates (deduplicated by
     * [RouteCandidate.signature]).
     *
     * The public Valhalla server occasionally answers 5xx/429; the primary request is retried
     * once, and when `avoidTolls` is set a final retry drops the `exclude_tolls` costing option
     * (older Valhalla builds reject unknown costing options with HTTP 400) and keeps the soft
     * `use_tolls = 0` preference. [RouteException] messages carry the underlying cause.
     *
     * @throws RouteException with message `"Invalid route request"` when `stops` is empty or a
     *   coordinate is not finite, `"Routing service unreachable"` when the primary request fails
     *   with an [IOException], or `"No route found"` when the primary response has no candidate.
     *   A failing extra request is ignored: the primary candidates are returned.
     */
    suspend fun route(query: RouteQuery): List<RouteCandidate> {
        if (query.stops.isEmpty() || !query.origin.isUsable() || query.stops.any { !it.isUsable() }) {
            throw RouteException("Invalid route request")
        }
        // Depart-now timestamp for Valhalla's time-dependent routing (local time, no seconds).
        val departAt = if (query.mode == TravelMode.DRIVING && trafficAware) localDepartNow() else null
        val primaryBody = buildRequestJson(query, shortest = false, useHighways = null, departAt = departAt)
        val primaryOutcome = postAny(primaryBody)
        var primaryResponse = primaryOutcome.body
        var lastError = primaryOutcome.error
        var workingEndpoint = primaryOutcome.url
        if (primaryResponse == null && query.avoidTolls) {
            // Drop the hard `exclude_tolls` option and keep only `use_tolls = 0`.
            val softBody = buildRequestJson(
                query,
                shortest = false,
                useHighways = null,
                language = language,
                hardExcludeTolls = false,
                departAt = departAt
            )
            val softOutcome = postAny(softBody)
            primaryResponse = softOutcome.body
            lastError = softOutcome.error
            workingEndpoint = softOutcome.url ?: workingEndpoint
        }
        if (primaryResponse == null) {
            throw RouteException("Routing service unreachable (${lastError?.message?.take(140) ?: "network error"})")
        }
        val primary = parseRouteResponse(primaryResponse)
        if (primary.isEmpty()) throw RouteException("No route found")

        val merged = ArrayList<RouteCandidate>()
        val seen = HashSet<String>()
        fun add(candidates: List<RouteCandidate>) {
            for (candidate in candidates) {
                if (candidate.geometry.size < 2) continue
                if (seen.add(candidate.signature())) merged += candidate
            }
        }
        add(primary)
        if (merged.isEmpty()) throw RouteException("No route found")

        if (query.mode == TravelMode.DRIVING && merged.size < 4) {
            // Extra "shortest" request on the endpoint that just answered (one attempt, failures ignored).
            val extraBody = buildRequestJson(query, shortest = true, useHighways = 0.35, departAt = departAt)
            val extra = try {
                parseRouteResponse(post(workingEndpoint ?: endpoint, extraBody))
            } catch (e: IOException) {
                emptyList()
            }
            add(extra)
        }
        return merged
    }

    /** Result of [postAny]: the body, the last error, and the endpoint that answered. */
    private class PostOutcome(val body: String?, val error: IOException?, val url: String?)

    /**
     * POSTs [body] to the endpoints in order (self-hosted first, public fallback second), retrying
     * each [attemptsPerEndpoint] times on [IOException]. Returns the first successful body with
     * the endpoint that produced it, or null with the last error.
     */
    private suspend fun postAny(
        body: String,
        attemptsPerEndpoint: Int = 2
    ): PostOutcome {
        var lastError: IOException? = null
        for (target in endpoints) {
            for (attempt in 0 until attemptsPerEndpoint) {
                try {
                    return PostOutcome(post(target, body), null, target)
                } catch (e: IOException) {
                    lastError = e
                    if (attempt + 1 < attemptsPerEndpoint) delay(600)
                }
            }
        }
        return PostOutcome(null, lastError, null)
    }

    /** "yyyy-MM-dd'T'HH:mm" for right now in the device time zone (Valhalla local date_time value). */
    internal fun localDepartNow(nowMs: Long = System.currentTimeMillis()): String {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm", java.util.Locale.US)
        return format.format(java.util.Date(nowMs))
    }

    /** One request body for [query]; [shortest]/[useHighways] only apply to [TravelMode.DRIVING]. */
    internal fun buildRequestJson(
        query: RouteQuery,
        shortest: Boolean,
        useHighways: Double?,
        departAt: String? = null
    ): String = buildRequestJson(query, shortest, useHighways, language, departAt = departAt)

    /** Variant of [buildRequestJson] with an explicit Valhalla `directions_options.language`. */
    internal fun buildRequestJson(
        query: RouteQuery,
        shortest: Boolean,
        useHighways: Double?,
        language: String,
        hardExcludeTolls: Boolean = true,
        departAt: String? = null
    ): String {
        val locations = JSONArray()
        val points = listOf(query.origin) + query.stops
        for (i in points.indices) {
            val location = JSONObject()
            location.put("lat", points[i].lat)
            location.put("lon", points[i].lon)
            // "break" (pass through the point) for every point but the destination.
            if (i < points.lastIndex) location.put("type", "break")
            locations.put(location)
        }

        val driving = query.mode == TravelMode.DRIVING
        val profile = if (driving) vehicle else VehicleProfile()
        val costing = if (driving) profile.costing else "pedestrian"
        val root = JSONObject()
        root.put("locations", locations)
        root.put("costing", costing)

        // Avoid reported road closures on the path: Valhalla's `exclude_locations` takes an array
        // of {lat, lon} points and routes around the road at each point (verified against the
        // public Valhalla server: a point on the route makes it detour).
        val excludes = query.excludeLocations.filter { p ->
            p.lat.isFinite() && p.lon.isFinite() && p.lat in -90.0..90.0 && p.lon in -180.0..180.0
        }.take(MAX_EXCLUDE_LOCATIONS)
        if (excludes.isNotEmpty()) {
            val array = JSONArray()
            for (p in excludes) {
                array.put(JSONObject().put("lat", p.lat).put("lon", p.lon))
            }
            root.put("exclude_locations", array)
        }

        val directions = JSONObject()
        directions.put("units", "kilometers")
        directions.put("language", language)
        root.put("directions_options", directions)

        if (driving) {
            if (query.alternatives > 0) root.put("alternates", query.alternatives)
            if (departAt != null) {
                // Time-dependent routing: with a departure time Valhalla applies its predicted /
                // live traffic speeds (whenever the graph or the traffic overlay has them).
                root.put("date_time", JSONObject().put("type", 1).put("value", departAt))
            }
            val options = JSONObject()
            if (query.avoidTolls) {
                options.put("use_tolls", 0.0)
                // Hard exclusion keeps toll roads out entirely; some Valhalla deployments reject
                // the option, so the caller can retry with only the soft preference.
                if (hardExcludeTolls) options.put("exclude_tolls", true)
            }
            if (shortest) options.put("shortest", true)
            if (useHighways != null) options.put("use_highways", useHighways)
            // Truck costing: the vehicle dimensions make Valhalla respect height / width / length
            // limits, weight and axle limits and hazmat restrictions on the way.
            if (profile.usesTruckDimensions) {
                options.put("height", profile.heightM)
                options.put("width", profile.widthM)
                options.put("length", profile.lengthM)
                options.put("weight", profile.weightT)
                options.put("axle_load", profile.axleLoadT)
                options.put("axle_count", profile.axleCount)
                if (profile.hazmat) options.put("hazmat", true)
            }
            if (options.length() > 0) {
                val costingOptions = JSONObject()
                costingOptions.put(costing, options)
                root.put("costing_options", costingOptions)
            }
        }
        return root.toString()
    }

    internal companion object {
        /** RadarWay's self-hosted Valhalla (France tiles, time-dependent routing). */
        const val DEFAULT_ENDPOINT = "https://valhalla.snassyyy.eu/route"

        /** Public Valhalla instance used only when the self-hosted endpoint is unreachable. */
        const val FALLBACK_ENDPOINT = "https://valhalla1.openstreetmap.de/route"

        /** Upper bound of `exclude_locations` points sent in one routing request. */
        const val MAX_EXCLUDE_LOCATIONS = 25

        /**
         * Parses a Valhalla `/route` response body into candidates: the primary trip first, then
         * every alternate (`alternates[i].trip`), skipping candidates with fewer than two
         * geometry vertices. Returns an empty list for an error body (`"error"` / `"error_code"`)
         * or garbage. Never throws.
         */
        fun parseRouteResponse(json: String): List<RouteCandidate> {
            if (json.isBlank()) return emptyList()
            val root = try {
                JSONObject(json)
            } catch (e: JSONException) {
                return emptyList()
            }
            if (root.has("error") || root.has("error_code")) return emptyList()
            val candidates = ArrayList<RouteCandidate>()
            root.optJSONObject("trip")?.let { trip ->
                parseTrip(trip)?.let { candidates += it }
            }
            val alternates = root.optJSONArray("alternates")
            if (alternates != null) {
                for (i in 0 until alternates.length()) {
                    val trip = alternates.optJSONObject(i)?.optJSONObject("trip") ?: continue
                    parseTrip(trip)?.let { candidates += it.copy(label = "alternate") }
                }
            }
            return candidates
        }

        /**
         * Parses one Valhalla `trip` object into a candidate labelled `"primary"`.
         *
         * Every leg's `shape` is decoded at precision 6 and the leg geometries are concatenated;
         * each maneuver's `begin_shape_index` is offset by the vertex count of the preceding legs
         * so [RouteStep.beginIndex] indexes the combined geometry. Distance comes from
         * `summary.length` (km), falling back to the sum of leg summaries, then to the sum of step
         * lengths; duration comes from `summary.time`, falling back to the sum of leg / step
         * times. Returns null when the trip has no usable geometry or a non-zero `status`.
         */
        fun parseTrip(trip: JSONObject): RouteCandidate? {
            if (trip.optInt("status", 0) != 0) return null
            val legs = trip.optJSONArray("legs") ?: return null

            val geometry = ArrayList<LatLon>()
            val steps = ArrayList<RouteStep>()
            var legsKm = 0.0
            var legsSeconds = 0.0
            var stepsMeters = 0.0
            var stepsSeconds = 0.0

            for (i in 0 until legs.length()) {
                val leg = legs.optJSONObject(i) ?: continue
                val offset = geometry.size
                geometry += PolylineDecoder.decode(leg.optString("shape", ""), 6)

                val legSummary = leg.optJSONObject("summary")
                legSummary?.finiteDouble("length")?.let { legsKm += it }
                legSummary?.finiteDouble("time")?.let { legsSeconds += it }

                val maneuvers = leg.optJSONArray("maneuvers") ?: continue
                for (j in 0 until maneuvers.length()) {
                    val maneuver = maneuvers.optJSONObject(j) ?: continue
                    val meters = (maneuver.finiteDouble("length") ?: 0.0) * 1000.0
                    val seconds = maneuver.finiteDouble("time") ?: 0.0
                    val names = maneuver.optJSONArray("street_names")
                    val name = if (names != null && names.length() > 0) names.optString(0, "") else ""
                    val toll = maneuver.optBoolean("toll", false)
                    steps += RouteStep(
                        instruction = maneuver.optString("instruction", ""),
                        name = name,
                        distanceMeters = meters,
                        durationSeconds = seconds,
                        beginIndex = offset + maneuver.optInt("begin_shape_index", 0),
                        type = maneuver.optInt("type", 0),
                        verbalInstruction = maneuver.optString("verbal_post_transition_instruction", ""),
                        toll = toll,
                        laneGuidance = LaneGuidanceParser.forManeuver(maneuver)
                    )
                    stepsMeters += meters
                    stepsSeconds += seconds
                }
            }
            if (geometry.size < 2) return null

            val summary = trip.optJSONObject("summary")
            val summaryKm = summary?.finiteDouble("length")
            val summarySeconds = summary?.finiteDouble("time")
            val distanceKm = when {
                summaryKm != null && summaryKm > 0.0 -> summaryKm
                legsKm > 0.0 -> legsKm
                else -> stepsMeters / 1000.0
            }
            val durationSeconds = when {
                summarySeconds != null -> summarySeconds
                legsSeconds > 0.0 -> legsSeconds
                else -> stepsSeconds
            }
            // Toll distance comes from the manoeuvres only (see TollMath): approach/exit manoeuvres
            // and fragments shorter than MIN_TOLL_SECTION_M are not toll journeys. `summary.has_toll`
            // is only a fallback for a payload without a single `toll` manoeuvre flag.
            val tollMeters = TollMath.tollMeters(steps)
            val summaryHasToll = summary?.optBoolean("has_toll", false) ?: false
            val hasTolls = tollMeters > 0.0 || (summaryHasToll && steps.none { it.toll })
            return RouteCandidate(
                distanceMeters = distanceKm * 1000.0,
                durationSeconds = durationSeconds,
                geometry = geometry,
                steps = steps,
                hasTolls = hasTolls,
                label = "primary",
                tollMeters = tollMeters
            )
        }
    }
}

private fun LatLon.isUsable(): Boolean = lat.isFinite() && lon.isFinite()

private fun JSONObject.finiteDouble(name: String): Double? {
    val value = optDouble(name, Double.NaN)
    return if (value.isFinite()) value else null
}
