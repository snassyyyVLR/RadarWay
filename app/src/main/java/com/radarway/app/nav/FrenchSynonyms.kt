package com.radarway.app.nav

/**
 * One OSM tag constraint of a category, e.g. `amenity=fuel` or `historic=*` (no value).
 *
 * [osmiumExpr] is the Osmium `tags-filter` expression used by the offline POI ingestion tool,
 * [overpassFilter] the Overpass QL fragment used by the legacy category matcher.
 */
data class OsmTag(val key: String, val values: List<String> = emptyList()) {

    /** Osmium tags-filter expression, e.g. `nwr/amenity=fuel` or `nwr/shop=bakery,pastry`. */
    fun osmiumExpr(): String =
        if (values.isEmpty()) "nwr/$key" else "nwr/$key=${values.joinToString(",")}"

    /** Overpass QL fragment used today by [SearchCategories], e.g. `["amenity"="fuel"]`. */
    fun overpassFilter(): String = when {
        values.isEmpty() -> """["$key"]"""
        values.size == 1 -> """["$key"="${values[0]}"]"""
        else -> """["$key"~"^(${values.joinToString("|")})$"]"""
    }
}

/**
 * A POI category of the French synonym dictionary.
 *
 * @property id stable id, same as [SearchCategories] (`fuel`, `bakery`…).
 * @property labelFr French display label ("Station service").
 * @property osmTags primary Overpass/tags-filter tag plus extra unioned tags.
 * @property terms raw French/English search terms; normalized at init via [SearchText.normalize].
 * @property guards normalized phrases that cancel this category's match (e.g. "poste de secours"
 *   must not resolve to `postal`).
 */
data class SynonymCategory(
    val id: String,
    val labelFr: String,
    val osmTags: List<OsmTag>,
    val terms: List<String>,
    val guards: List<String> = emptyList()
)

/**
 * Result of [FrenchSynonyms.matchLongest]: the winning category and the whole-word variant that
 * matched (already normalized, e.g. `"station services"` for a `"station service"` term). Callers
 * remove [matchedTerm] from the query to build the residual name filter.
 */
data class SynonymMatch(val category: SynonymCategory, val matchedTerm: String)

/**
 * French/English synonym dictionary for POI category detection (design: docs/search-architecture.md
 * §4). Pure Kotlin, JVM-testable. Terms are matched as whole-word sequences over text already
 * normalized with [SearchText.normalize]; the longest matching term wins and a category whose
 * [SynonymCategory.guards] phrase appears is skipped.
 */
object FrenchSynonyms {

