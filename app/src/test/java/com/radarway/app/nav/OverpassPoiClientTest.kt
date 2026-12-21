package com.radarway.app.nav

import com.radarway.app.core.LatLon
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverpassPoiClientTest {

    private val near = LatLon(48.2, 3.28)

    private val fixture = """
        {
          "elements": [
            {"type": "node", "lat": 48.341, "lon": 3.261, "tags": {"name": "Boulangerie Marie", "shop": "bakery"}},
            {"type": "way", "center": {"lat": 48.342, "lon": 3.262}, "tags": {"name": "Le Petit Marché", "amenity": "fast_food"}},
            {"type": "relation", "center": {"lat": 48.343, "lon": 3.263}, "tags": {"name": "Hôtel du Nord", "tourism": "hotel"}},
            {"type": "node", "lat": 48.344, "lon": 3.264, "tags": {"amenity": "bench"}},
            {"type": "way", "tags": {"name": "No Center", "shop": "supermarket"}},
            {"type": "node", "lat": 95.0, "lon": 3.26, "tags": {"name": "Out of Range", "shop": "bakery"}},
            {"type": "node", "lat": 48.345, "lon": 3.265, "tags": {"name": "Sans Catégorie"}}
          ]
        }
    """.trimIndent()

    @Test
    fun buildQuery_containsEscapedNameRadiusAndOutputModifiers() {
        val query = OverpassPoiClient().buildQuery("Boulangerie \"Marie\" (Sens)", near, 15000, 30)

        assertTrue(query.startsWith("[out:json][timeout:8];"))
        assertTrue(query.contains("""nwr["name"~"Boulangerie Marie \(Sens\)",i](around:15000,48.20000,3.28000)"""))
        assertTrue(query.contains("""["~"^(amenity|shop|tourism|leisure|office|healthcare|historic|craft|aeroway|public_transport|emergency|education|sport)$"~"."]"""))
        assertTrue(query.contains("out tags center 30;"))
    }

    @Test
    fun buildQuery_usesCustomRadiusAndLimit() {
        val query = OverpassPoiClient().buildQuery("Boulangerie", near, 2500, 12)
        assertTrue(query.contains("(around:2500,48.20000,3.28000)"))
        assertTrue(query.endsWith("out tags center 12;"))
    }

    @Test
    fun parseResponse_mapsNodesWaysAndRelations() {
        val places = OverpassPoiClient().parseResponse(fixture)

        assertEquals(4, places.size)

        val bakery = places[0]
        assertEquals("Boulangerie Marie", bakery.name)
        assertEquals("Boulangerie Marie, Bakery", bakery.displayName)
        assertEquals(48.341, bakery.lat, 1e-9)
        assertEquals(3.261, bakery.lon, 1e-9)
        assertEquals(PlaceKind.POI, bakery.kind)
        assertEquals(0.5, bakery.importance, 1e-9)

        // Way: centre coordinates, underscore value prettified ("fast_food" → "Fast food").
        assertEquals("Le Petit Marché", places[1].name)
        assertEquals("Le Petit Marché, Fast food", places[1].displayName)
        assertEquals(48.342, places[1].lat, 1e-9)
        assertEquals(3.262, places[1].lon, 1e-9)

        // Relation: centre coordinates.
        assertEquals("Hôtel du Nord", places[2].name)
        assertEquals("Hôtel du Nord, Hotel", places[2].displayName)
        assertEquals(48.343, places[2].lat, 1e-9)
        assertEquals(3.263, places[2].lon, 1e-9)

        // Entries without name, without coordinates and out of range are skipped; a name-only
        // tag set is kept with the bare display name.
        assertEquals("Sans Catégorie", places[3].name)
        assertEquals("Sans Catégorie", places[3].displayName)
    }

    @Test
    fun parseResponse_respectsLimit() {
        val places = OverpassPoiClient().parseResponse(fixture, limit = 2)
        assertEquals(2, places.size)
    }

    @Test
    fun parseResponse_garbageReturnsEmpty() {
        val client = OverpassPoiClient()
        assertTrue(client.parseResponse("").isEmpty())
        assertTrue(client.parseResponse("<html>429 Too Many Requests</html>").isEmpty())
        assertTrue(client.parseResponse("{}").isEmpty())
        assertTrue(client.parseResponse("{\"elements\":[]}").isEmpty())
    }

    @Test
    fun search_fallsBackAcrossEndpoints() = runBlocking {
        val calls = ArrayList<String>()
        val client = OverpassPoiClient(
            fetch = { url ->
                calls += url
                when (calls.size) {
                    1 -> throw IOException("HTTP 429 for overpass-api.de")
                    2 -> "<html>gateway error</html>"
                    else -> fixture
                }
            },
            endpoints = listOf("https://a.test/api", "https://b.test/api", "https://c.test/api")
        )

        val places = client.search("boulangerie", near, radiusM = 15000, limit = 30)

        assertEquals(4, places.size)
        assertEquals("Boulangerie Marie", places[0].name)
        assertEquals(3, calls.size)
        assertTrue(calls[0].startsWith("https://a.test/api?data="))
        assertTrue(calls[2].startsWith("https://c.test/api?data="))
        assertTrue(calls[2].contains("around%3A15000") || calls[2].contains("around:15000"))
        assertTrue(calls[2].contains("out+tags+center+30"))
    }

    @Test
    fun search_allEndpointsFail_returnsEmptyAndNeverThrows() = runBlocking {
        val client = OverpassPoiClient(
            fetch = { throw IOException("offline") },
            endpoints = listOf("https://a.test/api", "https://b.test/api")
        )
        assertTrue(client.search("boulangerie", near).isEmpty())
    }

    @Test
    fun search_shortQuerySkipsFetch() = runBlocking {
        var calls = 0
        val client = OverpassPoiClient(fetch = { calls++; fixture })
        assertTrue(client.search("a", near).isEmpty())
        assertTrue(client.search("   ", near).isEmpty())
        assertEquals(0, calls)
    }
}
