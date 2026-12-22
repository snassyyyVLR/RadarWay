package com.radarway.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [IntentRouter], [FrenchSynonyms] and [OsmTag]. */
class IntentRouterTest {

    private fun categoryIntent(query: String): SearchIntent.Category {
        val intent = IntentRouter.route(query)
        assertTrue("expected Category for '$query' but was $intent", intent is SearchIntent.Category)
        return intent as SearchIntent.Category
    }

    @Test
    fun requiredTermsRouteToTheirCategory() {
        val required = mapOf(
            "station service" to "fuel",
            "essence" to "fuel",
            "carburant" to "fuel",
            "gazole" to "fuel",
            "diesel" to "fuel",
            "recharge" to "charging",
            "borne" to "charging",
            "électrique" to "charging",
            "pharmacie" to "pharmacy",
            "parking" to "parking",
            "supermarché" to "supermarket",
            "boulangerie" to "bakery",
            "restaurant" to "restaurant",
            "hôpital" to "hospital",
            "médecin" to "doctors",
            "garage" to "car_repair",
            "dépanneur" to "car_repair",
            "laverie" to "laundry",
            "banque" to "bank",
            "tabac" to "tobacco_press",
            "poste" to "postal",
            "gare" to "train_station",
            "aéroport" to "airport",
            "hôtel" to "hotel",
            "camping" to "camping"
        )
        for ((term, id) in required) {
            val intent = categoryIntent(term)
            assertEquals(term, listOf(id), intent.categoryIds)
            assertTrue(term, intent.pure)
            assertNull(term, intent.nameFilter)
            assertNull(term, intent.locationHint)
        }
    }

    @Test
    fun proximityFillerIsStrippedAndLeavesAPureCategory() {
        val intent = categoryIntent("station service à proximité")
        assertEquals(listOf("fuel"), intent.categoryIds)
        assertNull(intent.nameFilter)
        assertNull(intent.locationHint)
        assertTrue(intent.pure)
    }

    @Test
    fun residualTokensBecomeTheNameFilter() {
        val bakery = categoryIntent("boulangerie Marie")
        assertEquals(listOf("bakery"), bakery.categoryIds)
        assertEquals("marie", bakery.nameFilter)
        assertTrue(!bakery.pure)

        val fuel = categoryIntent("station service A6")
        assertEquals(listOf("fuel"), fuel.categoryIds)
        assertEquals("a6", fuel.nameFilter)

        val pharmacy = categoryIntent("pharmacie du centre")
        assertEquals(listOf("pharmacy"), pharmacy.categoryIds)
        assertEquals("centre", pharmacy.nameFilter)
    }

    @Test
    fun nearPlaceBecomesLocationHint() {
        val intent = categoryIntent("pharmacie près de Sens")
        assertEquals(listOf("pharmacy"), intent.categoryIds)
        assertNull(intent.nameFilter)
        assertEquals("sens", intent.locationHint)
        assertTrue(intent.pure)
    }

    @Test
    fun brandOnlyQueriesStayNamed() {
        assertEquals(SearchIntent.Named("Carrefour"), IntentRouter.route("Carrefour"))
        assertEquals(SearchIntent.Named("TotalEnergies"), IntentRouter.route("TotalEnergies"))
        assertEquals(SearchIntent.Named("Leclerc"), IntentRouter.route("Leclerc"))
        assertEquals(SearchIntent.Named("Total Energies"), IntentRouter.route("Total Energies"))
    }

    @Test
    fun guardsCancelTheCategoryMatch() {
        assertEquals(SearchIntent.Named("poste de secours"), IntentRouter.route("poste de secours"))
    }

    @Test
    fun longerTermsWinOverTheirSubstrings() {
        val tobacco = categoryIntent("bar tabac")
        assertEquals(listOf("tobacco_press"), tobacco.categoryIds)
        assertTrue(tobacco.pure)

        val townHall = categoryIntent("hôtel de ville")
        assertEquals(listOf("town_hall"), townHall.categoryIds)
        assertTrue(townHall.pure)

        val carWash = categoryIntent("laverie auto")
        assertEquals(listOf("car_wash"), carWash.categoryIds)
        assertTrue(carWash.pure)

        val busStop = categoryIntent("gare routière")
        assertEquals(listOf("bus_stop"), busStop.categoryIds)
        assertTrue(busStop.pure)
    }

    @Test
    fun unknownQueriesAreNamedAndTooShortQueriesAreRejected() {
        assertEquals(SearchIntent.Named("xyz"), IntentRouter.route("xyz"))
        assertEquals(SearchIntent.Named("14 rue du moulin"), IntentRouter.route("14 rue du moulin"))
        assertEquals(SearchIntent.TooShort, IntentRouter.route("a"))
        assertEquals(SearchIntent.TooShort, IntentRouter.route(""))
        assertEquals(SearchIntent.TooShort, IntentRouter.route("   "))
    }

    @Test
    fun osmTagExpressionsMatchTheDocFormat() {
        assertEquals("nwr/amenity=fuel", OsmTag("amenity", listOf("fuel")).osmiumExpr())
        assertEquals("nwr/shop=bakery,pastry", OsmTag("shop", listOf("bakery", "pastry")).osmiumExpr())
        assertEquals("nwr/historic", OsmTag("historic").osmiumExpr())
        assertEquals("""["amenity"="fuel"]""", OsmTag("amenity", listOf("fuel")).overpassFilter())
        assertEquals("""["historic"]""", OsmTag("historic").overpassFilter())
        assertEquals(
            """["shop"~"^(bakery|pastry)$"]""",
            OsmTag("shop", listOf("bakery", "pastry")).overpassFilter()
        )
    }

    @Test
    fun frenchSynonymsMatchLongestReturnsTheMatchedVariant() {
        val hit = FrenchSynonyms.matchLongest(SearchText.normalize("Station services"))
        assertEquals("fuel", hit?.category?.id)
        assertEquals("station services", hit?.matchedTerm)
        assertNull(FrenchSynonyms.matchLongest(""))
    }
}
