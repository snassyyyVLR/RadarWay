package com.radarway.app.nav

import java.text.Normalizer
import java.util.Locale

/**
 * A group of POIs that a free-text query refers to by category rather than by name
 * ("boulangerie", "station service", "toilets"…).
 *
 * [overpassFilter] is an Overpass QL tag filter fragment appended to `nwr`, e.g.
 * `["amenity"="fuel"]`. [keywords] are the French and English terms that select this category.
 */
data class PoiCategory(
    val id: String,
    val label: String,
    val overpassFilter: String,
    val keywords: List<String>
)

/**
 * Pure, JVM-testable category matcher for the place search: turns natural-language category
 * queries into Overpass tag filters so "boulangerie" finds every bakery around instead of only
 * POIs whose name contains "boulangerie".
 */
object SearchCategories {

    val ALL: List<PoiCategory> = listOf(
        PoiCategory(
            id = "fuel",
            label = "Fuel station",
            overpassFilter = """["amenity"~"^(fuel|charging_station)$"]""",
            keywords = listOf(
                "station service", "station-services", "station services", "station essence",
                "essence", "fuel", "gas", "gas station", "petrol", "aire de service"
            )
        ),
        PoiCategory(
            id = "bakery",
            label = "Bakery",
            overpassFilter = """["shop"~"^(bakery|pastry)$"]""",
            keywords = listOf("boulangerie", "bakery", "pain", "patisserie", "pâtisserie")
        ),
        PoiCategory(
            id = "convenience",
            label = "Convenience store",
            overpassFilter = """["shop"~"^(convenience|general)$"]""",
            keywords = listOf(
                "epicerie", "épicerie", "superette", "supérette", "proxy", "proxi",
                "convenience", "corner shop", "magasin", "alimentation"
            )
        ),
        PoiCategory(
            id = "supermarket",
            label = "Supermarket",
            overpassFilter = """["shop"="supermarket"]""",
            keywords = listOf(
                "supermarche", "supermarché", "supermarket", "hypermarche", "hypermarché",
                "carrefour", "leclerc", "intermarche", "intermarché", "lidl", "aldi", "casino",
                "monoprix", "btc"
            )
        ),
        PoiCategory(
            id = "parking",
            label = "Parking",
            overpassFilter = """["amenity"="parking"]""",
            keywords = listOf("parking", "stationnement", "park", "parking lot")
        ),
        PoiCategory(
            id = "toilets",
            label = "Public toilets",
            overpassFilter = """["amenity"="toilets"]""",
            keywords = listOf("toilette", "toilettes", "toilets", "wc", "restroom", "public toilet")
        ),
        PoiCategory(
            id = "pharmacy",
            label = "Pharmacy",
            overpassFilter = """["amenity"="pharmacy"]""",
            keywords = listOf("pharmacie", "pharmacy", "drugstore")
        ),
        PoiCategory(
            id = "restaurant",
            label = "Restaurant",
            overpassFilter = """["amenity"="restaurant"]""",
            keywords = listOf(
                "restaurant", "resto", "manger", "food", "burger", "pizzeria", "pizza",
                "kebab", "snack"
            )
        ),
        PoiCategory(
            id = "cafe_bar",
            label = "Café / bar",
            overpassFilter = """["amenity"~"^(cafe|bar|pub)$"]""",
            keywords = listOf("cafe", "café", "bar", "pression", "bistrot", "bistro")
        ),
        PoiCategory(
            id = "fast_food",
            label = "Fast food",
            overpassFilter = """["amenity"="fast_food"]""",
            keywords = listOf(
                "fast food", "fastfood", "mcdo", "mcdonald", "kfc", "burger king", "subway",
                "quick"
            )
        ),
        PoiCategory(
            id = "tobacco_press",
            label = "Tobacco / press",
            overpassFilter = """["shop"~"^(tobacco|newsagent)$"]""",
            keywords = listOf(
                "tabac", "buraliste", "presse", "bar tabac", "newsagent", "tobacco", "kiosque"
            )
        ),
        PoiCategory(
            id = "hospital",
            label = "Hospital",
            overpassFilter = """["amenity"="hospital"]""",
            keywords = listOf(
                "hopital", "hôpital", "hospital", "clinique", "urgences", "chu"
            )
        ),
        PoiCategory(
            id = "charging",
            label = "Charging station",
            overpassFilter = """["amenity"="charging_station"]""",
            keywords = listOf(
                "borne recharge", "recharge", "charging", "charging station", "borne electrique"
            )
        ),
        PoiCategory(
            id = "hotel",
            label = "Hotel",
            overpassFilter = """["tourism"~"^(hotel|guest_house|motel|hostel)$"]""",
            keywords = listOf(
                "hotel", "hôtel", "auberge", "motel", "chambre d'hote", "chambre d'hôte", "gite"
            )
        ),
        PoiCategory(
            id = "atm",
            label = "ATM",
            overpassFilter = """["amenity"="atm"]""",
            keywords = listOf("distributeur", "atm", "dab", "cash", "retrait")
        ),
        PoiCategory(
            id = "car_wash",
            label = "Car wash",
            overpassFilter = """["amenity"="car_wash"]""",
            keywords = listOf("lavage", "car wash", "laverie auto")
        ),
        PoiCategory(
            id = "postal",
            label = "Post office",
            overpassFilter = """["amenity"="post_office"]""",
            keywords = listOf("poste", "la poste", "post office", "bureau de poste")
        ),
        PoiCategory(
            id = "education",
            label = "School",
            overpassFilter = """["amenity"~"^(school|college|university)$"]""",
            keywords = listOf(
                "ecole", "école", "college", "collège", "lycee", "lycée", "school",
                "universite", "université"
            )
        ),
        PoiCategory(
            id = "attraction",
            label = "Tourist attraction",
            overpassFilter = """["tourism"~"^(museum|attraction|viewpoint|monument)$"]""",
            keywords = listOf(
                "musee", "musée", "museum", "chateau", "château", "monument", "attraction",
                "tourisme"
            )
        ),
        PoiCategory(
            id = "sport",
            label = "Sport",
            overpassFilter = """["leisure"~"^(sports_centre|fitness_centre|pitch|stadium|swimming_pool)$"]""",
            keywords = listOf(
                "salle de sport", "gym", "piscine", "stade", "terrain", "sport"
            )
        ),
        PoiCategory(
            id = "park_green",
            label = "Park / garden",
            overpassFilter = """["leisure"~"^(park|playground|garden)$"]""",
            keywords = listOf("parc", "jardin", "aire de jeux", "playground", "garden")
        )
    )

