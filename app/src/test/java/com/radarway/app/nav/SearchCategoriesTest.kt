package com.radarway.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchCategoriesTest {

    private fun categoryId(query: String): String? = SearchCategories.match(query)?.id

    private fun category(query: String): PoiCategory =
        requireNotNull(SearchCategories.match(query)) { "no category for '$query'" }

    @Test
    fun matchesFrenchCategoryQueries() {
        assertEquals("convenience", categoryId("Epicerie"))
        assertEquals("convenience", categoryId("épicerie"))
        assertEquals("convenience", categoryId("proxy"))
        assertEquals("convenience", categoryId("proxi"))
        assertEquals("fuel", categoryId("Station services"))
        assertEquals("fuel", categoryId("station service"))
        assertEquals("fuel", categoryId("station essence"))
        assertEquals("fuel", categoryId("essence"))
        assertEquals("fuel", categoryId("carburant"))
        assertEquals("charging", categoryId("borne"))
        assertEquals("charging", categoryId("borne recharge"))
        assertEquals("charging", categoryId("recharge"))
        assertEquals("charging", categoryId("électrique"))
        assertEquals("toilets", categoryId("Toilettes"))
        assertEquals("toilets", categoryId("toilette"))
        assertEquals("bakery", categoryId("Boulangerie"))
        assertEquals("parking", categoryId("Parking"))
        assertEquals("parking", categoryId("stationnement"))
        assertEquals("pharmacy", categoryId("Pharmacie"))
        assertEquals("hospital", categoryId("hôpital"))
        assertEquals("hospital", categoryId("clinique"))
        assertEquals("doctors", categoryId("docteur"))
        assertEquals("doctors", categoryId("médecin"))
        assertEquals("veterinary", categoryId("vétérinaire"))
        assertEquals("restaurant", categoryId("restauration"))
        assertEquals("restaurant", categoryId("pizzeria"))
        assertEquals("restaurant", categoryId("kebab"))
        assertEquals("fast_food", categoryId("snack"))
        assertEquals("cafe_bar", categoryId("café"))
        assertEquals("tobacco_press", categoryId("Tabac"))
        assertEquals("postal", categoryId("La Poste"))
        assertEquals("education", categoryId("école"))
        assertEquals("attraction", categoryId("Musée"))
        assertEquals("sport", categoryId("piscine"))
        assertEquals("park_green", categoryId("jardin"))
        assertEquals("atm", categoryId("distributeur"))
        assertEquals("bank", categoryId("banque"))
        assertEquals("car_wash", categoryId("lavage"))
        assertEquals("hardware", categoryId("bricolage"))
        assertEquals("hardware", categoryId("quincaillerie"))
        assertEquals("laundry", categoryId("pressing"))
        assertEquals("laundry", categoryId("laverie"))
        assertEquals("hairdresser", categoryId("coiffeur"))
        assertEquals("butcher", categoryId("boucherie"))
        assertEquals("florist", categoryId("fleuriste"))
        assertEquals("clothes", categoryId("vêtements"))
        assertEquals("train_station", categoryId("gare"))
        assertEquals("bus_stop", categoryId("arrêt de bus"))
        assertEquals("police", categoryId("gendarmerie"))
        assertEquals("fire_station", categoryId("pompiers"))
        assertEquals("town_hall", categoryId("mairie"))
        assertEquals("cinema", categoryId("cinéma"))
        assertEquals("library", categoryId("bibliothèque"))
        assertEquals("market", categoryId("marché"))
        assertEquals("hotel", categoryId("Hôtel"))
        assertEquals("supermarket", categoryId("Supermarché"))
        // New table entries and fuel terms.
        assertEquals("fuel", categoryId("gazole"))
        assertEquals("fuel", categoryId("gasoil"))
        assertEquals("fuel", categoryId("diesel"))
        assertEquals("car_repair", categoryId("garage"))
        assertEquals("car_repair", categoryId("dépanneur"))
        assertEquals("camping", categoryId("camping"))
        assertEquals("airport", categoryId("aéroport"))
        // Guards cancel a match: "poste" is postal but "poste de secours" is not.
        assertEquals("postal", categoryId("poste"))
        assertNull(SearchCategories.match("poste de secours"))
    }

    @Test
    fun matchesEnglishCategoryQueries() {
        assertEquals("fuel", categoryId("gas station"))
        assertEquals("fuel", categoryId("gas"))
        assertEquals("fuel", categoryId("petrol"))
        assertEquals("charging", categoryId("charging station"))
        assertEquals("bakery", categoryId("bakery"))
        assertEquals("convenience", categoryId("convenience"))
        assertEquals("supermarket", categoryId("supermarket"))
        assertEquals("parking", categoryId("parking lot"))
        assertEquals("toilets", categoryId("public toilet"))
        assertEquals("toilets", categoryId("restroom"))
        assertEquals("pharmacy", categoryId("pharmacy"))
        assertEquals("restaurant", categoryId("restaurant"))
        assertEquals("cafe_bar", categoryId("bar"))
        assertEquals("fast_food", categoryId("fast food"))
        assertEquals("tobacco_press", categoryId("newsagent"))
        assertEquals("hospital", categoryId("hospital"))
        assertEquals("doctors", categoryId("dentist"))
        assertEquals("hotel", categoryId("motel"))
        assertEquals("atm", categoryId("cash"))
        assertEquals("bank", categoryId("bank"))
        assertEquals("car_wash", categoryId("car wash"))
        assertEquals("postal", categoryId("post office"))
        assertEquals("education", categoryId("school"))
        assertEquals("attraction", categoryId("museum"))
        assertEquals("sport", categoryId("gym"))
        assertEquals("park_green", categoryId("playground"))
        assertEquals("hardware", categoryId("hardware store"))
        assertEquals("laundry", categoryId("laundromat"))
        assertEquals("hairdresser", categoryId("hairdresser"))
        assertEquals("train_station", categoryId("train station"))
        assertEquals("bus_stop", categoryId("bus stop"))
        assertEquals("police", categoryId("police"))
        assertEquals("fire_station", categoryId("fire station"))
        assertEquals("town_hall", categoryId("town hall"))
        assertEquals("cinema", categoryId("movie theater"))
        assertEquals("library", categoryId("library"))
        assertEquals("market", categoryId("market"))
    }

    @Test
    fun accentsAndPluralsAreHandled() {
        assertEquals("bakery", categoryId("Boulangeries"))
        assertEquals("bakery", categoryId("Pâtisserie"))
        assertEquals("bakery", categoryId("pâtisserie"))
        assertEquals("convenience", categoryId("épiceries"))
        assertEquals("pharmacy", categoryId("pharmacies"))
        assertEquals("fuel", categoryId("station-services"))
        assertEquals("toilets", categoryId("wc"))
        assertEquals("toilets", categoryId("toilets"))
        assertEquals("hospital", categoryId("hôpitaux"))
        assertEquals("doctors", categoryId("médecins"))
        assertEquals("attraction", categoryId("châteaux"))
        assertEquals("hotel", categoryId("hôtels"))
        assertEquals("toilets", categoryId("Toilettes publiques"))
    }

    @Test
    fun longestKeywordWinsWhenSeveralMatch() {
        assertEquals("tobacco_press", categoryId("bar tabac"))
        assertEquals("fast_food", categoryId("fast food"))
        assertEquals("fast_food", categoryId("food court"))
        assertEquals("fast_food", categoryId("McDo"))
        assertEquals("fast_food", categoryId("burger king"))
        assertEquals("restaurant", categoryId("burger"))
        assertEquals("restaurant", categoryId("food"))
        assertEquals("fuel", categoryId("station services"))
        assertEquals("parking", categoryId("parc de stationnement"))
        assertEquals("park_green", categoryId("parc"))
        assertEquals("charging", categoryId("borne electrique"))
        assertEquals("town_hall", categoryId("hôtel de ville"))
        assertEquals("hotel", categoryId("hôtel"))
        assertEquals("bus_stop", categoryId("gare routière"))
        assertEquals("train_station", categoryId("gare"))
        assertEquals("car_wash", categoryId("laverie auto"))
        assertEquals("laundry", categoryId("laverie"))
        assertEquals("hardware", categoryId("magasin de bricolage"))
        assertEquals("convenience", categoryId("magasin"))
    }

    @Test
    fun queriesWithExtraWordsStillMatchTheirCategory() {
        assertEquals("bakery", categoryId("boulangerie Marie"))
        assertEquals("parking", categoryId("parking gare de Sens"))
        assertEquals("convenience", categoryId("proxy du village"))
        assertEquals("fuel", categoryId("station service A6"))
        assertEquals("toilets", categoryId("toilettes gare de Lyon"))
        assertEquals("pharmacy", categoryId("pharmacie du centre"))
        assertEquals("parking", categoryId("PARKING CENTRE VILLE"))
    }

    @Test
    fun brandQueriesAreLeftToFreeTextSearch() {
        // Known chains are matched through Overpass name/brand/operator filters, not widened to
        // "every supermarket/fuel station around".
        assertNull(SearchCategories.match("Carrefour"))
        assertNull(SearchCategories.match("Leclerc"))
        assertNull(SearchCategories.match("E.Leclerc"))
        assertNull(SearchCategories.match("TotalEnergies"))
        assertNull(SearchCategories.match("Total Energies"))
        assertNull(SearchCategories.match("8 à 8"))
        assertNull(SearchCategories.match("Intermarché"))
        assertNull(SearchCategories.match("Lidl"))
    }

    @Test
    fun unknownOrPartialQueriesReturnNull() {
        assertNull(SearchCategories.match(""))
        assertNull(SearchCategories.match("   "))
        assertNull(SearchCategories.match("xyz"))
        assertNull(SearchCategories.match("Sens"))
        assertNull(SearchCategories.match("boul"))
        assertNull(SearchCategories.match("14 rue du moulin"))
    }

    @Test
    fun filtersAreExpectedOverpassFragments() {
        val byId = SearchCategories.ALL.associateBy { it.id }
        assertEquals("""["amenity"="fuel"]""", SearchCategories.categoryFilter(byId.getValue("fuel")))
        assertEquals("""["amenity"="charging_station"]""", SearchCategories.categoryFilter(byId.getValue("charging")))
        assertEquals("""["amenity"="parking"]""", SearchCategories.categoryFilter(byId.getValue("parking")))
        assertEquals("""["amenity"="toilets"]""", SearchCategories.categoryFilter(byId.getValue("toilets")))
        assertEquals("""["shop"~"^(bakery|pastry)$"]""", SearchCategories.categoryFilter(byId.getValue("bakery")))
        assertEquals("""["shop"="supermarket"]""", SearchCategories.categoryFilter(byId.getValue("supermarket")))
        assertEquals("""["shop"~"^(convenience|grocery|general)$"]""", SearchCategories.categoryFilter(byId.getValue("convenience")))
        assertEquals("""["amenity"="pharmacy"]""", SearchCategories.categoryFilter(byId.getValue("pharmacy")))
        assertEquals("""["amenity"~"^(hospital|clinic)$"]""", SearchCategories.categoryFilter(byId.getValue("hospital")))
        assertEquals("""["amenity"~"^(doctors|dentist)$"]""", SearchCategories.categoryFilter(byId.getValue("doctors")))
        assertEquals("""["amenity"="veterinary"]""", SearchCategories.categoryFilter(byId.getValue("veterinary")))
        assertEquals("""["amenity"="restaurant"]""", SearchCategories.categoryFilter(byId.getValue("restaurant")))
        assertEquals("""["amenity"="fast_food"]""", SearchCategories.categoryFilter(byId.getValue("fast_food")))
        assertEquals("""["amenity"~"^(cafe|bar|pub)$"]""", SearchCategories.categoryFilter(byId.getValue("cafe_bar")))
        assertEquals("""["shop"~"^(tobacco|newsagent|kiosk)$"]""", SearchCategories.categoryFilter(byId.getValue("tobacco_press")))
        assertEquals("""["tourism"~"^(hotel|guest_house|motel|hostel)$"]""", SearchCategories.categoryFilter(byId.getValue("hotel")))
        assertEquals("""["amenity"="atm"]""", SearchCategories.categoryFilter(byId.getValue("atm")))
        assertEquals("""["amenity"="bank"]""", SearchCategories.categoryFilter(byId.getValue("bank")))
        assertEquals("""["amenity"="car_wash"]""", SearchCategories.categoryFilter(byId.getValue("car_wash")))
        assertEquals("""["amenity"="post_office"]""", SearchCategories.categoryFilter(byId.getValue("postal")))
        assertEquals("""["amenity"~"^(school|college|university)$"]""", SearchCategories.categoryFilter(byId.getValue("education")))
        assertEquals("""["tourism"~"^(museum|attraction|viewpoint|monument)$"]""", SearchCategories.categoryFilter(byId.getValue("attraction")))
        assertEquals(listOf("""["historic"]"""), byId.getValue("attraction").extraOverpassFilters)
        assertEquals("""["leisure"~"^(sports_centre|fitness_centre|pitch|stadium|swimming_pool)$"]""", SearchCategories.categoryFilter(byId.getValue("sport")))
        assertEquals("""["leisure"~"^(park|playground|garden)$"]""", SearchCategories.categoryFilter(byId.getValue("park_green")))
        assertEquals("""["shop"~"^(doityourself|hardware|paint)$"]""", SearchCategories.categoryFilter(byId.getValue("hardware")))
        assertEquals("""["shop"~"^(laundry|dry_cleaning)$"]""", SearchCategories.categoryFilter(byId.getValue("laundry")))
        assertEquals("""["shop"~"^(hairdresser|beauty)$"]""", SearchCategories.categoryFilter(byId.getValue("hairdresser")))
        assertEquals("""["shop"~"^(butcher|seafood|deli)$"]""", SearchCategories.categoryFilter(byId.getValue("butcher")))
        assertEquals("""["shop"~"^(florist|garden_centre)$"]""", SearchCategories.categoryFilter(byId.getValue("florist")))
        assertEquals("""["shop"~"^(clothes|shoes|fashion|department_store)$"]""", SearchCategories.categoryFilter(byId.getValue("clothes")))
        assertEquals("""["railway"~"^(station|halt)$"]""", SearchCategories.categoryFilter(byId.getValue("train_station")))
        assertEquals("""["highway"="bus_stop"]""", SearchCategories.categoryFilter(byId.getValue("bus_stop")))
        assertEquals("""["amenity"="police"]""", SearchCategories.categoryFilter(byId.getValue("police")))
        assertEquals("""["amenity"="fire_station"]""", SearchCategories.categoryFilter(byId.getValue("fire_station")))
        assertEquals("""["amenity"="townhall"]""", SearchCategories.categoryFilter(byId.getValue("town_hall")))
        assertEquals("""["amenity"="cinema"]""", SearchCategories.categoryFilter(byId.getValue("cinema")))
        assertEquals("""["amenity"="library"]""", SearchCategories.categoryFilter(byId.getValue("library")))
        assertEquals("""["amenity"="marketplace"]""", SearchCategories.categoryFilter(byId.getValue("market")))
        // New categories.
        assertEquals("""["tourism"~"^(camp_site|caravan_site)$"]""", SearchCategories.categoryFilter(byId.getValue("camping")))
        assertEquals("""["shop"~"^(car_repair|tyres|car_parts)$"]""", SearchCategories.categoryFilter(byId.getValue("car_repair")))
        assertEquals(
            listOf("""["service:vehicle"~"^(repair|tyres)$"]"""),
            byId.getValue("car_repair").extraOverpassFilters
        )
        assertEquals("""["aeroway"="aerodrome"]""", SearchCategories.categoryFilter(byId.getValue("airport")))
        // Fuel stays amenity=fuel only: supermarket shop nodes must not show up as "station service".
        assertEquals(emptyList<String>(), byId.getValue("fuel").extraOverpassFilters)
    }

    @Test
    fun photonTagsMatchEachCategory() {
        val byId = SearchCategories.ALL.associateBy { it.id }
        assertEquals("amenity:fuel", SearchCategories.photonTag(byId.getValue("fuel")))
        assertEquals("amenity:charging_station", SearchCategories.photonTag(byId.getValue("charging")))
        assertEquals("amenity:parking", SearchCategories.photonTag(byId.getValue("parking")))
        assertEquals("amenity:toilets", SearchCategories.photonTag(byId.getValue("toilets")))
        assertEquals("shop:bakery", SearchCategories.photonTag(byId.getValue("bakery")))
        assertEquals("shop:supermarket", SearchCategories.photonTag(byId.getValue("supermarket")))
        assertEquals("shop:convenience", SearchCategories.photonTag(byId.getValue("convenience")))
        assertEquals("amenity:pharmacy", SearchCategories.photonTag(byId.getValue("pharmacy")))
        assertEquals("amenity:restaurant", SearchCategories.photonTag(byId.getValue("restaurant")))
        assertEquals("amenity:fast_food", SearchCategories.photonTag(byId.getValue("fast_food")))
        assertEquals("amenity:cafe", SearchCategories.photonTag(byId.getValue("cafe_bar")))
        assertEquals("tourism:hotel", SearchCategories.photonTag(byId.getValue("hotel")))
        // New categories have no Photon osm_tag yet; old categories keep their key:value.
        for (category in SearchCategories.ALL) {
            if (category.id in setOf("camping", "car_repair", "airport")) {
                assertEquals(category.id, "", category.photonTag)
            } else {
                assertTrue(category.id, category.photonTag.matches(Regex("[a-z_]+:[a-z_]+")))
            }
        }
    }

    @Test
    fun allCategoriesAreWellFormed() {
        assertEquals(41, SearchCategories.ALL.size)
        assertEquals(41, SearchCategories.ALL.map { it.id }.toSet().size)
        assertEquals(FrenchSynonyms.ALL.map { it.id }, SearchCategories.ALL.map { it.id })
        for (category in SearchCategories.ALL) {
            assertTrue(category.id.isNotBlank())
            assertTrue(category.label.isNotBlank())
            assertTrue(category.keywords.isNotEmpty())
            val filter = SearchCategories.categoryFilter(category)
            assertEquals(category.overpassFilter, filter)
            assertTrue(filter, filter.startsWith("[\"") && filter.endsWith("]"))
            for (extra in category.extraOverpassFilters) {
                assertTrue(extra, extra.startsWith("[\"") && extra.endsWith("]"))
            }
        }
        val allKeywords = SearchCategories.ALL.flatMap { it.keywords }
        assertTrue(allKeywords.any { it.contains("é") } || allKeywords.any { it.contains("è") })
        // Pure category vs query with extra words.
        assertTrue(SearchCategories.isPureCategoryQuery("boulangerie"))
        assertTrue(SearchCategories.isPureCategoryQuery("Station services"))
        assertTrue(SearchCategories.isPureCategoryQuery("gas"))
        assertTrue(SearchCategories.isPureCategoryQuery("borne de recharge"))
        assertFalse(SearchCategories.isPureCategoryQuery("boulangerie Marie"))
        assertFalse(SearchCategories.isPureCategoryQuery("parking gare de Sens"))
        assertFalse(SearchCategories.isPureCategoryQuery("Sens"))
    }
}
