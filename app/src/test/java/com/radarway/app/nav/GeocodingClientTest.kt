package com.radarway.app.nav

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [GeocodingClient]; the `get` lambda is always injected. */
class GeocodingClientTest {

    private val fixture = """
        [
          {
            "place_id": 1001,
            "display_name": "Paris, Île-de-France, France",
            "lat": "48.8566",
            "lon": "2.3522",
            "name": "Paris",
            "type": "city"
          },
          {
            "place_id": 1002,
            "display_name": "Lyon, Auvergne-Rhône-Alpes, France",
            "lat": "45.7640",
            "lon": "4.8357",
            "name": "",
            "type": "city"
          }
        ]
    """.trimIndent()

    // ---------------------------------------------------------------------------------------
    // buildUrl
    // ---------------------------------------------------------------------------------------

    @Test
    fun buildUrl_encodesSpacesAndSpecialCharacters_containsJsonV2Parameters() {
        val url = GeocodingClient().buildUrl("Tour Eiffel, Paris & Café", 6)

        assertTrue(url.contains("format=jsonv2"))
        assertTrue(url.contains("addressdetails=1"))
        assertTrue(url.contains("namedetails=1"))
        assertTrue(url.contains("limit=6"))
        assertTrue(url.contains("accept-language=fr"))
        assertEquals(
            "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&namedetails=1&limit=6" +
                "&accept-language=fr&q=Tour+Eiffel%2C+Paris+%26+Caf%C3%A9",
            url
        )
    }

    @Test
    fun parseSearchResponse_buildsCleanAddressTitleAndSubtitle() {
        val json = """
            [
              {
                "name": "",
                "display_name": "14, Rue Henri Faure, Évry, Sens, Yonne, Bourgogne-Franche-Comté, France métropolitaine, 89140, France",
                "lat": "48.2641522", "lon": "3.2606615",
                "address": {"house_number": "14", "road": "Rue Henri Faure", "village": "Évry", "postcode": "89140", "state": "Bourgogne-Franche-Comté"}
              },
              {
                "name": "Boulangerie Marie",
                "display_name": "Boulangerie Marie, Rue des Treilles, Sergines, 89140, France",
                "lat": "48.341", "lon": "3.261",
                "address": {"road": "Rue des Treilles", "village": "Sergines", "postcode": "89140"}
              },
              {
                "name": "Paris",
                "display_name": "Paris, Île-de-France, France",
                "lat": "48.8566", "lon": "2.3522",
                "address": {"city": "Paris", "postcode": "75001"}
              }
            ]
        """.trimIndent()

        val places = GeocodingClient.parseSearchResponse(json)
        assertEquals(3, places.size)

        // House number + road as the title, "postcode city" as the subtitle.
        assertEquals("14 Rue Henri Faure", places[0].name)
        assertEquals("89140 Évry", places[0].displayName)
        assertEquals(48.2641522, places[0].lat, 1e-9)

        // Named POI: name kept, subtitle "road · postcode city".
        assertEquals("Boulangerie Marie", places[1].name)
        assertEquals("Rue des Treilles · 89140 Sergines", places[1].displayName)

        // City without a road: just "postcode city".
        assertEquals("Paris", places[2].name)
        assertEquals("75001 Paris", places[2].displayName)
    }

    @Test
    fun parseSearchResponse_mapsCategoriesAndImportanceToKind() {
        val json = """
            [
              {"display_name":"Sens, Yonne, France","lat":"48.1972","lon":"3.2833","name":"Sens","category":"boundary","type":"administrative","place_rank":16,"importance":0.63},
              {"display_name":"Évry, Sens, France","lat":"48.26","lon":"3.26","name":"Évry","class":"place","type":"village","importance":0.41},
              {"display_name":"Rue de Sens, Sens","lat":"48.2","lon":"3.28","name":"Rue de Sens","category":"highway","type":"residential"},
              {"display_name":"Boulangerie Marie, Sens","lat":"48.2","lon":"3.28","name":"Boulangerie Marie","category":"shop","type":"bakery"},
              {"display_name":"14 Rue Henri Faure, Évry","lat":"48.26","lon":"3.26","name":"","category":"building","type":"house"},
              {"display_name":"Somewhere","lat":"48.2","lon":"3.28","name":"Somewhere","category":"natural","type":"wood"}
            ]
        """.trimIndent()

        val places = GeocodingClient.parseSearchResponse(json)
        assertEquals(6, places.size)
        assertEquals(PlaceKind.CITY, places[0].kind)
        assertEquals(0.63, places[0].importance, 1e-9)
        assertEquals(PlaceKind.VILLAGE, places[1].kind)
        assertEquals(0.41, places[1].importance, 1e-9)
        assertEquals(PlaceKind.STREET, places[2].kind)
        assertEquals(PlaceKind.POI, places[3].kind)
        assertEquals(PlaceKind.ADDRESS, places[4].kind)
        assertEquals(PlaceKind.OTHER, places[5].kind)
        assertEquals(0.0, places[2].importance, 1e-9)
    }

    @Test
    fun buildUrl_customEndpoint_isUsedAsPrefix() {
        val url = GeocodingClient(endpoint = "https://example.test/geocode/search").buildUrl("Paris", 3)

        assertTrue(url.startsWith("https://example.test/geocode/search?"))
        assertTrue(url.contains("limit=3"))
        assertTrue(url.endsWith("&q=Paris"))
    }

