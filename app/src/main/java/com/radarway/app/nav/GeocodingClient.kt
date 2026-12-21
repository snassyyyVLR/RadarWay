package com.radarway.app.nav

import java.net.URLEncoder
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException

/**
 * Nominatim (OpenStreetMap) place search client.
 *
 * Requests `addressdetails=1` so results can be displayed cleanly: [Place.name] is the short
 * title (POI name, or "14 Rue Henri Faure"), [Place.displayName] the compact context
 * ("Rue … · 89140 Évry") instead of Nominatim's long comma list.
 *
 * [get] is injectable so unit tests never touch the network. The default lambda identifies the
 * app through a `User-Agent` header, as the Nominatim usage policy requires.
 */
class GeocodingClient(
    private val get: suspend (url: String) -> String = { url ->
        withContext(Dispatchers.IO) {
            Http.get(url, mapOf("User-Agent" to "RadarWay/0.4 (Android prototype)"), timeoutMs = 8_000, readTimeoutMs = 10_000)
        }
    },
    private val endpoint: String = "https://nominatim.openstreetmap.org/search"
) {

    /**
     * Free-text place search. Returns up to [limit] places.
     *
     * A blank [query] (or a non-positive [limit]) returns an empty list without calling [get].
     * Every failure — network, HTTP status, malformed JSON — yields an empty list; this function
     * never throws, except for coroutine cancellation.
     */
    suspend fun search(query: String, limit: Int = 6): List<Place> {
        val text = query.trim()
        if (text.isEmpty() || limit <= 0) return emptyList()
        val body = try {
            get(buildUrl(text, limit))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return emptyList()
        }
        return parseSearchResponse(body).take(limit)
    }

    /** Builds the Nominatim `jsonv2` search URL for [query] (UTF-8, spaces as `+`) and [limit]. */
    internal fun buildUrl(query: String, limit: Int): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val separator = if (endpoint.contains('?')) "&" else "?"
        return "$endpoint${separator}format=jsonv2&addressdetails=1&namedetails=1&limit=$limit&accept-language=fr&q=$encoded"
    }

    internal companion object {
        /**
         * Parses a Nominatim `jsonv2` response (`addressdetails=1`). `lat`/`lon` are strings and
         * parsed with `toDoubleOrNull`; entries that are missing coordinates, non-numeric or out of
         * range are skipped. Returns an empty list on garbage; never throws.
         *
         * `Place.name`: the entry's `name` when non-blank, else "house_number road" from `address`,
         * else the first comma-separated segment of `display_name`.
         * `Place.displayName`: "road · postcode city" built from `address` when available
         * (road only for named POIs), else the raw `display_name`.
         */
        fun parseSearchResponse(json: String): List<Place> {
            if (json.isBlank()) return emptyList()
            val array = try {
                JSONArray(json)
            } catch (e: JSONException) {
                return emptyList()
            }
            val places = ArrayList<Place>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val lat = item.optString("lat", "").trim().toDoubleOrNull() ?: continue
                val lon = item.optString("lon", "").trim().toDoubleOrNull() ?: continue
                if (!lat.isFinite() || !lon.isFinite()) continue
                if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue

                val displayName = item.optString("display_name", "")
                val address = item.optJSONObject("address")
                val road = address?.optString("road").orEmpty().trim().ifEmpty { null }
                val house = address?.optString("house_number").orEmpty().trim().ifEmpty { null }
                val city = CITY_KEYS
                    .mapNotNull { key -> address?.optString(key).orEmpty().trim().ifEmpty { null } }
                    .firstOrNull()
                val postcode = address?.optString("postcode").orEmpty().trim().ifEmpty { null }

                val rawName = item.optString("name", "").trim()
                val addressLine = listOfNotNull(house, road).joinToString(" ").trim()
                val name = when {
                    rawName.isNotEmpty() -> rawName
                    addressLine.isNotEmpty() -> addressLine
                    else -> displayName.substringBefore(',').trim()
                }

                val cityLine = listOfNotNull(postcode, city).joinToString(" ").trim()
                val parts = ArrayList<String>(2)
                if (rawName.isNotEmpty() && road != null) parts += road
                if (cityLine.isNotEmpty()) parts += cityLine
                val cleaned = parts.joinToString(" · ")
                val subtitle = cleaned.ifEmpty { displayName }

                val importance = item.optDouble("importance", 0.0).let { if (it.isFinite()) it else 0.0 }
                places += Place(
                    name = name,
                    displayName = subtitle,
                    lat = lat,
                    lon = lon,
                    kind = placeKind(item),
                    importance = importance
                )
            }
            return places
        }

        /**
         * Maps Nominatim's `category` (older: `class`) + `type` onto a [PlaceKind]. Administrative
         * `boundary` results use `place_rank` (16 = city, 18 = town, 20 = village, 22 = hamlet).
         */
        fun placeKind(item: org.json.JSONObject): PlaceKind {
            val category = item.optString("category").trim().ifEmpty { item.optString("class").trim() }
                .lowercase(java.util.Locale.ROOT)
            val type = item.optString("type").trim().lowercase(java.util.Locale.ROOT)
            return when (category) {
                "" -> placeKindOf(type)
                "place" -> placeKindOf(type)
                "highway" -> PlaceKind.STREET
                "building", "house" -> PlaceKind.ADDRESS
                "boundary" -> if (type == "administrative") placeKindOfRank(item.optInt("place_rank", 30)) else PlaceKind.OTHER
                in POI_CATEGORIES -> PlaceKind.POI
                else -> PlaceKind.OTHER
            }
        }

        private fun placeKindOf(value: String): PlaceKind = when (value) {
            "city" -> PlaceKind.CITY
            "town" -> PlaceKind.TOWN
            "village" -> PlaceKind.VILLAGE
            "hamlet" -> PlaceKind.HAMLET
            "suburb", "neighbourhood", "neighborhood", "quarter", "city_district", "district", "borough" -> PlaceKind.SUBURB
            "house", "house_number" -> PlaceKind.ADDRESS
            else -> PlaceKind.OTHER
        }

        private fun placeKindOfRank(rank: Int): PlaceKind = when {
            rank <= 16 -> PlaceKind.CITY
            rank <= 18 -> PlaceKind.TOWN
            rank <= 20 -> PlaceKind.VILLAGE
            rank <= 22 -> PlaceKind.HAMLET
            else -> PlaceKind.OTHER
        }

        private val POI_CATEGORIES = setOf(
            "amenity", "shop", "tourism", "leisure", "office", "healthcare", "historic", "craft",
            "aeroway", "railway", "public_transport", "emergency", "education", "sport"
        )

        private val CITY_KEYS = listOf("city", "town", "village", "municipality", "hamlet", "suburb", "county")
    }
}
