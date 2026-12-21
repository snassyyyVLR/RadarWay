package com.radarway.app.nav

import java.text.Normalizer
import java.util.Locale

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
 */
object SearchCategories {

    val ALL: List<PoiCategory> = listOf(
        PoiCategory(
            id = "fuel",
            label = "Fuel station",
            overpassFilter = """["amenity"="fuel"]""",
            keywords = listOf(
                "station service", "station services", "station de service", "station-service",
                "station essence", "station d essence", "station gaz", "essence", "carburant",
                "carburants", "fuel", "gas", "gas station", "gasoline", "petrol", "petrol station",
                "aire de service", "aire de repos", "pompe a essence", "pompe essence", "gpl"
            ),
            photonTag = "amenity:fuel"
        ),
        PoiCategory(
            id = "charging",
            label = "Charging station",
            overpassFilter = """["amenity"="charging_station"]""",
            keywords = listOf(
                "borne", "bornes", "borne recharge", "borne de recharge", "bornes recharge",
                "bornes de recharge", "recharge", "rechargement", "charging", "charging station",
                "borne electrique", "bornes electriques", "electrique", "électrique",
                "station de recharge", "superchargeur", "supercharger"
            ),
            photonTag = "amenity:charging_station"
        ),
        PoiCategory(
            id = "parking",
            label = "Parking",
            overpassFilter = """["amenity"="parking"]""",
            keywords = listOf(
                "parking", "parkings", "stationnement", "park", "parking lot", "parking public",
                "parc de stationnement", "aire de stationnement", "parking relais", "park and ride"
            ),
            photonTag = "amenity:parking"
        ),
        PoiCategory(
            id = "toilets",
            label = "Public toilets",
            overpassFilter = """["amenity"="toilets"]""",
            keywords = listOf(
                "toilette", "toilettes", "toilet", "toilets", "wc", "restroom", "restrooms",
                "public toilet", "public toilets", "sanitaires", "toilette publique",
                "toilettes publiques"
            ),
            photonTag = "amenity:toilets"
        ),
        PoiCategory(
            id = "bakery",
            label = "Bakery",
            overpassFilter = """["shop"~"^(bakery|pastry)$"]""",
            keywords = listOf(
                "boulangerie", "boulangeries", "boulanger", "bakery", "bakeries", "pain",
                "patisserie", "pâtisserie", "patisseries", "pastry", "viennoiserie"
            ),
            photonTag = "shop:bakery"
        ),
        PoiCategory(
            id = "supermarket",
            label = "Supermarket",
            overpassFilter = """["shop"="supermarket"]""",
            keywords = listOf(
                "supermarche", "supermarché", "supermarches", "supermarket", "supermarkets",
                "hypermarche", "hypermarché", "hypermarches", "grande surface", "grandes surfaces",
                "superstore"
            ),
            photonTag = "shop:supermarket"
        ),
        PoiCategory(
            id = "convenience",
            label = "Convenience store",
            overpassFilter = """["shop"~"^(convenience|grocery|general)$"]""",
            keywords = listOf(
                "epicerie", "épicerie", "epiceries", "superette", "supérette", "superettes",
                "convenience", "convenience store", "corner shop", "magasin", "alimentation",
                "alimentation generale", "general store", "grocery", "grocery store", "epicier",
                "épicier", "proxy", "proxi", "magasin de proximite"
            ),
            photonTag = "shop:convenience"
        ),
        PoiCategory(
            id = "pharmacy",
            label = "Pharmacy",
            overpassFilter = """["amenity"="pharmacy"]""",
            keywords = listOf("pharmacie", "pharmacies", "pharmacy", "drugstore", "chemist"),
            photonTag = "amenity:pharmacy"
        ),
        PoiCategory(
            id = "hospital",
            label = "Hospital",
            overpassFilter = """["amenity"~"^(hospital|clinic)$"]""",
            keywords = listOf(
                "hopital", "hôpital", "hopitaux", "hospital", "hospitals", "clinique", "clinic",
                "urgences", "chu", "centre hospitalier", "emergency room"
            ),
            photonTag = "amenity:hospital"
        ),
        PoiCategory(
            id = "doctors",
            label = "Doctor",
            overpassFilter = """["amenity"~"^(doctors|dentist)$"]""",
            keywords = listOf(
                "docteur", "docteurs", "medecin", "médecin", "medecins", "doctor", "doctors",
                "cabinet medical", "cabinet médical", "generaliste", "généraliste", "dentiste",
                "dentistes", "dentist", "dentists"
            ),
            photonTag = "amenity:doctors"
        ),
        PoiCategory(
            id = "veterinary",
            label = "Veterinary",
            overpassFilter = """["amenity"="veterinary"]""",
            keywords = listOf(
                "veterinaire", "vétérinaire", "veterinaires", "vet", "veterinary",
                "clinique veterinaire"
            ),
            photonTag = "amenity:veterinary"
        ),
        PoiCategory(
            id = "restaurant",
            label = "Restaurant",
            overpassFilter = """["amenity"="restaurant"]""",
            keywords = listOf(
                "restaurant", "restaurants", "resto", "restauration", "manger", "food", "diner",
                "lunch", "pizzeria", "pizza", "kebab", "kebabs", "tacos", "sushi", "brasserie",
                "creperie", "crêperie", "burger", "burgers", "grill", "grillades"
            ),
            photonTag = "amenity:restaurant"
        ),
        PoiCategory(
            id = "fast_food",
            label = "Fast food",
            overpassFilter = """["amenity"="fast_food"]""",
            keywords = listOf(
                "fast food", "fastfood", "fast foods", "snack", "snacks", "snacking", "mcdo",
                "mcdonald", "mcdonalds", "kfc", "burger king", "subway", "quick", "drive",
                "drive thru", "takeaway", "a emporter", "food court"
            ),
            photonTag = "amenity:fast_food"
        ),
        PoiCategory(
            id = "cafe_bar",
            label = "Café / bar",
            overpassFilter = """["amenity"~"^(cafe|bar|pub)$"]""",
            keywords = listOf(
                "cafe", "café", "cafes", "cafés", "bar", "bars", "pub", "pubs", "pression",
                "bistrot", "bistro", "bistrots", "salon de the", "salon de thé", "tea room",
                "coffee", "coffee shop", "cafeteria", "cafétéria"
            ),
            photonTag = "amenity:cafe"
        ),
        PoiCategory(
            id = "tobacco_press",
            label = "Tobacco / press",
            overpassFilter = """["shop"~"^(tobacco|newsagent|kiosk)$"]""",
            keywords = listOf(
                "tabac", "tabacs", "buraliste", "buralistes", "presse", "bar tabac", "newsagent",
                "tobacco", "kiosque", "kiosk", "journaux", "maison de la presse"
            ),
            photonTag = "shop:tobacco"
        ),
        PoiCategory(
            id = "hotel",
            label = "Hotel",
            overpassFilter = """["tourism"~"^(hotel|guest_house|motel|hostel)$"]""",
            keywords = listOf(
                "hotel", "hôtel", "hotels", "hôtels", "auberge", "auberges", "motel", "motels",
                "hostel", "hostels", "auberge de jeunesse", "chambre d hote", "chambre d'hôte",
                "gite", "gîte", "gites", "bed and breakfast", "hebergement", "hébergement"
            ),
            photonTag = "tourism:hotel"
        ),
        PoiCategory(
            id = "atm",
            label = "ATM",
            overpassFilter = """["amenity"="atm"]""",
            keywords = listOf(
                "distributeur", "distributeurs", "distributeur de billets", "atm", "dab", "cash",
                "cash machine", "cashpoint", "retrait", "retrait d argent", "billets"
            ),
            photonTag = "amenity:atm"
        ),
        PoiCategory(
            id = "bank",
            label = "Bank",
            overpassFilter = """["amenity"="bank"]""",
            keywords = listOf("banque", "banques", "bank", "banks", "agence bancaire"),
            photonTag = "amenity:bank"
        ),
        PoiCategory(
            id = "car_wash",
            label = "Car wash",
            overpassFilter = """["amenity"="car_wash"]""",
            keywords = listOf(
                "lavage", "lavage auto", "station de lavage", "car wash", "carwash",
                "laverie auto", "nettoyage auto"
            ),
            photonTag = "amenity:car_wash"
        ),
        PoiCategory(
            id = "postal",
            label = "Post office",
            overpassFilter = """["amenity"="post_office"]""",
            keywords = listOf(
                "poste", "la poste", "post office", "bureau de poste", "bureaux de poste"
            ),
            photonTag = "amenity:post_office"
        ),
        PoiCategory(
            id = "education",
            label = "School",
            overpassFilter = """["amenity"~"^(school|college|university)$"]""",
            keywords = listOf(
                "ecole", "école", "ecoles", "college", "collège", "colleges", "lycee", "lycée",
                "lycees", "school", "schools", "universite", "université", "universities",
                "university", "creche", "crèche", "maternelle", "institut"
            ),
            photonTag = "amenity:school"
        ),
        PoiCategory(
            id = "attraction",
            label = "Tourist attraction",
            overpassFilter = """["tourism"~"^(museum|attraction|viewpoint|monument)$"]""",
            keywords = listOf(
                "musee", "musée", "musees", "museum", "museums", "chateau", "château", "chateaux",
                "monument", "monuments", "attraction", "attractions", "tourisme",
                "tourist attraction", "point de vue", "viewpoint", "galerie", "patrimoine"
            ),
            extraOverpassFilters = listOf("""["historic"]"""),
            photonTag = "tourism:museum"
        ),
        PoiCategory(
            id = "sport",
            label = "Sport",
            overpassFilter = """["leisure"~"^(sports_centre|fitness_centre|pitch|stadium|swimming_pool)$"]""",
            keywords = listOf(
                "salle de sport", "salle de musculation", "musculation", "fitness", "gym", "gyms",
                "piscine", "piscines", "stade", "stades", "terrain", "terrain de sport", "sport",
                "sports", "complexe sportif", "swimming pool", "stadium"
            ),
            photonTag = "leisure:sports_centre"
        ),
        PoiCategory(
            id = "park_green",
            label = "Park / garden",
            overpassFilter = """["leisure"~"^(park|playground|garden)$"]""",
            keywords = listOf(
                "parc", "parcs", "jardin", "jardins", "aire de jeux", "playground", "garden",
                "gardens", "espace vert", "espaces verts", "square"
            ),
            photonTag = "leisure:park"
        ),
        PoiCategory(
            id = "hardware",
            label = "Hardware store",
            overpassFilter = """["shop"~"^(doityourself|hardware|paint)$"]""",
            keywords = listOf(
                "bricolage", "quincaillerie", "hardware", "hardware store", "droguerie",
                "magasin de bricolage", "diy", "do it yourself", "peinture", "outillage"
            ),
            photonTag = "shop:doityourself"
        ),
        PoiCategory(
            id = "laundry",
            label = "Laundry",
            overpassFilter = """["shop"~"^(laundry|dry_cleaning)$"]""",
            keywords = listOf(
                "laverie", "laverie automatique", "laundromat", "laundry", "pressing",
                "dry cleaning", "teinturerie", "blanchisserie"
            ),
            photonTag = "shop:laundry"
        ),
        PoiCategory(
            id = "hairdresser",
            label = "Hairdresser",
            overpassFilter = """["shop"~"^(hairdresser|beauty)$"]""",
            keywords = listOf(
                "coiffeur", "coiffeurs", "coiffure", "hairdresser", "barbier", "barber",
                "salon de coiffure", "salon de beaute", "institut de beaute", "beaute", "onglerie"
            ),
            photonTag = "shop:hairdresser"
        ),
        PoiCategory(
            id = "butcher",
            label = "Butcher",
            overpassFilter = """["shop"~"^(butcher|seafood|deli)$"]""",
            keywords = listOf(
                "boucherie", "boucher", "bouchers", "butcher", "charcuterie", "charcutier",
                "traiteur", "poissonnerie", "poissonnier", "seafood"
            ),
            photonTag = "shop:butcher"
        ),
        PoiCategory(
            id = "florist",
            label = "Florist",
            overpassFilter = """["shop"~"^(florist|garden_centre)$"]""",
            keywords = listOf(
                "fleuriste", "fleuristes", "fleurs", "florist", "flower shop", "jardinerie",
                "garden centre", "garden center"
            ),
            photonTag = "shop:florist"
        ),
        PoiCategory(
            id = "clothes",
            label = "Clothing store",
            overpassFilter = """["shop"~"^(clothes|shoes|fashion|department_store)$"]""",
            keywords = listOf(
                "vetement", "vêtement", "vetements", "vêtements", "magasin de vetements", "clothes",
                "clothing", "fashion", "pret a porter", "prêt-à-porter", "chaussures", "chaussure",
                "shoes", "shoe shop", "grand magasin", "department store"
            ),
            photonTag = "shop:clothes"
        ),
        PoiCategory(
            id = "train_station",
            label = "Train station",
            overpassFilter = """["railway"~"^(station|halt)$"]""",
            keywords = listOf(
                "gare", "gares", "gare sncf", "gare ferroviaire", "train station",
                "railway station", "station de train", "train"
            ),
            photonTag = "railway:station"
        ),
        PoiCategory(
            id = "bus_stop",
            label = "Bus stop",
            overpassFilter = """["highway"="bus_stop"]""",
            keywords = listOf(
                "arret de bus", "arret bus", "arrets de bus", "bus stop", "bus stops",
                "gare routiere", "bus station", "bus"
            ),
            extraOverpassFilters = listOf("""["amenity"="bus_station"]"""),
            photonTag = "highway:bus_stop"
        ),
        PoiCategory(
            id = "police",
            label = "Police",
            overpassFilter = """["amenity"="police"]""",
            keywords = listOf(
                "police", "polices", "commissariat", "commissariats", "gendarmerie",
                "gendarmeries", "gendarmes"
            ),
            photonTag = "amenity:police"
        ),
        PoiCategory(
            id = "fire_station",
            label = "Fire station",
            overpassFilter = """["amenity"="fire_station"]""",
            keywords = listOf(
                "pompier", "pompiers", "fire station", "firefighter", "caserne",
                "caserne de pompiers"
            ),
            photonTag = "amenity:fire_station"
        ),
        PoiCategory(
            id = "town_hall",
            label = "Town hall",
            overpassFilter = """["amenity"="townhall"]""",
            keywords = listOf(
                "mairie", "mairies", "hotel de ville", "town hall", "city hall", "townhall"
            ),
            photonTag = "amenity:townhall"
        ),
        PoiCategory(
            id = "cinema",
            label = "Cinema",
            overpassFilter = """["amenity"="cinema"]""",
            keywords = listOf(
                "cinema", "cinéma", "cinemas", "cinémas", "movie theater", "movie theatre"
            ),
            photonTag = "amenity:cinema"
        ),
        PoiCategory(
            id = "library",
            label = "Library",
            overpassFilter = """["amenity"="library"]""",
            keywords = listOf(
                "bibliotheque", "bibliothèque", "bibliotheques", "library", "libraries",
                "mediatheque", "médiathèque"
            ),
            photonTag = "amenity:library"
        ),
        PoiCategory(
            id = "market",
            label = "Market",
            overpassFilter = """["amenity"="marketplace"]""",
            keywords = listOf(
                "marche", "marché", "marches", "marchés", "market", "markets", "marketplace",
                "halles"
            ),
            photonTag = "amenity:marketplace"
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
     * Detects the category a query refers to: an exact keyword, or a keyword contained as whole
     * word(s) in the query (singular/plural and accents are tolerated: "station services",
     * "pâtisseries"). When several keywords match, the longest one wins
     * ("bar tabac" → tobacco press over "bar" → café/bar).
     */
    fun match(query: String): PoiCategory? {
        val q = normalize(query)
        if (q.isEmpty()) return null
        var best: PoiCategory? = null
        var bestLength = 0
        for (category in ALL) {
            for (keyword in category.keywords) {
                for (kw in variants(keyword)) {
                    if (kw.length <= bestLength) continue
                    if (matchesWord(q, kw)) {
                        best = category
                        bestLength = kw.length
                    }
                }
            }
        }
        return best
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

    private fun matchesWord(query: String, keyword: String): Boolean {
        if (query == keyword) return true
        val padded = " $query "
        return padded.contains(" $keyword ")
    }
}