    // ---------------------------------------------------------------------------------------
    // parseSearchResponse
    // ---------------------------------------------------------------------------------------

    @Test
    fun parseSearchResponse_twoPlaces_parsesStringCoordinatesAndNameFallback() {
        val places = GeocodingClient.parseSearchResponse(fixture)

        assertEquals(2, places.size)

        val paris = places[0]
        assertEquals("Paris", paris.name)
        assertEquals("Paris, Île-de-France, France", paris.displayName)
        assertEquals(48.8566, paris.lat, 1e-9)
        assertEquals(2.3522, paris.lon, 1e-9)

        val lyon = places[1]
        // Blank "name": falls back to the first comma-separated segment of display_name.
        assertEquals("Lyon", lyon.name)
        assertEquals("Lyon, Auvergne-Rhône-Alpes, France", lyon.displayName)
        assertEquals(45.764, lyon.lat, 1e-9)
        assertEquals(4.8357, lyon.lon, 1e-9)
    }

    @Test
    fun parseSearchResponse_malformedEntries_areSkipped() {
        val json = """
            [
              {"display_name": "Good One, Somewhere", "lat": "48.1", "lon": "2.1", "name": "Good One"},
              {"display_name": "Non numeric latitude", "lat": "abc", "lon": "2.2"},
              {"display_name": "Missing longitude", "lat": "48.3"},
              {"display_name": "Null coordinates", "lat": null, "lon": null},
              "not an object",
              {"display_name": "Out of range", "lat": "95.0", "lon": "2.4"},
              {"display_name": "Null Name, Elsewhere, Country", "lat": "10.5", "lon": "20.5", "name": null},
              {"display_name": "Good Two, Elsewhere, Country", "lat": "45.5", "lon": "4.5"}
            ]
        """.trimIndent()

        val places = GeocodingClient.parseSearchResponse(json)

        assertEquals(3, places.size)
        assertEquals("Good One", places[0].name)
        assertEquals(48.1, places[0].lat, 1e-9)
        assertEquals(2.1, places[0].lon, 1e-9)
        assertEquals("Null Name", places[1].name)
        assertEquals("Null Name, Elsewhere, Country", places[1].displayName)
        // Missing "name" key: falls back to the first display_name segment.
        assertEquals("Good Two", places[2].name)
        assertEquals("Good Two, Elsewhere, Country", places[2].displayName)
        assertEquals(45.5, places[2].lat, 1e-9)
        assertEquals(4.5, places[2].lon, 1e-9)
    }

    @Test
    fun parseSearchResponse_garbageOrEmpty_returnsEmpty() {
        assertTrue(GeocodingClient.parseSearchResponse("").isEmpty())
        assertTrue(GeocodingClient.parseSearchResponse("   ").isEmpty())
        assertTrue(GeocodingClient.parseSearchResponse("not json").isEmpty())
        assertTrue(GeocodingClient.parseSearchResponse("{}").isEmpty())
        assertTrue(GeocodingClient.parseSearchResponse("[]").isEmpty())
    }

    // ---------------------------------------------------------------------------------------
    // search
    // ---------------------------------------------------------------------------------------

    @Test
    fun search_blankQuery_returnsEmptyWithoutCallingGet() {
        runBlocking {
            var called = false
            val client = GeocodingClient(get = { _ ->
                called = true
                fixture
            })

            assertTrue(client.search("").isEmpty())
            assertTrue(client.search("   ").isEmpty())

            assertFalse(called)
        }
    }

    @Test
    fun search_success_buildsNominatimUrlAndLimitsResults() {
        runBlocking {
            val requested = ArrayList<String>()
            val client = GeocodingClient(get = { url ->
                requested += url
                fixture
            })

            val places = client.search("  Paris  ", limit = 1)

            assertEquals(1, requested.size)
            assertTrue(requested[0].startsWith("https://nominatim.openstreetmap.org/search?"))
            assertTrue(requested[0].contains("format=jsonv2"))
            assertTrue(requested[0].contains("limit=1"))
            assertTrue(requested[0].endsWith("&q=Paris"))
            assertEquals(1, places.size)
            assertEquals("Paris", places[0].name)
        }
    }

    @Test
    fun search_getThrows_returnsEmptyList() {
        runBlocking {
            val client = GeocodingClient(get = { _ -> throw IOException("HTTP 503 for nominatim: busy") })

            assertTrue(client.search("Paris").isEmpty())
        }
    }

    @Test
    fun search_malformedBody_returnsEmptyList() {
        runBlocking {
            val client = GeocodingClient(get = { _ -> "<html>not json</html>" })

            assertTrue(client.search("Paris").isEmpty())
        }
    }

    @Test
    fun search_nonPositiveLimit_returnsEmptyWithoutCallingGet() {
        runBlocking {
            var called = false
            val client = GeocodingClient(get = { _ ->
                called = true
                fixture
            })

            assertTrue(client.search("Paris", limit = 0).isEmpty())
            assertTrue(client.search("Paris", limit = -1).isEmpty())

            assertFalse(called)
        }
    }
}