    private val MARKS = Regex("\\p{M}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")

    /** Lowercase, accents stripped, punctuation/hyphens turned into single spaces. */
    internal fun normalize(query: String): String {
        val decomposed = Normalizer.normalize(query, Normalizer.Form.NFD)
        val stripped = decomposed.replace(MARKS, "").lowercase(Locale.ROOT)
        return stripped.replace(NON_ALNUM, " ").trim()
    }

    /**
     * Detects the category a query refers to: an exact keyword, or a keyword contained as whole
     * word(s) in the query (a plural trailing "s" is tolerated: "station services"). When several
     * keywords match, the longest one wins ("bar tabac" → tobacco press over "bar" → café/bar).
     */
    fun match(query: String): PoiCategory? {
        val q = normalize(query)
        if (q.isEmpty()) return null
        var best: PoiCategory? = null
        var bestLength = 0
        for (category in ALL) {
            for (keyword in category.keywords) {
                val kw = normalize(keyword)
                if (kw.isEmpty() || kw.length <= bestLength) continue
                if (matchesWord(q, kw)) {
                    best = category
                    bestLength = kw.length
                }
            }
        }
        return best
    }

    /** Overpass QL tag-filter fragment for [category], e.g. `["amenity"="fuel"]`. */
    fun categoryFilter(category: PoiCategory): String = category.overpassFilter

    /**
     * True when [query] is just the category keyword (optionally with a plural "s"), e.g.
     * "boulangerie" but not "boulangerie Marie". A pure category query needs no name-regex OR.
     */
    internal fun isPureCategoryQuery(query: String): Boolean {
        val q = normalize(query)
        val category = match(query) ?: return false
        return category.keywords.any { keyword ->
            val kw = normalize(keyword)
            kw.isNotEmpty() && (q == kw || q == "${kw}s")
        }
    }

    private fun matchesWord(query: String, keyword: String): Boolean {
        if (query == keyword) return true
        val padded = " $query "
        return padded.contains(" $keyword ") || padded.contains(" ${keyword}s ")
    }
}