    val ALL: List<SynonymCategory> = listOf(
        SynonymCategory(
            id = "fuel",
            labelFr = "Station service",
            // Canonical tag only: supermarket shop nodes are NOT fuel stations (the price feed
            // enrichment adds unnamed stations separately, see docs/search-architecture.md §5.4).
            osmTags = listOf(
                OsmTag("amenity", listOf("fuel"))
            ),
            terms = listOf(
                "station service", "station services", "station de service", "station-service",
                "station essence", "station d essence", "station a essence", "station gaz",
                "pompe a essence", "pompe essence", "essence", "carburant", "carburants",
                "gazole", "gasoil", "diesel", "fuel", "gas", "gas station", "gasoline",
                "petrol", "petrol station", "sp95", "sp98", "e10", "e85", "gpl",
                "aire de service", "aire de repos"
            )
        ),
        SynonymCategory(
            id = "charging",
            labelFr = "Borne de recharge",
            osmTags = listOf(OsmTag("amenity", listOf("charging_station"))),
            terms = listOf(
                "borne", "bornes", "borne recharge", "borne de recharge", "bornes recharge",
                "bornes de recharge", "recharge", "rechargement", "recharge electrique",
                "borne electrique", "bornes electriques", "electrique", "électrique",
                "vehicule electrique", "voiture electrique", "station de recharge",
                "superchargeur", "supercharger", "charging", "charging station"
            )
        ),
        SynonymCategory(
            id = "parking",
            labelFr = "Parking",
            osmTags = listOf(OsmTag("amenity", listOf("parking"))),
            terms = listOf(
                "parking", "parkings", "stationnement", "park", "parking lot", "parking public",
                "parc de stationnement", "aire de stationnement", "parking relais", "park and ride"
            )
        ),
        SynonymCategory(
            id = "toilets",
            labelFr = "Toilettes publiques",
            osmTags = listOf(OsmTag("amenity", listOf("toilets"))),
            terms = listOf(
                "toilette", "toilettes", "toilet", "toilets", "wc", "restroom", "restrooms",
                "public toilet", "public toilets", "sanitaires", "toilette publique",
                "toilettes publiques"
            )
        ),
        SynonymCategory(
            id = "bakery",
            labelFr = "Boulangerie",
            osmTags = listOf(OsmTag("shop", listOf("bakery", "pastry"))),
            terms = listOf(
                "boulangerie", "boulangeries", "boulanger", "bakery", "bakeries", "pain",
                "patisserie", "pâtisserie", "patisseries", "pastry", "viennoiserie"
            )
        ),
        SynonymCategory(
            id = "supermarket",
            labelFr = "Supermarché",
            osmTags = listOf(OsmTag("shop", listOf("supermarket"))),
            terms = listOf(
                "supermarche", "supermarché", "supermarches", "supermarket", "supermarkets",
                "hypermarche", "hypermarché", "hypermarches", "grande surface", "grandes surfaces",
                "superstore"
            )
        ),
        SynonymCategory(
            id = "convenience",
            labelFr = "Supérette / épicerie",
            osmTags = listOf(OsmTag("shop", listOf("convenience", "grocery", "general"))),
            terms = listOf(
                "epicerie", "épicerie", "epiceries", "superette", "supérette", "superettes",
                "convenience", "convenience store", "corner shop", "magasin", "alimentation",
                "alimentation generale", "general store", "grocery", "grocery store", "epicier",
                "épicier", "proxy", "proxi", "magasin de proximite"
            )
        ),
        SynonymCategory(
            id = "pharmacy",
            labelFr = "Pharmacie",
            osmTags = listOf(OsmTag("amenity", listOf("pharmacy"))),
            terms = listOf(
                "pharmacie", "pharmacies", "pharmacy", "drugstore", "chemist", "pharmacie de garde"
            )
        ),
        SynonymCategory(
            id = "hospital",
            labelFr = "Hôpital / clinique",
            osmTags = listOf(OsmTag("amenity", listOf("hospital", "clinic"))),
            terms = listOf(
                "hopital", "hôpital", "hopitaux", "hospital", "hospitals", "clinique", "clinics",
                "clinic", "urgences", "chu", "centre hospitalier", "emergency room"
            )
        ),
        SynonymCategory(
            id = "doctors",
            labelFr = "Médecin",
            osmTags = listOf(OsmTag("amenity", listOf("doctors", "dentist"))),
            terms = listOf(
                "docteur", "docteurs", "medecin", "médecin", "medecins", "doctor", "doctors",
                "cabinet medical", "cabinet médical", "generaliste", "généraliste", "dentiste",
                "dentistes", "dentist", "dentists"
            )
        ),
        SynonymCategory(
            id = "veterinary",
            labelFr = "Vétérinaire",
            osmTags = listOf(OsmTag("amenity", listOf("veterinary"))),
            terms = listOf(
                "veterinaire", "vétérinaire", "veterinaires", "vet", "veterinary",
                "clinique veterinaire"
            )
        ),
        SynonymCategory(
            id = "restaurant",
            labelFr = "Restaurant",
            osmTags = listOf(OsmTag("amenity", listOf("restaurant"))),
            terms = listOf(
                "restaurant", "restaurants", "resto", "restauration", "manger", "food", "diner",
                "lunch", "pizzeria", "pizza", "kebab", "kebabs", "tacos", "sushi", "brasserie",
                "creperie", "crêperie", "burger", "burgers", "grill", "grillades"
            )
        ),
        SynonymCategory(
            id = "fast_food",
            labelFr = "Restauration rapide",
            osmTags = listOf(OsmTag("amenity", listOf("fast_food"))),
            terms = listOf(
                "fast food", "fastfood", "fast foods", "snack", "snacks", "snacking", "mcdo",
                "mcdonald", "mcdonalds", "kfc", "burger king", "subway", "quick", "drive",
                "drive thru", "takeaway", "a emporter", "food court"
            )
        ),
        SynonymCategory(
            id = "cafe_bar",
            labelFr = "Café / bar",
            osmTags = listOf(OsmTag("amenity", listOf("cafe", "bar", "pub"))),
            terms = listOf(
                "cafe", "café", "cafes", "cafés", "bar", "bars", "pub", "pubs", "pression",
                "bistrot", "bistro", "bistrots", "salon de the", "salon de thé", "tea room",
                "coffee", "coffee shop", "cafeteria", "cafétéria"
            )
        ),
        SynonymCategory(
            id = "tobacco_press",
            labelFr = "Tabac / presse",
            osmTags = listOf(OsmTag("shop", listOf("tobacco", "newsagent", "kiosk"))),
            terms = listOf(
                "tabac", "tabacs", "buraliste", "buralistes", "presse", "bar tabac", "newsagent",
                "tobacco", "kiosque", "kiosk", "journaux", "maison de la presse"
            )
        ),
        SynonymCategory(
            id = "hotel",
            labelFr = "Hôtel",
            osmTags = listOf(OsmTag("tourism", listOf("hotel", "guest_house", "motel", "hostel"))),
            terms = listOf(
                "hotel", "hôtel", "hotels", "hôtels", "auberge", "auberges", "motel", "motels",
                "hostel", "hostels", "auberge de jeunesse", "chambre d hote", "chambre d'hôte",
                "gite", "gîte", "gites", "bed and breakfast", "hebergement", "hébergement"
            )
        ),
        SynonymCategory(
            id = "camping",
            labelFr = "Camping",
            osmTags = listOf(OsmTag("tourism", listOf("camp_site", "caravan_site"))),
            terms = listOf(
                "camping", "campings", "camping car", "camping-car", "aire de camping car",
                "camp site", "campsite", "caravane"
            )
        ),
        SynonymCategory(
            id = "atm",
            labelFr = "Distributeur",
            osmTags = listOf(OsmTag("amenity", listOf("atm"))),
            terms = listOf(
                "distributeur", "distributeurs", "distributeur de billets", "atm", "dab", "cash",
                "cash machine", "cashpoint", "retrait", "retrait d argent", "billets"
            )
        ),
        SynonymCategory(
            id = "bank",
            labelFr = "Banque",
            osmTags = listOf(OsmTag("amenity", listOf("bank"))),
            terms = listOf("banque", "banques", "bank", "banks", "agence bancaire")
        ),
        SynonymCategory(
            id = "car_wash",
            labelFr = "Lavage auto",
            osmTags = listOf(OsmTag("amenity", listOf("car_wash"))),
            terms = listOf(
                "lavage", "lavage auto", "station de lavage", "car wash", "carwash",
                "laverie auto", "nettoyage auto"
            )
        ),
        SynonymCategory(
            id = "car_repair",
            labelFr = "Garage / dépanneur",
            osmTags = listOf(
                OsmTag("shop", listOf("car_repair", "tyres", "car_parts")),
                // towing is weakly tagged in OSM; this catches the common depanneur tags
                // (emergency=yes alone is too broad — every emergency POI — so it is not used).
                OsmTag("service:vehicle", listOf("repair", "tyres"))
            ),
            terms = listOf(
                "garage", "garages", "garagiste", "mecanicien", "mecano", "reparation auto",
                "reparation voiture", "depanneur", "depannage", "depannage auto", "remorquage",
                "car repair", "mechanic", "towing", "breakdown"
            )
        ),
        SynonymCategory(
            id = "postal",
            labelFr = "Bureau de poste",
            osmTags = listOf(OsmTag("amenity", listOf("post_office"))),
            terms = listOf("poste", "la poste", "post office", "bureau de poste", "bureaux de poste"),
            guards = listOf("poste de secours", "poste de police", "poste electrique")
        ),
        SynonymCategory(
            id = "education",
            labelFr = "École",
            osmTags = listOf(OsmTag("amenity", listOf("school", "college", "university"))),
            terms = listOf(
                "ecole", "école", "ecoles", "college", "collège", "colleges", "lycee", "lycée",
                "lycees", "school", "schools", "universite", "université", "universities",
                "university", "creche", "crèche", "maternelle", "institut"
            )
        ),
        SynonymCategory(
            id = "attraction",
            labelFr = "Musée / attraction",
            osmTags = listOf(
                OsmTag("tourism", listOf("museum", "attraction", "viewpoint", "monument")),
                OsmTag("historic")
            ),
            terms = listOf(
                "musee", "musée", "musees", "museum", "museums", "chateau", "château", "chateaux",
                "monument", "monuments", "attraction", "attractions", "tourisme",
                "tourist attraction", "point de vue", "viewpoint", "galerie", "patrimoine"
            )
        ),
        SynonymCategory(
            id = "sport",
            labelFr = "Sport",
            osmTags = listOf(
                OsmTag("leisure", listOf("sports_centre", "fitness_centre", "pitch", "stadium", "swimming_pool"))
            ),
            terms = listOf(
                "salle de sport", "salle de musculation", "musculation", "fitness", "gym", "gyms",
                "piscine", "piscines", "stade", "stades", "terrain", "terrain de sport", "sport",
                "sports", "complexe sportif", "swimming pool", "stadium"
            )
        ),
        SynonymCategory(
            id = "park_green",
            labelFr = "Parc / jardin",
            osmTags = listOf(OsmTag("leisure", listOf("park", "playground", "garden"))),
            terms = listOf(
                "parc", "parcs", "jardin", "jardins", "aire de jeux", "playground", "garden",
                "gardens", "espace vert", "espaces verts", "square"
            )
        ),
        SynonymCategory(
            id = "hardware",
            labelFr = "Bricolage",
            osmTags = listOf(OsmTag("shop", listOf("doityourself", "hardware", "paint"))),
            terms = listOf(
                "bricolage", "quincaillerie", "hardware", "hardware store", "droguerie",
                "magasin de bricolage", "diy", "do it yourself", "peinture", "outillage"
            )
        ),
        SynonymCategory(
            id = "laundry",
            labelFr = "Laverie",
            osmTags = listOf(OsmTag("shop", listOf("laundry", "dry_cleaning"))),
            terms = listOf(
                "laverie", "laverie automatique", "laundromat", "laundry", "pressing",
                "dry cleaning", "teinturerie", "blanchisserie"
            )
        ),
        SynonymCategory(
            id = "hairdresser",
            labelFr = "Coiffeur",
            osmTags = listOf(OsmTag("shop", listOf("hairdresser", "beauty"))),
            terms = listOf(
                "coiffeur", "coiffeurs", "coiffure", "hairdresser", "barbier", "barber",
                "salon de coiffure", "salon de beaute", "institut de beaute", "beaute", "onglerie"
            )
        ),
        SynonymCategory(
            id = "butcher",
            labelFr = "Boucherie",
            osmTags = listOf(OsmTag("shop", listOf("butcher", "seafood", "deli"))),
            terms = listOf(
                "boucherie", "boucher", "bouchers", "butcher", "charcuterie", "charcutier",
                "traiteur", "poissonnerie", "poissonnier", "seafood"
            )
        ),
        SynonymCategory(
            id = "florist",
            labelFr = "Fleuriste",
            osmTags = listOf(OsmTag("shop", listOf("florist", "garden_centre"))),
            terms = listOf(
                "fleuriste", "fleuristes", "fleurs", "florist", "flower shop", "jardinerie",
                "garden centre", "garden center"
            )
        ),
        SynonymCategory(
            id = "clothes",
            labelFr = "Magasin de vêtements",
            osmTags = listOf(OsmTag("shop", listOf("clothes", "shoes", "fashion", "department_store"))),
            terms = listOf(
                "vetement", "vêtement", "vetements", "vêtements", "magasin de vetements", "clothes",
                "clothing", "fashion", "pret a porter", "prêt-à-porter", "chaussures", "chaussure",
                "shoes", "shoe shop", "grand magasin", "department store"
            )
        ),
        SynonymCategory(
            id = "train_station",
            labelFr = "Gare",
            osmTags = listOf(OsmTag("railway", listOf("station", "halt"))),
            terms = listOf(
                "gare", "gares", "gare sncf", "gare ferroviaire", "train station",
                "railway station", "station de train", "train"
            )
        ),
        SynonymCategory(
            id = "airport",
            labelFr = "Aéroport",
            osmTags = listOf(OsmTag("aeroway", listOf("aerodrome"))),
            terms = listOf("aeroport", "aeroports", "airport", "aerodrome", "terminal")
        ),
        SynonymCategory(
            id = "bus_stop",
            labelFr = "Arrêt de bus",
            osmTags = listOf(
                OsmTag("highway", listOf("bus_stop")),
                OsmTag("amenity", listOf("bus_station"))
            ),
            terms = listOf(
                "arret de bus", "arret bus", "arrets de bus", "bus stop", "bus stops",
                "gare routiere", "bus station", "bus"
            )
        ),
        SynonymCategory(
            id = "police",
            labelFr = "Police",
            osmTags = listOf(OsmTag("amenity", listOf("police"))),
            terms = listOf(
                "police", "polices", "commissariat", "commissariats", "gendarmerie",
                "gendarmeries", "gendarmes"
            )
        ),
        SynonymCategory(
            id = "fire_station",
            labelFr = "Pompiers",
            osmTags = listOf(OsmTag("amenity", listOf("fire_station"))),
            terms = listOf(
                "pompier", "pompiers", "fire station", "firefighter", "caserne",
                "caserne de pompiers"
            )
        ),
        SynonymCategory(
            id = "town_hall",
            labelFr = "Mairie",
            osmTags = listOf(OsmTag("amenity", listOf("townhall"))),
            terms = listOf(
                "mairie", "mairies", "hotel de ville", "town hall", "city hall", "townhall"
            )
        ),
        SynonymCategory(
            id = "cinema",
            labelFr = "Cinéma",
            osmTags = listOf(OsmTag("amenity", listOf("cinema"))),
            terms = listOf(
                "cinema", "cinéma", "cinemas", "cinémas", "movie theater", "movie theatre"
            )
        ),
        SynonymCategory(
            id = "library",
            labelFr = "Bibliothèque",
            osmTags = listOf(OsmTag("amenity", listOf("library"))),
            terms = listOf(
                "bibliotheque", "bibliothèque", "bibliotheques", "library", "libraries",
                "mediatheque", "médiathèque"
            )
        ),
        SynonymCategory(
            id = "market",
            labelFr = "Marché",
            osmTags = listOf(OsmTag("amenity", listOf("marketplace"))),
            terms = listOf(
                "marche", "marché", "marches", "marchés", "market", "markets", "marketplace",
                "halles"
            )
        )
    )

