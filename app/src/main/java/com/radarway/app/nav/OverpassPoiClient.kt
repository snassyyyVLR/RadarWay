package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Overpass API POI search: adds the shop/amenity/tourism coverage that Photon lacks.
 *
 * Two query modes:
 * - free text: matches the query against `name`, `brand` or `operator` (case- and
 *   accent-insensitive, with optional spaces/hyphens so "total energies" finds "TotalEnergies")
 *   restricted to POI-tagged features; when the query refers to a known category such as
 *   "boulangerie" or "station services", the category's OSM tags are matched instead — plus the
 *   text clauses when extra words are present, e.g. "boulangerie Marie";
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
     * Searches POI features within [radiusM] metres of [near]. A category query
     * ("boulangerie", "toilettes"…) is matched on OSM tags rather than on `name`; any other query
     * is matched against `name`, `brand` and `operator`. Results are sorted by distance from
     * [near] and capped at [limit]. Never throws except coroutine cancellation; returns an empty
     * list when every endpoint fails or the query is too short.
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
            // The QL asks for several times `limit` results (capped at 200) because Overpass does
            // not order by distance; parse everything returned, then sort and cap locally.
            return order(parseResponse(body, Int.MAX_VALUE)).take(limit)
        }
        return emptyList()
    }

    /**
     * Overpass `out` cap: ask for `limit` × [OUT_CAP_FACTOR] elements (bounded to [MAX_OUT_CAP])
     * so that the nearest matches survive the local distance sort even when Overpass returns
     * features in id order.
     */
    private fun outCap(limit: Int): Int =
        (limit.coerceIn(1, MAX_OUT_CAP) * OUT_CAP_FACTOR).coerceAtMost(MAX_OUT_CAP)

    internal fun buildQuery(query: String, near: LatLon, radiusM: Int, limit: Int): String {
        val radius = radiusM.coerceIn(100, 60_000)
        val around = "(around:$radius,${formatCoord(near)})"
        return "[out:json][timeout:8];(" +
            clausesFor(query, around).joinToString(";") +
            ";);out tags center ${outCap(limit)};"
    }

    internal fun buildCorridorQuery(
        query: String,
        corridor: List<LatLon>,
        radiusM: Int,
        limit: Int
    ): String {
        val radius = radiusM.coerceIn(100, 60_000)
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
        val clauses = ArrayList<String>()
        for (point in points) {
            clauses += clausesFor(query, "(around:$radius,${formatCoord(point)})")
        }
        return "[out:json][timeout:8];(" +
            clauses.joinToString(";") +
            ";);out tags center ${outCap(limit)};"
    }

    /** Overpass clauses for one `around` anchor: category tags and/or name/brand/operator text. */
    private fun clausesFor(query: String, around: String): List<String> {
        val category = SearchCategories.match(query)
        val clauses = ArrayList<String>()
        if (category != null) {
            clauses += categoryClauses(category, around)
            // "boulangerie Marie": still OR text matches for the full query so a specific shop
            // whose tags are missing/different is not lost. Pure category queries stay tag-only.
            if (!SearchCategories.isPureCategoryQuery(query)) clauses += textClauses(query, around)
        } else {
            clauses += textClauses(query, around)
        }
        return clauses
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

    /**
     * Parses an Overpass JSON response. Elements without coordinates or tags are skipped.
     * The name falls back through `brand` → `operator` → `ref` → the category label (e.g.
     * "Fuel station") so unnamed fuel stations, parkings and toilets are not dropped; only
     * elements with no usable tag at all are skipped.
     */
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
            val category = categoryLabel(tags)
            val name = firstTag(tags, "name", "brand", "operator", "ref").ifEmpty { category }
            if (name.isEmpty()) continue
            val displayName = if (category.isNotEmpty() && !name.equals(category, ignoreCase = true)) {
                "$name, $category"
            } else {
                name
            }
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
        val filters = ArrayList<String>(2)
        filters += category.overpassFilter
        filters += category.extraOverpassFilters
        return filters.map { filter -> "nwr$filter$around" }
    }

    /** `name` OR `brand` OR `operator` matching the full query, restricted to POI keys. */
    private fun textClauses(query: String, around: String): List<String> {
        val regex = buildTextRegex(query)
        return TEXT_KEYS.map { key ->
            """nwr["$key"~"$regex",i]$POI_KEY_FILTER$around"""
        }
    }

    private fun formatCoord(point: LatLon): String =
        String.format(Locale.ROOT, "%.5f", point.lat) + "," + String.format(Locale.ROOT, "%.5f", point.lon)

    internal companion object {
        /** OSM keys whose values describe POI categories, in display-priority order. */
        val POI_KEY_LIST = listOf(
            "amenity", "shop", "tourism", "leisure", "office", "healthcare", "historic",
            "craft", "aeroway", "public_transport", "emergency", "education", "sport"
        )
        /** Overpass filter keeping only features carrying at least one POI key (any value). */
        private const val POI_KEY_FILTER =
            "[~\"^(amenity|shop|tourism|leisure|office|healthcare|historic|craft|aeroway|public_transport|emergency|education|sport)\$\"~\".\"]"

        /** Tag keys matched for free-text queries, in fallback priority order. */
        private val TEXT_KEYS = listOf("name", "brand", "operator")

        /** Upper bound of corridor sample points baked into one Overpass query URL. */
        const val MAX_CORRIDOR_POINTS = 200

        /** Maximum number of elements requested from Overpass per query. */
        const val MAX_OUT_CAP = 200

        /** Request several times the caller's limit so the local distance sort has a full pool. */
        const val OUT_CAP_FACTOR = 4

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

        /**
         * Builds an Overpass regex matching [query] in a name/brand/operator: accents stripped
         * and matched through character classes ("patisserie" matches "Pâtisserie"), and spaces
         * turned into optional separators so "total energies" matches "TotalEnergies" while
         * "gare de sens" still matches "Gare de Sens".
         */
        internal fun buildTextRegex(query: String): String {
            val decomposed = Normalizer.normalize(query, Normalizer.Form.NFD)
            val stripped = decomposed.replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
            val tokens = stripped.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return escapeRegex(query)
            val sb = StringBuilder()
            for ((index, token) in tokens.withIndex()) {
                if (index > 0) sb.append(SEPARATOR_PATTERN)
                for (ch in token) appendRegexChar(sb, ch)
            }
            return sb.toString()
        }

        /** Optional separator between query words: space, underscore, apostrophe, dot, hyphen. */
        private const val SEPARATOR_PATTERN = "[ _'.-]?"

        private fun appendRegexChar(sb: StringBuilder, ch: Char) {
            when (ch) {
                'a' -> sb.append("[aàâä]")
                'e' -> sb.append("[eéèêë]")
                'i' -> sb.append("[iîï]")
                'o' -> sb.append("[oôö]")
                'u' -> sb.append("[uùûü]")
                'y' -> sb.append("[yÿ]")
                'c' -> sb.append("[cç]")
                else -> if (ch in REGEX_META) sb.append('\\').append(ch) else sb.append(ch)
            }
        }

        private fun firstTag(tags: JSONObject, vararg keys: String): String {
            for (key in keys) {
                if (tags.isNull(key)) continue
                val value = tags.optString(key).trim()
                if (value.isNotEmpty()) return value
            }
            return ""
        }

        private fun categoryLabel(tags: JSONObject): String {
            for (key in POI_KEY_LIST) {
                if (tags.isNull(key)) continue
                val value = tags.optString(key).trim()
                if (value.isNotEmpty()) return prettyLabel(key, value)
            }
            return ""
        }

        private fun prettyLabel(key: String, value: String): String = when ("$key=$value") {
            "amenity=fuel" -> "Fuel station"
            "amenity=charging_station" -> "Charging station"
            "amenity=toilets" -> "Public toilets"
            "amenity=parking" -> "Parking"
            "amenity=pharmacy" -> "Pharmacy"
            "amenity=restaurant" -> "Restaurant"
            "amenity=fast_food" -> "Fast food"
            "amenity=cafe" -> "Café"
            "amenity=bar" -> "Bar"
            "amenity=car_wash" -> "Car wash"
            "amenity=post_office" -> "Post office"
            "amenity=atm" -> "ATM"
            "amenity=bank" -> "Bank"
            "amenity=hospital" -> "Hospital"
            "amenity=doctors" -> "Doctor"
            "shop=bakery" -> "Bakery"
            "shop=supermarket" -> "Supermarket"
            "shop=convenience" -> "Convenience store"
            "tourism=hotel" -> "Hotel"
            else -> value.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
    }
}
