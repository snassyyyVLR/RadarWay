package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Overpass API POI search: adds the shop/amenity/tourism coverage that Photon lacks.
 *
 * Two query modes:
 * - free text: matches the query against `name` (and, when the query refers to a known category
 *   such as "boulangerie" or "station services", against the category's OSM tags instead — plus a
 *   name OR when extra words are present, e.g. "boulangerie Marie");
 * - corridor: the same search around a union of points sampled along a route so POIs within
 *   [searchAlong]'s radius of any point of the trip are returned.
 *
 * [fetch] and [endpoints] are injectable so unit tests never touch the network. [fetch] receives
 * the full GET URL (`<endpoint>?data=<url-encoded QL>`). Endpoints are tried in order until one
 * returns a JSON body containing `"elements"`.
 */
class OverpassPoiClient(
    private val fetch: suspend (url: String) -> String = { url ->
        withContext(Dispatchers.IO) {
            Http.get(
                url,
                mapOf("User-Agent" to "RadarWay/0.9 (Android)"),
                timeoutMs = 5_000,
                readTimeoutMs = 8_000
            )
        }
    },
    private val endpoints: List<String> = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
        "https://overpass.private.coffee/api/interpreter"
    )
) {

    /**
     * Searches named POI features within [radiusM] metres of [near]. A category query
     * ("boulangerie", "toilettes"…) is matched on OSM tags rather than on `name`; any other query
     * is matched against `name`. Results are sorted by distance from [near] and capped at [limit].
     * Never throws except coroutine cancellation; returns an empty list when every endpoint fails
     * or the query is too short.
     */
    suspend fun search(query: String, near: LatLon, radiusM: Int = 15000, limit: Int = 30): List<Place> {
        val text = query.trim()
        if (text.length < 2 || limit <= 0) return emptyList()
        if (!near.lat.isFinite() || !near.lon.isFinite()) return emptyList()
        val encoded = URLEncoder.encode(buildQuery(text, near, radiusM, limit), "UTF-8")
        return fetchQuery(encoded, limit) { places ->
            places.sortedBy { Geo.distanceMeters(near, it.latLon) }
        }
    }

    /**
     * Searches POIs within [radiusM] metres of any point of [corridor] (a route geometry). The
     * corridor is sampled roughly every [radiusM] metres and each sample contributes an
     * `(around:R,lat,lon)` clause to an Overpass union. Category matching applies here too.
     * Results are sorted by distance to the nearest corridor sample and capped at [limit].
     */
    suspend fun searchAlong(
        query: String,
        corridor: List<LatLon>,
        radiusM: Int = 2000,
        limit: Int = 30
    ): List<Place> {
        val text = query.trim()
        if (text.length < 2 || limit <= 0) return emptyList()
        val valid = corridor.filter {
            it.lat.isFinite() && it.lon.isFinite() && it.lat in -90.0..90.0 && it.lon in -180.0..180.0
        }
        if (valid.isEmpty()) return emptyList()
        val radius = radiusM.coerceIn(100, 60_000)
        val encoded = URLEncoder.encode(buildCorridorQuery(text, valid, radius, limit), "UTF-8")
        val anchors = sampleCorridor(valid, radius.toDouble())
        return fetchQuery(encoded, limit) { places ->
            places.sortedBy { place ->
                anchors.minOfOrNull { anchor -> Geo.distanceMeters(anchor, place.latLon) } ?: Double.MAX_VALUE
            }
        }
    }

    /** Tries every endpoint in order until one returns an Overpass JSON body, then orders/limits. */
    private suspend fun fetchQuery(
        encodedQuery: String,
        limit: Int,
        order: (List<Place>) -> List<Place>
    ): List<Place> {
        for (endpoint in endpoints) {
            val body = try {
                fetch("$endpoint?data=$encodedQuery")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            if (!body.contains("\"elements\"")) continue
            // The QL already caps `out`; parse everything returned, then sort and cap locally.
            return order(parseResponse(body, Int.MAX_VALUE)).take(limit)
        }
        return emptyList()
    }

    internal fun buildQuery(query: String, near: LatLon, radiusM: Int, limit: Int): String {
        val radius = radiusM.coerceIn(100, 60_000)
        val cap = limit.coerceIn(1, 200)
        val around = "(around:$radius,${formatCoord(near)})"
        val category = SearchCategories.match(query)
        val clauses = ArrayList<String>()
        if (category != null) {
            clauses += categoryClauses(category, around)
            // "boulangerie Marie": still OR a name match for the full text so a specific shop
            // whose tags are missing/different is not lost. Pure category queries stay tag-only.
            if (!SearchCategories.isPureCategoryQuery(query)) clauses += nameClause(query, around)
        } else {
            clauses += nameClause(query, around)
        }
        return "[out:json][timeout:8];(" + clauses.joinToString(";") + ";);out tags center $cap;"
    }

    internal fun buildCorridorQuery(
        query: String,
        corridor: List<LatLon>,
        radiusM: Int,
        limit: Int
    ): String {
        val radius = radiusM.coerceIn(100, 60_000)
        val cap = limit.coerceIn(1, 200)
        var step = radius.toDouble()
        var points = sampleCorridor(corridor, step)
        if (points.isEmpty()) return ""
        // Keep the GET URL bounded on very long trips by widening the sampling step if needed.
        if (points.size > MAX_CORRIDOR_POINTS) {
            val factor = points.size / MAX_CORRIDOR_POINTS + 1
            step *= factor
            val resampled = sampleCorridor(corridor, step)
            if (resampled.isNotEmpty()) points = resampled
        }
        val category = SearchCategories.match(query)
        val includeName = category == null || !SearchCategories.isPureCategoryQuery(query)
        val clauses = ArrayList<String>()
        for (point in points) {
            val around = "(around:$radius,${formatCoord(point)})"
            if (category != null) {
                clauses += categoryClauses(category, around)
                if (includeName) clauses += nameClause(query, around)
            } else {
                clauses += nameClause(query, around)
            }
        }
        return "[out:json][timeout:8];(" + clauses.joinToString(";") + ";);out tags center $cap;"
    }

    /**
     * Samples [corridor] roughly every [stepMeters] metres: the first point, points at each
     * multiple of the step along the polyline, and the final point. Vertices are joined linearly
     * (adequate at route-point spacing). Invalid coordinates are ignored.
     */
    internal fun sampleCorridor(corridor: List<LatLon>, stepMeters: Double): List<LatLon> {
        val pts = corridor.filter {
            it.lat.isFinite() && it.lon.isFinite() && it.lat in -90.0..90.0 && it.lon in -180.0..180.0
        }
        if (pts.isEmpty()) return emptyList()
        if (pts.size == 1) return pts
        if (!stepMeters.isFinite() || stepMeters <= 0.0) {
            val out = ArrayList<LatLon>()
            for (p in pts) {
                if (out.isEmpty() || Geo.distanceMeters(out.last(), p) > 0.5) out += p
            }
            return out
        }
        val cumulative = DoubleArray(pts.size)
        for (i in 1 until pts.size) {
            cumulative[i] = cumulative[i - 1] + Geo.distanceMeters(pts[i - 1], pts[i])
        }
        val total = cumulative.last()
        if (!total.isFinite() || total <= 0.0) return listOf(pts.first())

        val out = ArrayList<LatLon>()
        var segment = 1
        fun pointAt(distance: Double): LatLon {
            while (segment < pts.size - 1 && cumulative[segment] < distance) segment++
            val c0 = cumulative[segment - 1]
            val c1 = cumulative[segment]
            val t = if (c1 > c0) (distance - c0) / (c1 - c0) else 0.0
            return Geo.lerp(pts[segment - 1], pts[segment], t)
        }
        var distance = 0.0
        while (distance <= total + 1e-6) {
            out += when {
                distance <= 0.0 -> pts.first()
                distance >= total -> pts.last()
                else -> pointAt(distance)
            }
            distance += stepMeters
        }
        if (out.isEmpty() || Geo.distanceMeters(out.last(), pts.last()) > 1.0) out += pts.last()
        return out
    }

    internal fun parseResponse(json: String, limit: Int = 30): List<Place> {
        if (json.isBlank() || limit <= 0) return emptyList()
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return emptyList()
        }
        val elements = root.optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<Place>()
        for (i in 0 until elements.length()) {
            if (out.size >= limit) break
            val element = elements.optJSONObject(i) ?: continue
            val center = element.optJSONObject("center")
            val lat = (center ?: element).optDouble("lat", Double.NaN)
            val lon = (center ?: element).optDouble("lon", Double.NaN)
            if (!lat.isFinite() || !lon.isFinite()) continue
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue

            val tags = element.optJSONObject("tags") ?: continue
            val name = tags.optString("name").trim()
            if (name.isEmpty()) continue

            val category = categoryLabel(tags)
            val displayName = if (category.isNotEmpty()) "$name, $category" else name
            out += Place(
                name = name,
                displayName = displayName,
                lat = lat,
                lon = lon,
                kind = PlaceKind.POI,
                importance = 0.5
            )
        }
        return out
    }

    private fun categoryClauses(category: PoiCategory, around: String): List<String> {
        val clauses = ArrayList<String>(2)
        clauses += "nwr${SearchCategories.categoryFilter(category)}$around"
        // Tourist attractions also cover OSM `historic` features (castles, monuments, ruins…).
        if (category.id == "attraction") clauses += "nwr[\"historic\"]$around"
        return clauses
    }

    private fun nameClause(query: String, around: String): String {
        val escaped = escapeRegex(query)
        return "nwr[\"name\"~\"$escaped\",i]$around[\"~\"^($POI_KEYS)${'$'}\"~\".\"]"
    }

    private fun formatCoord(point: LatLon): String =
        String.format(Locale.ROOT, "%.5f", point.lat) + "," + String.format(Locale.ROOT, "%.5f", point.lon)

    internal companion object {
        /** OSM keys whose values describe POI categories, in display-priority order. */
        val POI_KEY_LIST = listOf(
            "amenity", "shop", "tourism", "leisure", "office", "healthcare", "historic",
            "craft", "aeroway", "public_transport", "emergency", "education", "sport"
        )
        private const val POI_KEYS = "amenity|shop|tourism|leisure|office|healthcare|historic|" +
            "craft|aeroway|public_transport|emergency|education|sport"

        /** Upper bound of corridor sample points baked into one Overpass query URL. */
        const val MAX_CORRIDOR_POINTS = 200

        private val REGEX_META = """\.^$|?*+()[]{}""".toSet()

        /** Strips quotes/backslashes and escapes regex metacharacters for an Overpass regex. */
        internal fun escapeRegex(query: String): String {
            val cleaned = query.replace("\"", "").replace("\\", "").trim().replace(Regex("\\s+"), " ")
            val sb = StringBuilder(cleaned.length + 8)
            for (ch in cleaned) {
                if (ch in REGEX_META) sb.append('\\')
                sb.append(ch)
            }
            return sb.toString()
        }

        private fun categoryLabel(tags: JSONObject): String {
            for (key in POI_KEY_LIST) {
                val value = tags.optString(key).trim()
                if (value.isNotEmpty()) {
                    return value.replace('_', ' ').replaceFirstChar { it.uppercase() }
                }
            }
            return ""
        }
    }
}
