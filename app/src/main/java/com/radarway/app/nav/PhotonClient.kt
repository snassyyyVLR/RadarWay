package com.radarway.app.nav

import com.radarway.app.core.LatLon
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Photon (komoot) geocoder: a free, keyless, OSM-based typeahead that returns **addresses and
 * POIs** (shops, amenities, streets, towns…) in one fast call. It is the planner's primary search
 * source; [GeocodingClient] (Nominatim) stays as a fallback.
 *
 * [get] is injectable so unit tests never touch the network.
 */
class PhotonClient(
    private val get: suspend (url: String) -> String = { url ->
        withContext(Dispatchers.IO) {
            Http.get(
                url,
                mapOf("User-Agent" to "RadarWay/0.6 (Android prototype)"),
                timeoutMs = 6_000,
                readTimeoutMs = 8_000
            )
        }
    },
    private val endpoint: String = "https://photon.komoot.io/api/"
) {

    /** Typeahead search. Empty list on any failure; never throws except cancellation. */
    suspend fun search(query: String, near: LatLon? = null, limit: Int = 10): List<Place> {
        val text = query.trim()
        if (text.length < 2 || limit <= 0) return emptyList()
        val body = try {
            get(buildUrl(text, near, limit))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return emptyList()
        }
        return parseResponse(body).take(limit)
    }

    /**
     * Photon API URL; [near] biases results towards the trip start (lat/lon parameters).
     *
     * For category queries ("gas", "boulangerie", "toilettes"…) a `osm_tag=key:value` filter is
     * added alongside `q` so Photon returns the POIs of that category around the bias point
     * instead of places whose name merely looks similar ("gas" → villages, bus stops…).
     */
    internal fun buildUrl(query: String, near: LatLon?, limit: Int): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val separator = if (endpoint.contains('?')) "&" else "?"
        val builder = StringBuilder(endpoint)
            .append(separator)
            .append("q=").append(encoded)
            .append("&limit=").append(limit)
            .append("&lang=fr")
        val category = SearchCategories.match(query)
        val tag = category?.let { SearchCategories.photonTag(it) }.orEmpty()
        if (tag.isNotEmpty()) {
            builder.append("&osm_tag=").append(URLEncoder.encode(tag, "UTF-8"))
        }
        if (near != null && near.lat.isFinite() && near.lon.isFinite()) {
            builder.append("&lat=").append(String.format(Locale.ROOT, "%.5f", near.lat))
            builder.append("&lon=").append(String.format(Locale.ROOT, "%.5f", near.lon))
        }
        return builder.toString()
    }

    companion object {
        /** OSM keys that describe points of interest (their `osm_value` is shown as a kind label). */
        private val POI_KEYS = setOf(
            "shop", "amenity", "tourism", "leisure", "office", "craft", "healthcare", "historic", "railway", "aeroway"
        )

        /**
         * Parses a Photon GeoJSON `FeatureCollection` into [Place]s.
         * `Place.name`: the feature's `name`, else "housenumber street" for addresses, else the
         * feature kind. `Place.displayName`: "street · postcode city" for POIs, "postcode city"
         * for streets/towns, built from Photon's flat `properties`.
         */
        fun parseResponse(json: String): List<Place> {
            val root = try {
                JSONObject(json)
            } catch (e: Exception) {
                return emptyList()
            }
            val features = root.optJSONArray("features") ?: return emptyList()
            val out = ArrayList<Place>()
            for (i in 0 until features.length()) {
                val feature = features.optJSONObject(i) ?: continue
                val props = feature.optJSONObject("properties") ?: continue
                val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                val lon = coords.optDouble(0, Double.NaN)
                val lat = coords.optDouble(1, Double.NaN)
                if (!lat.isFinite() || !lon.isFinite()) continue
                if (lat !in -90.0..90.0 || lon !in -180.0..180.0) continue

                val name = props.optString("name").trim()
                val street = props.optString("street").trim().ifEmpty { null }
                val house = props.optString("housenumber").trim().ifEmpty { null }
                val city = sequenceOf("city", "district", "county", "state")
                    .map { key -> props.optString(key).trim() }
                    .firstOrNull { it.isNotEmpty() }
                val postcode = props.optString("postcode").trim().ifEmpty { null }
                val kind = kindLabel(props)
                val addressLine = listOfNotNull(house, street).joinToString(" ").trim()

                val title = when {
                    name.isNotEmpty() -> name
                    addressLine.isNotEmpty() -> addressLine
                    kind.isNotEmpty() -> kind
                    else -> "Place"
                }

                val parts = ArrayList<String>(3)
                if (name.isNotEmpty()) {
                    // POI: street context, or the POI kind when there is no street. Towns, streets
                    // and addresses don't need the OSM kind ("Village", "Residential"…).
                    val isPoi = props.optString("osm_key").trim() in POI_KEYS
                    if (addressLine.isNotEmpty()) parts += addressLine else if (isPoi && kind.isNotEmpty()) parts += kind
                }
                val cityLine = listOfNotNull(postcode, city).joinToString(" ").trim()
                if (cityLine.isNotEmpty()) parts += cityLine
                val subtitle = parts.joinToString(" · ").ifEmpty { props.optString("country").ifBlank { "Place" } }

                val importance = props.optDouble("importance", 0.0).let { if (it.isFinite()) it else 0.0 }
                out += Place(
                    name = title,
                    displayName = subtitle,
                    lat = lat,
                    lon = lon,
                    kind = placeKind(props),
                    importance = importance
                )
            }
            return out
        }

        /**
         * Maps Photon's `osm_key`/`osm_value`/`type` onto a [PlaceKind]: towns and villages get
         * their administrative kind, roads are STREET, houses/addresses are ADDRESS, any other
         * tagged feature (amenity, shop, tourism…) is a POI, everything else OTHER.
         */
        fun placeKind(props: JSONObject): PlaceKind {
            val key = props.optString("osm_key").trim().lowercase(Locale.ROOT)
            val value = props.optString("osm_value").trim().lowercase(Locale.ROOT)
            val type = props.optString("type").trim().lowercase(Locale.ROOT)
            return when {
                type == "house" || type == "address" || key == "house" || key == "address" -> PlaceKind.ADDRESS
                key == "place" -> placeKindOf(value.ifEmpty { type })
                key == "highway" -> PlaceKind.STREET
                key.isNotEmpty() -> PlaceKind.POI
                type == "street" || type == "road" -> PlaceKind.STREET
                type == "district" || type == "locality" -> PlaceKind.SUBURB
                else -> placeKindOf(type)
            }
        }

        private fun placeKindOf(value: String): PlaceKind = when (value) {
            "city" -> PlaceKind.CITY
            "town" -> PlaceKind.TOWN
            "village" -> PlaceKind.VILLAGE
            "hamlet" -> PlaceKind.HAMLET
            "suburb", "neighbourhood", "neighborhood", "quarter", "city_district", "district", "borough" -> PlaceKind.SUBURB
            else -> PlaceKind.OTHER
        }

        private fun kindLabel(props: JSONObject): String {
            val value = props.optString("osm_value").trim()
            if (value.isNotEmpty()) return value.replace('_', ' ').replaceFirstChar { it.uppercase() }
            val key = props.optString("osm_key").trim()
            if (key.isEmpty()) return ""
            return key.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
    }
}
