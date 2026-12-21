package com.radarway.app.nav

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
     * Searches named POI features ([query] matched against `name`) within [radiusM] metres of
     * [near]. Never throws except coroutine cancellation; returns an empty list when every
     * endpoint fails or the query is too short.
     */
    suspend fun search(query: String, near: LatLon, radiusM: Int = 15000, limit: Int = 30): List<Place> {
        val text = query.trim()
        if (text.length < 2 || limit <= 0) return emptyList()
        if (!near.lat.isFinite() || !near.lon.isFinite()) return emptyList()
        val encoded = URLEncoder.encode(buildQuery(text, near, radiusM, limit), "UTF-8")
        for (endpoint in endpoints) {
            val body = try {
                fetch("$endpoint?data=$encoded")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            if (!body.contains("\"elements\"")) continue
            return parseResponse(body, limit)
        }
        return emptyList()
    }

    internal fun buildQuery(query: String, near: LatLon, radiusM: Int, limit: Int): String {
        val escaped = escapeRegex(query)
        val radius = radiusM.coerceIn(100, 60_000)
        val lat = String.format(Locale.ROOT, "%.5f", near.lat)
        val lon = String.format(Locale.ROOT, "%.5f", near.lon)
        val cap = limit.coerceIn(1, 200)
        return "[out:json][timeout:8];" +
            "(nwr[\"name\"~\"$escaped\",i](around:$radius,$lat,$lon)" +
            "[\"~\"^($POI_KEYS)$\"~\".\"];);" +
            "out tags center $cap;"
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

    internal companion object {
        /** OSM keys whose values describe POI categories, in display-priority order. */
        val POI_KEY_LIST = listOf(
            "amenity", "shop", "tourism", "leisure", "office", "healthcare", "historic",
            "craft", "aeroway", "public_transport", "emergency", "education", "sport"
        )
        private const val POI_KEYS = "amenity|shop|tourism|leisure|office|healthcare|historic|" +
            "craft|aeroway|public_transport|emergency|education|sport"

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
