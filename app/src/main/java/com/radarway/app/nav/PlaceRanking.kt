package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import java.text.Normalizer
import java.util.Locale
import kotlin.math.min

/**
 * Pure, JVM-testable relevance ranking for merged place-search results (Photon + Nominatim +
 * Overpass). The goal is Waze/Google-style behaviour: typing a town name ("Sens") must put the
 * town itself first, ahead of shops or streets whose name merely contains the text, while still
 * surfacing nearby POIs for generic queries ("boulangerie").
 */
object PlaceRanking {

    // Name-match bonuses ----------------------------------------------------------------------
    const val EXACT_NAME_BONUS = 1000.0
    const val PREFIX_BONUS = 600.0
    const val CONTAINS_BONUS = 350.0
    const val TOKEN_BONUS = 200.0

    // Kind bonuses ----------------------------------------------------------------------------
    const val CITY_BONUS = 320.0
    const val TOWN_BONUS = 280.0
    const val VILLAGE_BONUS = 230.0
    const val HAMLET_BONUS = 170.0
    const val SUBURB_BONUS = 140.0
    const val STREET_BONUS = 60.0
    const val POI_BONUS = 80.0
    const val ADDRESS_BONUS = 30.0
    const val OTHER_BONUS = 0.0

    /**
     * Extra bonus for POIs when the query names a POI category ("gas", "parking", "boulangerie").
     * Category results usually carry a brand or unrelated name ("Station-service TotalEnergies")
     * that does not contain the typed word; without this they would rank below any street or
     * address merely containing it. Name matches still score higher (prefix 600, exact 1000).
     */
    const val CATEGORY_POI_BONUS = 400.0

    /** Distance penalty: -1 point per km, capped at 100 km. */
    const val DISTANCE_PENALTY_PER_KM = 1.0
    const val DISTANCE_PENALTY_CAP_KM = 100.0

    /** Same-name places closer than this are treated as the same result. */
    const val DEDUPE_METERS = 120.0

    /** POI results from different sources (Photon/Overpass) can sit ~200 m apart for one shop. */
    const val DEDUPE_POI_METERS = 200.0

    private val WS = Regex("\\s+")
    private val MARKS = Regex("\\p{M}+")

    /**
     * Normalises text for matching: lowercase, accents stripped (é → e…), trimmed, whitespace
     * collapsed to single spaces.
     */
    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val stripped = decomposed.replace(MARKS, "")
        return stripped.lowercase(Locale.ROOT).trim().replace(WS, " ")
    }

    fun kindBonus(kind: PlaceKind): Double = when (kind) {
        PlaceKind.CITY -> CITY_BONUS
        PlaceKind.TOWN -> TOWN_BONUS
        PlaceKind.VILLAGE -> VILLAGE_BONUS
        PlaceKind.HAMLET -> HAMLET_BONUS
        PlaceKind.SUBURB -> SUBURB_BONUS
        PlaceKind.STREET -> STREET_BONUS
        PlaceKind.POI -> POI_BONUS
        PlaceKind.ADDRESS -> ADDRESS_BONUS
        PlaceKind.OTHER -> OTHER_BONUS
    }

    /** Relevance score of [place] for [query] (higher is better), optionally biased by [near]. */
    fun score(query: String, near: LatLon?, place: Place): Double {
        val q = normalize(query)
        val name = normalize(place.name)
        val display = normalize(place.displayName)

        val nameBonus = if (q.isEmpty() || name.isEmpty()) {
            0.0
        } else if (name == q) {
            EXACT_NAME_BONUS
        } else if (name.startsWith(q)) {
            PREFIX_BONUS
        } else if (q.length >= 3 && name.length >= 3 && q.startsWith(name)) {
            // Query is more specific than the name ("Sens-sur-Yonne" vs "Sens").
            PREFIX_BONUS
        } else if (name.contains(q)) {
            CONTAINS_BONUS
        } else {
            val tokens = q.split(' ').filter { it.isNotEmpty() }
            if (tokens.isNotEmpty() && tokens.all { name.contains(it) || display.contains(it) }) {
                TOKEN_BONUS
            } else {
                0.0
            }
        }

        val categoryBonus = if (place.kind == PlaceKind.POI && SearchCategories.match(query) != null) {
            CATEGORY_POI_BONUS
        } else {
            0.0
        }
        var total = nameBonus + kindBonus(place.kind) + categoryBonus
        if (near != null) {
            val km = Geo.distanceMeters(near, place.latLon) / 1000.0
            total -= min(km, DISTANCE_PENALTY_CAP_KM) * DISTANCE_PENALTY_PER_KM
        }
        return total
    }

    private class Scored(val place: Place, val score: Double, val distanceKm: Double)

    /**
     * Ranks [places] for [query], removes near-duplicates (same normalised name within ~120 m, or
     * ~200 m for two POIs) keeping the higher-scored entry, and returns at most [limit] results.
     * Order: score descending, then distance ascending (when [near] is set), then name.
     */
    fun rank(query: String, near: LatLon?, places: List<Place>, limit: Int = 12): List<Place> {
        if (places.isEmpty() || limit <= 0) return emptyList()
        val scored = places.map { place ->
            Scored(
                place = place,
                score = score(query, near, place),
                distanceKm = if (near != null) Geo.distanceMeters(near, place.latLon) / 1000.0 else 0.0
            )
        }.sortedWith(
            compareByDescending<Scored> { it.score }
                .thenBy { it.distanceKm }
                .thenBy { normalize(it.place.name) }
                .thenBy { it.place.name }
        )

        val kept = ArrayList<Scored>(limit)
        for (candidate in scored) {
            val candidateName = normalize(candidate.place.name)
            val duplicate = kept.any { other ->
                normalize(other.place.name) == candidateName &&
                    Geo.distanceMeters(other.place.latLon, candidate.place.latLon) <= dedupeRadius(other.place, candidate.place)
            }
            if (!duplicate) kept += candidate
            if (kept.size >= limit) break
        }
        return kept.map { it.place }
    }

    private fun dedupeRadius(a: Place, b: Place): Double =
        if (a.kind == PlaceKind.POI && b.kind == PlaceKind.POI) DEDUPE_POI_METERS else DEDUPE_METERS
}