    private class Indexed(
        val category: SynonymCategory,
        val variants: List<String>,
        val guards: List<String>
    )

    private val INDEX: List<Indexed> = ALL.map { category ->
        val variants = LinkedHashSet<String>()
        for (term in category.terms) {
            variants += variants(SearchText.normalize(term))
        }
        Indexed(
            category = category,
            variants = variants.toList(),
            guards = category.guards.map { SearchText.normalize(it) }.filter { it.isNotEmpty() }
        )
    }

    /**
     * Finds the category whose whole-word term occurs in [normalized] (already
     * [SearchText.normalize]d), preferring the longest matching term. A category is skipped when
     * one of its [SynonymCategory.guards] phrases occurs in the text. Returns the matched
     * normalized variant in [SynonymMatch.matchedTerm], or null when nothing matches.
     */
    fun matchLongest(normalized: String): SynonymMatch? {
        if (normalized.isBlank()) return null
        var best: SynonymMatch? = null
        var bestLength = 0
        for (indexed in INDEX) {
            if (indexed.guards.any { SearchText.containsSequence(normalized, it) }) continue
            for (variant in indexed.variants) {
                if (variant.length <= bestLength) continue
                if (SearchText.containsSequence(normalized, variant)) {
                    best = SynonymMatch(indexed.category, variant)
                    bestLength = variant.length
                }
            }
        }
        return best
    }

    /** Term plus its common French/English plural and gender forms (normalized). */
    private fun variants(keyword: String): List<String> {
        if (keyword.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        out += keyword
        out += "${keyword}s"
        if (keyword.length > 3 && keyword.endsWith("s")) out += keyword.dropLast(1)
        if (keyword.length > 4 && keyword.endsWith("es")) out += keyword.dropLast(2)
        if (keyword.endsWith("al")) out += keyword.dropLast(2) + "aux"
        if (keyword.endsWith("eau")) out += keyword.dropLast(3) + "eaux"
        return out.toList()
    }
}
