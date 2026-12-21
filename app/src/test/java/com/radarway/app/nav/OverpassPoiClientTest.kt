package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import java.io.IOException
import java.net.URLDecoder
import kotlin.math.floor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun buildQuery_categoryQueryUsesTagFilterAndNoNameRegex() {
        val query = OverpassPoiClient().buildQuery("boulangerie", near, 2500, 12)

        assertTrue(query.startsWith("[out:json][timeout:8];"))
        assertTrue(query.contains("""nwr["shop"~"^(bakery|pastry)$"](around:2500,48.20000,3.28000)"""))
        assertFalse(query.contains("""["name"~"""))
        assertTrue(query.endsWith("out tags center 12;"))
    }

    @Test
    fun buildQuery_categoryQueryWithExtraWordsAlsoOrsNameMatch() {
        val query = OverpassPoiClient().buildQuery("boulangerie Marie", near, 15000, 30)

        assertTrue(query.contains("""["shop"~"^(bakery|pastry)$"]"""))
        assertTrue(query.contains("""nwr["name"~"boulangerie Marie",i](around:15000,48.20000,3.28000)"""))
        assertTrue(query.contains("""["~"^(amenity|shop|tourism|leisure|office|healthcare|historic|craft|aeroway|public_transport|emergency|education|sport)$"~"."]"""))
    }

    @Test
    fun buildQuery_stationServicesUsesFuelFilter() {
        val query = OverpassPoiClient().buildQuery("Station services", near, 15000, 30)
        assertTrue(query.contains("""["amenity"~"^(fuel|charging_station)$"]"""))
        assertFalse(query.contains("""["name"~"""))
    }

    @Test
    fun buildQuery_nonCategoryQueryStillMatchesName() {
        val query = OverpassPoiClient().buildQuery("Gare de Sens", near, 15000, 30)
        assertTrue(query.contains("""nwr["name"~"Gare de Sens",i](around:15000,48.20000,3.28000)"""))
        assertFalse(query.contains("""["shop"~"""))
        assertTrue(query.endsWith("out tags center 30;"))
    }

    @Test
    fun search_categoryQuerySendsTagFilterAndSortsByDistance() = runBlocking {
        val calls = ArrayList<String>()
        val client = OverpassPoiClient(
            fetch = { url -> calls += url; fixture },
            endpoints = listOf("https://a.test/api")
        )
        // Fixture order is already by distance; use limit 2 to check the cap is applied after sort.
        val places = client.search("boulangerie", near, radiusM = 2500, limit = 2)
        val ql = URLDecoder.decode(calls.single().substringAfter("data="), "UTF-8")

        assertTrue(ql.contains("""["shop"~"^(bakery|pastry)$"]"""))
        assertFalse(ql.contains("""["name"~"""))
        assertEquals(2, places.size)
        assertEquals("Boulangerie Marie", places[0].name)
        assertEquals("Le Petit Marché", places[1].name)
    }

    @Test
    fun sampleCorridor_spacesPointsEveryStepAndKeepsEnds() {
        val start = LatLon(48.0, 3.0)
        val end = LatLon(48.0, 3.04)
        val total = Geo.distanceMeters(start, end)
        val step = 1000.0
        val samples = OverpassPoiClient().sampleCorridor(listOf(start, end), step)

        val expected = floor(total / step).toInt() + 1 + if (total - floor(total / step) * step > 1.0) 1 else 0
        assertEquals(expected, samples.size)
        assertEquals(start.lat, samples.first().lat, 1e-6)
        assertEquals(start.lon, samples.first().lon, 1e-6)
        assertEquals(end.lat, samples.last().lat, 1e-6)
        assertEquals(end.lon, samples.last().lon, 1e-6)
        // Every full gap is one step; the final remainder may be shorter.
        for (i in 0 until samples.size - 2) {
            assertEquals(step, Geo.distanceMeters(samples[i], samples[i + 1]), 1.0)
        }
        for (i in 0 until samples.size - 1) {
            val gap = Geo.distanceMeters(samples[i], samples[i + 1])
            assertTrue("gap $i = $gap", gap > 0.0 && gap <= step + 1.0)
        }
        // Sum of gaps matches the corridor length.
        var sum = 0.0
        for (i in 0 until samples.size - 1) sum += Geo.distanceMeters(samples[i], samples[i + 1])
        assertEquals(total, sum, 2.0)
    }

    @Test
    fun sampleCorridor_handlesMultiSegmentPolylineAndDegenerateInput() {
        val client = OverpassPoiClient()
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.01), LatLon(48.01, 3.01))
        val samples = client.sampleCorridor(corridor, 500.0)
        assertTrue(samples.size >= 3)
        assertEquals(corridor.first(), samples.first())
        assertEquals(corridor.last(), samples.last())
        for (i in 0 until samples.size - 1) {
            val gap = Geo.distanceMeters(samples[i], samples[i + 1])
            assertTrue("gap $i = $gap", gap > 0.0 && gap <= 501.0)
        }
        assertTrue(client.sampleCorridor(emptyList(), 1000.0).isEmpty())
        assertEquals(listOf(corridor.first()), client.sampleCorridor(listOf(corridor.first()), 1000.0))
        assertEquals(listOf(corridor.first()), client.sampleCorridor(listOf(corridor.first(), corridor.first()), 1000.0))
    }

    @Test
    fun buildCorridorQuery_categoryHasSeveralAroundClausesAndNoNameRegex() {
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.02))
        val query = OverpassPoiClient().buildCorridorQuery("boulangerie", corridor, 500, 30)

        assertTrue(query.startsWith("[out:json][timeout:8];"))
        assertTrue(query.endsWith("out tags center 30;"))
        assertTrue(query.contains("""["shop"~"^(bakery|pastry)$"]"""))
        assertFalse(query.contains("""["name"~"""))
        val aroundCount = Regex("""\(around:500,""").findAll(query).count()
        assertTrue("around clauses = $aroundCount", aroundCount >= 3)
        // The very first and last corridor points are included.
        assertTrue(query.contains("(around:500,48.00000,3.00000)"))
        assertTrue(query.contains("(around:500,48.00000,3.02000)"))
    }

    @Test
    fun buildCorridorQuery_freeTextMatchesNameAtEverySample() {
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.02))
        val query = OverpassPoiClient().buildCorridorQuery("gare", corridor, 500, 30)

        val aroundCount = Regex("""\(around:500,""").findAll(query).count()
        assertTrue("around clauses = $aroundCount", aroundCount >= 3)
        val nameClauseCount = Regex("""nwr\["name"~"gare",i\]\(around:500,""").findAll(query).count()
        assertTrue("name clauses = $nameClauseCount", nameClauseCount >= 3)
        assertTrue(query.contains("""["~"^(amenity|shop|tourism|leisure|office|healthcare|historic|craft|aeroway|public_transport|emergency|education|sport)$"~"."]"""))
        assertFalse(query.contains("""["shop"~"""))
    }

    @Test
    fun searchAlong_samplesCorridorAndReturnsFallsBackAcrossEndpoints() = runBlocking {
        val calls = ArrayList<String>()
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.02))
        val client = OverpassPoiClient(
            fetch = { url ->
                calls += url
                when (calls.size) {
                    1 -> throw IOException("HTTP 429")
                    2 -> "<html>gateway error</html>"
                    else -> fixture
                }
            },
            endpoints = listOf("https://a.test/api", "https://b.test/api", "https://c.test/api")
        )

        val places = client.searchAlong("boulangerie", corridor, radiusM = 500, limit = 30)
        val ql = URLDecoder.decode(calls[2].substringAfter("data="), "UTF-8")

        assertEquals(4, places.size)
        assertEquals("Boulangerie Marie", places[0].name)
        assertEquals(3, calls.size)
        assertTrue(ql.contains("""["shop"~"^(bakery|pastry)$"]"""))
        assertTrue(Regex("""\(around:500,""").findAll(ql).count() >= 3)
        assertTrue(client.searchAlong("boulangerie", emptyList()).isEmpty())
        assertTrue(client.searchAlong("a", corridor).isEmpty())
    }
}
