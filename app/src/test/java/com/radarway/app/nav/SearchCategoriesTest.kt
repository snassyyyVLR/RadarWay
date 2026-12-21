package com.radarway.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchCategoriesTest {

    private fun categoryId(query: String): String? = SearchCategories.match(query)?.id

    @Test
    fun matchesFrenchCategoryQueries() {
        assertEquals("convenience", categoryId("Epicerie"))
        assertEquals("convenience", categoryId("épicerie"))
        assertEquals("convenience", categoryId("proxy"))
        assertEquals("convenience", categoryId("proxi"))
        assertEquals("fuel", categoryId("Station services"))
        assertEquals("fuel", categoryId("station service"))
        assertEquals("fuel", categoryId("station essence"))
        assertEquals("toilets", categoryId("Toilettes"))
        assertEquals("bakery", categoryId("Boulangerie"))
        assertEquals("parking", categoryId("Parking"))
        assertEquals("pharmacy", categoryId("Pharmacie"))
        assertEquals("hospital", categoryId("hôpital"))
        assertEquals("restaurant", categoryId("pizzeria"))
        assertEquals("restaurant", categoryId("kebab"))
        assertEquals("cafe_bar", categoryId("café"))
        assertEquals("tobacco_press", categoryId("Tabac"))
        assertEquals("postal", categoryId("La Poste"))
        assertEquals("education", categoryId("école"))
        assertEquals("attraction", categoryId("Musée"))
        assertEquals("sport", categoryId("piscine"))
        assertEquals("park_green", categoryId("jardin"))
        assertEquals("charging", categoryId("borne recharge"))
        assertEquals("atm", categoryId("distributeur"))
        assertEquals("car_wash", categoryId("lavage"))
        assertEquals("hotel", categoryId("Hôtel"))
        assertEquals("supermarket", categoryId("Supermarché"))
    }

    @Test
    fun matchesEnglishCategoryQueries() {
        assertEquals("fuel", categoryId("gas station"))
        assertEquals("fuel", categoryId("petrol"))
        assertEquals("bakery", categoryId("bakery"))
        assertEquals("convenience", categoryId("convenience"))
        assertEquals("supermarket", categoryId("supermarket"))
        assertEquals("parking", categoryId("parking lot"))
        assertEquals("toilets", categoryId("public toilet"))
        assertEquals("pharmacy", categoryId("pharmacy"))
        assertEquals("restaurant", categoryId("restaurant"))
        assertEquals("cafe_bar", categoryId("bar"))
        assertEquals("fast_food", categoryId("fast food"))
        assertEquals("tobacco_press", categoryId("newsagent"))
        assertEquals("hospital", categoryId("hospital"))
        assertEquals("charging", categoryId("charging station"))
        assertEquals("hotel", categoryId("motel"))
        assertEquals("atm", categoryId("cash"))
        assertEquals("car_wash", categoryId("car wash"))
        assertEquals("postal", categoryId("post office"))
        assertEquals("education", categoryId("school"))
        assertEquals("attraction", categoryId("museum"))
        assertEquals("sport", categoryId("gym"))
        assertEquals("park_green", categoryId("playground"))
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
    }

    @Test
    fun longestKeywordWinsWhenSeveralMatch() {
        assertEquals("tobacco_press", categoryId("bar tabac"))
        assertEquals("fast_food", categoryId("fast food"))
        assertEquals("fast_food", categoryId("McDo"))
        assertEquals("fast_food", categoryId("burger king"))
        assertEquals("restaurant", categoryId("burger"))
        assertEquals("fuel", categoryId("station services"))
        assertEquals("parking", categoryId("parc de stationnement"))
        assertEquals("charging", categoryId("borne electrique"))
    }

    @Test
    fun queriesWithExtraWordsStillMatchTheirCategory() {
        assertEquals("bakery", categoryId("boulangerie Marie"))
        assertEquals("parking", categoryId("parking gare de Sens"))
        assertEquals("convenience", categoryId("proxy du village"))
        assertEquals("fuel", categoryId("station service A6"))
    }

    @Test
    fun unknownOrPartialQueriesReturnNull() {
        assertNull(SearchCategories.match(""))
        assertNull(SearchCategories.match("   "))
        assertNull(SearchCategories.match("xyz"))
        assertNull(SearchCategories.match("Sens"))
        assertNull(SearchCategories.match("boul"))
        assertNull(SearchCategories.match("14 rue de la gare"))
    }

    @Test
    fun filtersAreExpectedOverpassFragments() {
        val byId = SearchCategories.ALL.associateBy { it.id }
        assertEquals("""["amenity"~"^(fuel|charging_station)$"]""", SearchCategories.categoryFilter(byId.getValue("fuel")))
        assertEquals("""["shop"~"^(bakery|pastry)$"]""", SearchCategories.categoryFilter(byId.getValue("bakery")))
        assertEquals("""["shop"~"^(convenience|general)$"]""", SearchCategories.categoryFilter(byId.getValue("convenience")))
        assertEquals("""["shop"="supermarket"]""", SearchCategories.categoryFilter(byId.getValue("supermarket")))
        assertEquals("""["amenity"="parking"]""", SearchCategories.categoryFilter(byId.getValue("parking")))
        assertEquals("""["amenity"="toilets"]""", SearchCategories.categoryFilter(byId.getValue("toilets")))
        assertEquals("""["amenity"="pharmacy"]""", SearchCategories.categoryFilter(byId.getValue("pharmacy")))
        assertEquals("""["amenity"="restaurant"]""", SearchCategories.categoryFilter(byId.getValue("restaurant")))
        assertEquals("""["amenity"~"^(cafe|bar|pub)$"]""", SearchCategories.categoryFilter(byId.getValue("cafe_bar")))
        assertEquals("""["amenity"="fast_food"]""", SearchCategories.categoryFilter(byId.getValue("fast_food")))
        assertEquals("""["shop"~"^(tobacco|newsagent)$"]""", SearchCategories.categoryFilter(byId.getValue("tobacco_press")))
        assertEquals("""["amenity"="hospital"]""", SearchCategories.categoryFilter(byId.getValue("hospital")))
        assertEquals("""["amenity"="charging_station"]""", SearchCategories.categoryFilter(byId.getValue("charging")))
        assertEquals("""["tourism"~"^(hotel|guest_house|motel|hostel)$"]""", SearchCategories.categoryFilter(byId.getValue("hotel")))
        assertEquals("""["amenity"="atm"]""", SearchCategories.categoryFilter(byId.getValue("atm")))
        assertEquals("""["amenity"="car_wash"]""", SearchCategories.categoryFilter(byId.getValue("car_wash")))
        assertEquals("""["amenity"="post_office"]""", SearchCategories.categoryFilter(byId.getValue("postal")))
        assertEquals("""["amenity"~"^(school|college|university)$"]""", SearchCategories.categoryFilter(byId.getValue("education")))
        assertEquals("""["tourism"~"^(museum|attraction|viewpoint|monument)$"]""", SearchCategories.categoryFilter(byId.getValue("attraction")))
        assertEquals("""["leisure"~"^(sports_centre|fitness_centre|pitch|stadium|swimming_pool)$"]""", SearchCategories.categoryFilter(byId.getValue("sport")))
        assertEquals("""["leisure"~"^(park|playground|garden)$"]""", SearchCategories.categoryFilter(byId.getValue("park_green")))
    }

    @Test
    fun allCategoriesAreWellFormed() {
        assertEquals(21, SearchCategories.ALL.size)
        assertEquals(21, SearchCategories.ALL.map { it.id }.toSet().size)
        for (category in SearchCategories.ALL) {
            assertTrue(category.id.isNotBlank())
            assertTrue(category.label.isNotBlank())
            assertTrue(category.keywords.isNotEmpty())
            val filter = SearchCategories.categoryFilter(category)
            assertEquals(category.overpassFilter, filter)
            assertTrue(filter, filter.startsWith("[\"") && filter.endsWith("]"))
        }
        val allKeywords = SearchCategories.ALL.flatMap { it.keywords }
        assertTrue(allKeywords.any { it.contains("é") } || allKeywords.any { it.contains("è") })
        // Pure category vs query with extra words.
        assertTrue(SearchCategories.isPureCategoryQuery("boulangerie"))
        assertTrue(SearchCategories.isPureCategoryQuery("Station services"))
        assertFalse(SearchCategories.isPureCategoryQuery("boulangerie Marie"))
    }
}
