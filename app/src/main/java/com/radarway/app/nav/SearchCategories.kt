package com.radarway.app.nav

/**
 * A group of POIs that a free-text query refers to by category rather than by name
 * ("boulangerie", "station service", "toilets"…).
 *
 * [overpassFilter] is an Overpass QL tag filter fragment appended to `nwr`, e.g.
 * `["amenity"="fuel"]`. [extraOverpassFilters] are additional fragment(s) unioned with it
 * (e.g. `["historic"]` for tourist attractions). [photonTag] is the matching Photon
 * `osm_tag` filter (`key:value`) used to restrict Photon to that POI category.
 * [keywords] are the French and English terms that select this category.
 */
data class PoiCategory(
    val id: String,
    val label: String,
    val overpassFilter: String,
    val keywords: List<String>,
    val extraOverpassFilters: List<String> = emptyList(),
    val photonTag: String = ""
)

/**
 * Pure, JVM-testable category matcher for the place search: turns natural-language category
 * queries into Overpass tag filters so "boulangerie" finds every bakery around instead of only
 * POIs whose name contains "boulangerie".
 *
 * The data now lives in [FrenchSynonyms]; this object is the legacy adapter (same ids, labels,
 * keys and terms) so existing callers keep working unchanged.
 */
object SearchCategories {

    /** English display labels matching the historical [PoiCategory.label] values. */
    private val LABELS: Map<String, String> = mapOf(
        "fuel" to "Fuel station",
        "charging" to "Charging station",
        "parking" to "Parking",
        "toilets" to "Public toilets",
        "bakery" to "Bakery",
        "supermarket" to "Supermarket",
        "convenience" to "Convenience store",
        "pharmacy" to "Pharmacy",
        "hospital" to "Hospital",
        "doctors" to "Doctor",
        "veterinary" to "Veterinary",
        "restaurant" to "Restaurant",
        "fast_food" to "Fast food",
        "cafe_bar" to "Café / bar",
        "tobacco_press" to "Tobacco / press",
        "hotel" to "Hotel",
        "camping" to "Camping",
        "atm" to "ATM",
        "bank" to "Bank",
        "car_wash" to "Car wash",
        "car_repair" to "Car repair",
        "postal" to "Post office",
        "education" to "School",
        "attraction" to "Tourist attraction",
        "sport" to "Sport",
        "park_green" to "Park / garden",
        "hardware" to "Hardware store",
        "laundry" to "Laundry",
        "hairdresser" to "Hairdresser",
        "butcher" to "Butcher",
        "florist" to "Florist",
        "clothes" to "Clothing store",
        "train_station" to "Train station",
        "airport" to "Airport",
        "bus_stop" to "Bus stop",
        "police" to "Police",
        "fire_station" to "Fire station",
        "town_hall" to "Town hall",
        "cinema" to "Cinema",
        "library" to "Library",
        "market" to "Market"
    )

    /** Photon `osm_tag` filters that existed before the synonym table; new categories have none. */
    private val PHOTON_TAGS: Map<String, String> = mapOf(
        "fuel" to "amenity:fuel",
        "charging" to "amenity:charging_station",
        "parking" to "amenity:parking",
        "toilets" to "amenity:toilets",
        "bakery" to "shop:bakery",
        "supermarket" to "shop:supermarket",
        "convenience" to "shop:convenience",
        "pharmacy" to "amenity:pharmacy",
        "hospital" to "amenity:hospital",
        "doctors" to "amenity:doctors",
        "veterinary" to "amenity:veterinary",
        "restaurant" to "amenity:restaurant",
        "fast_food" to "amenity:fast_food",
        "cafe_bar" to "amenity:cafe",
        "tobacco_press" to "shop:tobacco",
        "hotel" to "tourism:hotel",
        "atm" to "amenity:atm",
        "bank" to "amenity:bank",
        "car_wash" to "amenity:car_wash",
        "postal" to "amenity:post_office",
        "education" to "amenity:school",
        "attraction" to "tourism:museum",
        "sport" to "leisure:sports_centre",
        "park_green" to "leisure:park",
        "hardware" to "shop:doityourself",
        "laundry" to "shop:laundry",
        "hairdresser" to "shop:hairdresser",
        "butcher" to "shop:butcher",
        "florist" to "shop:florist",
        "clothes" to "shop:clothes",
        "train_station" to "railway:station",
        "bus_stop" to "highway:bus_stop",
        "police" to "amenity:police",
        "fire_station" to "amenity:fire_station",
        "town_hall" to "amenity:townhall",
        "cinema" to "amenity:cinema",
        "library" to "amenity:library",
        "market" to "amenity:marketplace"
    )

    /**
     * All categories, derived from [FrenchSynonyms.ALL]: first OSM tag as [PoiCategory.overpassFilter],
     * remaining tags as [PoiCategory.extraOverpassFilters], synonym terms as keywords.
     */
    val ALL: List<PoiCategory> = FrenchSynonyms.ALL.map { synonym ->
        val filters = synonym.osmTags.map { it.overpassFilter() }
        require(filters.isNotEmpty()) { "category ${synonym.id} has no OSM tag" }
        PoiCategory(
            id = synonym.id,
            label = LABELS[synonym.id] ?: synonym.labelFr,
            overpassFilter = filters.first(),
            keywords = synonym.terms,
            extraOverpassFilters = filters.drop(1),
            photonTag = PHOTON_TAGS[synonym.id].orEmpty()
        )
    }

    private val BY_ID: Map<String, PoiCategory> = ALL.associateBy { it.id }

    /** Lowercase, accents stripped, punctuation/hyphens turned into single spaces. */
    internal fun normalize(query: String): String = SearchText.normalize(query)

    /** Keyword plus its common French/English plural forms (already normalised). */
    private fun variants(keyword: String): List<String> {
        val kw = normalize(keyword)
        if (kw.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        out += kw
        out += "${kw}s"
        if (kw.length > 3 && kw.endsWith("s")) out += kw.dropLast(1)
        if (kw.length > 4 && kw.endsWith("es")) out += kw.dropLast(2)
        if (kw.endsWith("al")) out += kw.dropLast(2) + "aux"
        if (kw.endsWith("eau")) out += kw.dropLast(3) + "eaux"
        return out.toList()
    }

    /**
     * Detects the category a query refers to. Delegates the matching to
     * [FrenchSynonyms.matchLongest]: an exact keyword or a keyword contained as whole word(s) in
     * the query (singular/plural and accents tolerated), longest keyword wins, guards cancel.
     */
    fun match(query: String): PoiCategory? {
        val q = SearchText.normalize(query)
        if (q.isEmpty()) return null
        val hit = FrenchSynonyms.matchLongest(q) ?: return null
        return BY_ID[hit.category.id]
    }

    /** Overpass QL tag-filter fragment for [category], e.g. `["amenity"="fuel"]`. */
    fun categoryFilter(category: PoiCategory): String = category.overpassFilter

    /** Photon `osm_tag` filter for [category] (`key:value`), or an empty string when none applies. */
    fun photonTag(category: PoiCategory): String = category.photonTag

    /**
     * True when [query] is just the category keyword (optionally with a plural "s"), e.g.
     * "boulangerie" but not "boulangerie Marie". A pure category query needs no name-regex OR.
     */
    internal fun isPureCategoryQuery(query: String): Boolean {
        val q = normalize(query)
        val category = match(query) ?: return false
        return category.keywords.any { keyword ->
            variants(keyword).any { it == q }
        }
    }
}
