package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceRankingTest {

    // Sens (89100) is at ~48.1972, 3.2833. The "near" point below is ~20 km south of it.
    private val sens = Place("Sens", "89100 Sens", 48.1972, 3.2833, PlaceKind.CITY, 0.63)
    private val near20kmSouth = LatLon(48.0173, 3.2833)

    private fun place(
        name: String,
        lat: Double = 48.02,
        lon: Double = 3.28,
        kind: PlaceKind = PlaceKind.OTHER,
        displayName: String = "89140 Sergines"
    ) = Place(name, displayName, lat, lon, kind)

    @Test
    fun sensScenario_cityBeatsNamedPoiAndStreet() {
        val bakery = place("Sens Boulangerie", lat = 48.0173, lon = 3.2833, kind = PlaceKind.POI)
        val street = place("Rue de Sens", lat = 48.0173, lon = 3.2833, kind = PlaceKind.STREET)
        val address = place("14 Rue de Sens", lat = 48.0173, lon = 3.2833, kind = PlaceKind.ADDRESS)

        val cityScore = PlaceRanking.score("Sens", near20kmSouth, sens)
        val bakeryScore = PlaceRanking.score("Sens", near20kmSouth, bakery)
        val streetScore = PlaceRanking.score("Sens", near20kmSouth, street)

        // Approx 20 km away: 1000 (exact) + 320 (city) - ~20 (distance) ≈ 1300.
        assertEquals(1300.0, cityScore, 2.0)
        assertEquals(600.0 + 80.0, bakeryScore, 1e-6)
        assertEquals(350.0 + 60.0, streetScore, 1e-6)
        assertTrue(cityScore > bakeryScore)

        val ranked = PlaceRanking.rank("Sens", near20kmSouth, listOf(address, street, bakery, sens))
        assertEquals("Sens", ranked.first().name)
        assertEquals(PlaceKind.CITY, ranked.first().kind)
    }

    @Test
    fun accentInsensitive_exactAccentedNameGetsExactBonus() {
        val evry = Place("Évry", "89140 Évry", 48.264, 3.260, PlaceKind.VILLAGE)
        assertEquals("evry", PlaceRanking.normalize("  ÉVRY  "))
        assertEquals(1000.0 + 230.0, PlaceRanking.score("evry", null, evry), 1e-9)

        val other = Place("Évry Village", "89140 Évry", 48.264, 3.260, PlaceKind.POI)
        val ranked = PlaceRanking.rank("evry", null, listOf(other, evry))
        assertEquals("Évry", ranked.first().name)
    }

    @Test
    fun exactCityBeatsPoiAtSameDistance() {
        val city = place("Sens", lat = 48.02, lon = 3.28, kind = PlaceKind.CITY)
        val café = place("Sens Café", lat = 48.02, lon = 3.28, kind = PlaceKind.POI)
        val street = place("Rue de Sens", lat = 48.02, lon = 3.28, kind = PlaceKind.STREET)
        val near = LatLon(48.02, 3.28)

        val ranked = PlaceRanking.rank("Sens", near, listOf(café, street, city))
        assertEquals(listOf("Sens", "Sens Café", "Rue de Sens"), ranked.map { it.name })
    }

    @Test
    fun distanceBreaksTiesBetweenIdenticallyNamedKinds() {
        val near = LatLon(48.0, 3.0)
        val far = place("Boulangerie Marie", lat = 48.03, lon = 3.0, kind = PlaceKind.POI)
        val close = place("Boulangerie Marie", lat = 48.01, lon = 3.0, kind = PlaceKind.POI)

        val ranked = PlaceRanking.rank("boulangerie marie", near, listOf(far, close))
        assertEquals(2, ranked.size)
        assertEquals(48.01, ranked[0].lat, 1e-9)
        assertEquals(48.03, ranked[1].lat, 1e-9)
    }

    @Test
    fun queryStartingWithShorterNameGetsPrefixBonusOnlyForThreePlusChars() {
        val short = place("Sens", kind = PlaceKind.VILLAGE)
        // "Sens-sur-Yonne" starts with the 4-char name "Sens": prefix bonus.
        assertEquals(600.0 + 230.0, PlaceRanking.score("Sens-sur-Yonne", null, short), 1e-9)
        // A 2-char query starting with a 1-char name does not earn the prefix bonus.
        val tiny = place("S", kind = PlaceKind.OTHER)
        assertTrue(PlaceRanking.score("Sa", null, tiny) < 600.0)
    }

    @Test
    fun allTokensMatchGetsTokenBonus() {
        val p = place("Boulangerie du Sens", kind = PlaceKind.POI)
        // "boulangerie sens" is a bakery-category query, so the POI also earns the category bonus.
        assertEquals(200.0 + 80.0 + 400.0, PlaceRanking.score("boulangerie sens", null, p), 1e-9)
    }

    @Test
    fun categoryQueryRanksMatchingPoiAboveStreetsAndAddressesWithoutLiteralMatch() {
        val near = LatLon(48.63, 2.44)
        val station = place(
            "TotalEnergies",
            lat = 48.64,
            lon = 2.44,
            kind = PlaceKind.POI,
            displayName = "TotalEnergies, Fuel station"
        )
        val street = place("Rue du Gas", lat = 48.6301, lon = 2.4401, kind = PlaceKind.STREET)
        val address = place("12 Rue du Gas", lat = 48.6302, lon = 2.4402, kind = PlaceKind.ADDRESS)

        val ranked = PlaceRanking.rank("gas", near, listOf(address, street, station))
        assertEquals("TotalEnergies", ranked.first().name)
        assertEquals(
            80.0 + 400.0 - Geo.distanceMeters(near, station.latLon) / 1000.0,
            PlaceRanking.score("gas", near, station),
            1e-6
        )
    }

    @Test
    fun categoryQueryStillRanksLiteralNameMatchesFirst() {
        val near = LatLon(48.63, 2.44)
        val station = place(
            "TotalEnergies",
            lat = 48.640,
            lon = 2.44,
            kind = PlaceKind.POI,
            displayName = "TotalEnergies, Fuel station"
        )
        val named = place("Gas", lat = 48.65, lon = 2.44, kind = PlaceKind.POI, displayName = "Gas, Fuel station")
        val prefixed = place("Gas Station", lat = 48.66, lon = 2.44, kind = PlaceKind.POI)

        assertTrue(PlaceRanking.score("gas", near, named) > PlaceRanking.score("gas", near, station))
        assertTrue(PlaceRanking.score("gas", near, prefixed) > PlaceRanking.score("gas", near, station))
        assertEquals("Gas", PlaceRanking.rank("gas", near, listOf(station, prefixed, named)).first().name)
    }

    @Test
    fun nonCategoryQueryPoisDoNotGetCategoryBonus() {
        val p = place("Le Petit Marché", kind = PlaceKind.POI)
        assertEquals(350.0 + 80.0, PlaceRanking.score("petit", null, p), 1e-9)
    }

    @Test
    fun dedupe_sameNameWithin120mKeepsHigherScoredKind() {
        val near = LatLon(48.1972, 3.2833)
        val city = place("Sens", lat = 48.1975, lon = 3.2833, kind = PlaceKind.CITY) // ~33 m away
        val poi = place("Sens", lat = 48.1972, lon = 3.2833, kind = PlaceKind.POI)

        val ranked = PlaceRanking.rank("Sens", near, listOf(poi, city))
        assertEquals(1, ranked.size)
        assertEquals(PlaceKind.CITY, ranked[0].kind)
    }

    @Test
    fun dedupe_poisWithin200mCollapseButFarPoisStay() {
        val near = LatLon(48.0, 3.0)
        val p1 = place("Boulangerie Marie", lat = 48.0, lon = 3.0, kind = PlaceKind.POI)
        val p2 = place("Boulangerie Marie", lat = 48.0004, lon = 3.0, kind = PlaceKind.POI) // ~44 m
        val p3 = place("Boulangerie Marie", lat = 48.004, lon = 3.0, kind = PlaceKind.POI) // ~445 m

        val ranked = PlaceRanking.rank("boulangerie marie", near, listOf(p3, p1, p2))
        assertEquals(2, ranked.size)
        assertEquals(48.0, ranked[0].lat, 1e-9)
        assertEquals(48.004, ranked[1].lat, 1e-9)
    }

    @Test
    fun limitIsRespectedAndEmptyInputSafe() {
        val places = (0 until 20).map { place("Place $it", lat = 48.0 + it * 0.01, kind = PlaceKind.POI) }
        assertEquals(5, PlaceRanking.rank("place", LatLon(48.0, 3.0), places, limit = 5).size)
        assertTrue(PlaceRanking.rank("place", null, emptyList()).isEmpty())
        assertTrue(PlaceRanking.rank("place", null, places, limit = 0).isEmpty())
    }

    @Test
    fun distancePenaltyIsCappedAt100Km() {
        val farCity = place("Sens", lat = 48.1972 + 3.0, lon = 3.2833, kind = PlaceKind.CITY) // > 300 km
        assertEquals(1000.0 + 320.0 - 100.0, PlaceRanking.score("Sens", sens.latLon, farCity), 1e-9)
    }
}
