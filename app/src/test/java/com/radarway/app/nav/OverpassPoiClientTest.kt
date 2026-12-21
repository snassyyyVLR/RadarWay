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

    private val poiKeyFilter =
        """[~"^(amenity|shop|tourism|leisure|office|healthcare|historic|craft|aeroway|public_transport|emergency|education|sport)$"~"."]"""

    private val fixture = """
        {
          "elements": [
            {"type": "node", "lat": 48.341, "lon": 3.261, "tags": {"name": "Boulangerie Marie", "shop": "bakery"}},
            {"type": "way", "center": {"lat": 48.342, "lon": 3.262}, "tags": {"name": "Le Petit Marché", "amenity": "fast_food"}},
            {"type": "relation", "center": {"lat": 48.343, "lon": 3.263}, "tags": {"name": "Hôtel du Nord", "tourism": "hotel"}},
            {"type": "node", "lat": 48.344, "lon": 3.264, "tags": {"amenity": "fuel", "brand": "TotalEnergies"}},
            {"type": "node", "lat": 48.345, "lon": 3.265, "tags": {"amenity": "toilets", "operator": "Ville de Sens"}},
            {"type": "way", "center": {"lat": 48.346, "lon": 3.266}, "tags": {"amenity": "parking", "ref": "P1"}},
            {"type": "node", "lat": 48.347, "lon": 3.267, "tags": {"amenity": "parking"}},
            {"type": "way", "tags": {"name": "No Center", "shop": "supermarket"}},
            {"type": "node", "lat": 95.0, "lon": 3.26, "tags": {"name": "Out of Range", "shop": "bakery"}},
            {"type": "node", "lat": 48.348, "lon": 3.268, "tags": {}},
            {"type": "node", "lat": 48.349, "lon": 3.269, "tags": {"name": "Sans Catégorie"}}
          ]
        }
    """.trimIndent()

    @Test
    fun buildQuery_freeTextMatchesNameBrandAndOperatorWithValidKeyFilter() {
        val query = OverpassPoiClient().buildQuery("Leclerc", near, 15000, 30)

        assertTrue(query.startsWith("[out:json][timeout:8];"))
        val regex = "l[eéèêë][cç]l[eéèêë]r[cç]"
        for (key in listOf("name", "brand", "operator")) {
            assertTrue(
                query,
                query.contains("""nwr["$key"~"$regex",i]$poiKeyFilter(around:15000,48.20000,3.28000)""")
            )
        }
        // The old malformed fragment ("["~"..." must never appear.
        assertFalse(query.contains("[\"~\""))
        assertFalse(query.contains("""["amenity"="fuel"]"""))
        assertEquals(1, Regex("""out tags center 120;""").findAll(query).count())
        assertTrue(query.endsWith("out tags center 120;"))
    }

    @Test
    fun buildQuery_freeTextRegexToleratesSpacesHyphensAndAccents() {
        assertEquals(
            "t[oôö]t[aàâä]l[ _'.-]?[eéèêë]n[eéèêë]rg[iîï][eéèêë]s",
            OverpassPoiClient.buildTextRegex("total energies")
        )
        assertEquals(
            "t[oôö]t[aàâä]l[eéèêë]n[eéèêë]rg[iîï][eéèêë]s",
            OverpassPoiClient.buildTextRegex("TotalEnergies")
        )
        assertEquals("8[ _'.-]?[aàâä][ _'.-]?8", OverpassPoiClient.buildTextRegex("8 à 8"))
        assertEquals("p[aàâä]t[iîï]ss[eéèêë]r[iîï][eéèêë]", OverpassPoiClient.buildTextRegex("Pâtisserie"))
        assertEquals(
            "b[oôö][uùûü]l[aàâä]ng[eéèêë]r[iîï][eéèêë][ _'.-]?m[aàâä]r[iîï][eéèêë]",
            OverpassPoiClient.buildTextRegex("Boulangerie Marie")
        )
        assertEquals(
            "g[aàâä]r[eéèêë][ _'.-]?d[eéèêë][ _'.-]?s[eéèêë]ns",
            OverpassPoiClient.buildTextRegex("Gare de Sens")
        )
    }

    @Test
    fun buildQuery_freeTextQuotesAndRegexMetaAreNeutralised() {
        val query = OverpassPoiClient().buildQuery("Rue (du) \"Moulin\" +", near, 15000, 30)
        // Non-alphanumerics split words; parentheses/quotes/plus never reach Overpass raw.
        val regex = "r[uùûü][eéèêë][ _'.-]?d[uùûü][ _'.-]?m[oôö][uùûü]l[iîï]n"
        assertTrue(
            query,
            query.contains("""nwr["name"~"$regex",i]""")
        )
        assertFalse(query.contains("\\"))
    }

    @Test
    fun buildQuery_usesCustomRadiusAndOutCapHonoursLimitUpTo200() {
        val client = OverpassPoiClient()
        assertTrue(client.buildQuery("Boulangerie", near, 2500, 12).contains("(around:2500,48.20000,3.28000)"))
        assertTrue(client.buildQuery("Boulangerie", near, 2500, 12).endsWith("out tags center 48;"))
        assertTrue(client.buildQuery("Boulangerie", near, 15000, 30).endsWith("out tags center 120;"))
        assertTrue(client.buildQuery("Boulangerie", near, 15000, 50).endsWith("out tags center 200;"))
        assertTrue(client.buildQuery("Boulangerie", near, 15000, 200).endsWith("out tags center 200;"))
        assertTrue(client.buildQuery("Boulangerie", near, 999999, 30).contains("(around:60000,48.20000,3.28000)"))
    }

    @Test
    fun parseResponse_mapsNodesWaysAndRelationsWithNameFallbacks() {
        val places = OverpassPoiClient().parseResponse(fixture)

        assertEquals(8, places.size)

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

        // Unnamed fuel station falls back to brand, then category label.
        assertEquals("TotalEnergies", places[3].name)
        assertEquals("TotalEnergies, Fuel station", places[3].displayName)

        // Unnamed toilets fall back to operator.
        assertEquals("Ville de Sens", places[4].name)
        assertEquals("Ville de Sens, Public toilets", places[4].displayName)

        // Unnamed parking with only a ref falls back to ref, then category label.
        assertEquals("P1", places[5].name)
        assertEquals("P1, Parking", places[5].displayName)

        // Unnamed parking with no brand/operator/ref keeps the category label as its name.
        assertEquals("Parking", places[6].name)
        assertEquals("Parking", places[6].displayName)

        // Entries with empty tags, without coordinates and out of range are skipped; a name-only
        // tag set is kept with the bare display name.
        assertEquals("Sans Catégorie", places[7].name)
        assertEquals("Sans Catégorie", places[7].displayName)
    }

    @Test
    fun parseResponse_prefersNameThenBrandThenOperatorThenRef() {
        val json = """
            {"elements":[
              {"type":"node","lat":48.1,"lon":3.1,"tags":{"name":"Station A","brand":"TotalEnergies","operator":"Op","ref":"R1","amenity":"fuel"}},
              {"type":"node","lat":48.2,"lon":3.2,"tags":{"brand":"Carrefour","operator":"Op","ref":"R2","shop":"supermarket"}},
              {"type":"node","lat":48.3,"lon":3.3,"tags":{"operator":"Commune","ref":"R3","amenity":"toilets"}},
              {"type":"node","lat":48.4,"lon":3.4,"tags":{"ref":"R4","amenity":"parking"}}
            ]}
        """.trimIndent()
        val places = OverpassPoiClient().parseResponse(json)
        assertEquals(listOf("Station A", "Carrefour", "Commune", "R4"), places.map { it.name })
        assertEquals("Station A, Fuel station", places[0].displayName)
        assertEquals("Carrefour, Supermarket", places[1].displayName)
        assertEquals("Commune, Public toilets", places[2].displayName)
        assertEquals("R4, Parking", places[3].displayName)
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

        assertEquals(8, places.size)
        assertEquals("Boulangerie Marie", places[0].name)
        assertEquals(3, calls.size)
        assertTrue(calls[0].startsWith("https://a.test/api?data="))
        assertTrue(calls[2].startsWith("https://c.test/api?data="))
        assertTrue(calls[2].contains("around%3A15000") || calls[2].contains("around:15000"))
        assertTrue(calls[2].contains("out+tags+center+120"))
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
        assertTrue(query.endsWith("out tags center 48;"))
    }

    @Test
    fun buildQuery_categoryQueryWithExtraWordsAlsoMatchesText() {
        val query = OverpassPoiClient().buildQuery("boulangerie Marie", near, 15000, 30)

        assertTrue(query.contains("""["shop"~"^(bakery|pastry)$"]"""))
        val boulangerieMarieRegex =
            "b[oôö][uùûü]l[aàâä]ng[eéèêë]r[iîï][eéèêë][ _'.-]?m[aàâä]r[iîï][eéèêë]"
        for (key in listOf("name", "brand", "operator")) {
            assertTrue(query.contains("""nwr["$key"~"$boulangerieMarieRegex",i]"""))
        }
        assertTrue(query.contains(poiKeyFilter))
        assertTrue(query.endsWith("out tags center 120;"))
    }

    @Test
    fun buildQuery_stationServicesUsesFuelFilter() {
        val query = OverpassPoiClient().buildQuery("Station services", near, 15000, 30)
        assertTrue(query.contains("""["amenity"="fuel"]"""))
        assertFalse(query.contains("""["name"~"""))
    }

    @Test
    fun buildQuery_gasMapsToFuelCategoryAndToiletsToToilets() {
        val client = OverpassPoiClient()
        val gas = client.buildQuery("gas", near, 15000, 30)
        assertTrue(gas.contains("""nwr["amenity"="fuel"](around:15000,48.20000,3.28000)"""))
        assertFalse(gas.contains("charging_station"))
        assertFalse(gas.contains("""["name"~"""))

        val wc = client.buildQuery("toilettes", near, 15000, 30)
        assertTrue(wc.contains("""nwr["amenity"="toilets"](around:15000,48.20000,3.28000)"""))
    }

    @Test
    fun buildQuery_attractionAlsoUnionsHistoricFeatures() {
        val query = OverpassPoiClient().buildQuery("musée", near, 15000, 30)
        assertTrue(query.contains("""nwr["tourism"~"^(museum|attraction|viewpoint|monument)$"](around:15000,48.20000,3.28000)"""))
        assertTrue(query.contains("""nwr["historic"](around:15000,48.20000,3.28000)"""))
    }

    @Test
    fun buildQuery_nonCategoryQueryMatchesNameBrandOperator() {
        val query = OverpassPoiClient().buildQuery("Rue de Sens", near, 15000, 30)
        val regex = "r[uùûü][eéèêë][ _'.-]?d[eéèêë][ _'.-]?s[eéèêë]ns"
        assertTrue(query.contains("""nwr["name"~"$regex",i]"""))
        assertTrue(query.contains("""nwr["brand"~"$regex",i]"""))
        assertTrue(query.contains("""nwr["operator"~"$regex",i]"""))
        assertFalse(query.contains("""["shop"~"""))
        assertTrue(query.contains(poiKeyFilter))
        assertTrue(query.endsWith("out tags center 120;"))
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
    fun search_brandQueryReturnsBrandAndOperatorFallbackPois() = runBlocking {
        val calls = ArrayList<String>()
        val client = OverpassPoiClient(
            fetch = { url -> calls += url; fixture },
            endpoints = listOf("https://a.test/api")
        )
        val places = client.search("total energies", near, radiusM = 15000, limit = 30)
        val ql = URLDecoder.decode(calls.single().substringAfter("data="), "UTF-8")

        val totalRegex = "t[oôö]t[aàâä]l[ _'.-]?[eéèêë]n[eéèêë]rg[iîï][eéèêë]s"
        assertTrue(ql.contains("""nwr["brand"~"$totalRegex",i]"""))
        assertEquals(8, places.size)
        // Brand-only fuel station is kept (its name does not contain the typed text).
        assertTrue(places.any { it.name == "TotalEnergies" && it.displayName == "TotalEnergies, Fuel station" })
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
        assertTrue(query.endsWith("out tags center 120;"))
        assertTrue(query.contains("""["shop"~"^(bakery|pastry)$"]"""))
        assertFalse(query.contains("""["name"~"""))
        val aroundCount = Regex("""\(around:500,""").findAll(query).count()
        assertTrue("around clauses = $aroundCount", aroundCount >= 3)
        // The very first and last corridor points are included.
        assertTrue(query.contains("(around:500,48.00000,3.00000)"))
        assertTrue(query.contains("(around:500,48.00000,3.02000)"))
    }

    @Test
    fun buildCorridorQuery_freeTextMatchesTextAtEverySample() {
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.02))
        val query = OverpassPoiClient().buildCorridorQuery("Leclerc", corridor, 500, 30)

        val aroundCount = Regex("""\(around:500,""").findAll(query).count()
        assertTrue("around clauses = $aroundCount", aroundCount >= 3)
        val nameClauseCount = Regex("""nwr\["name"~"l\[eéèêë\]\[cç\]l\[eéèêë\]r\[cç\]",i]""").findAll(query).count()
        assertTrue("name clauses = $nameClauseCount", nameClauseCount >= 3)
        assertTrue(query.contains("""nwr["brand"~"l[eéèêë][cç]l[eéèêë]r[cç]",i]"""))
        assertTrue(query.contains("""nwr["operator"~"l[eéèêë][cç]l[eéèêë]r[cç]",i]"""))
        assertTrue(query.contains(poiKeyFilter))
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

        assertEquals(8, places.size)
        assertEquals("Boulangerie Marie", places[0].name)
        assertEquals(3, calls.size)
        assertTrue(ql.contains("""["shop"~"^(bakery|pastry)$"]"""))
        assertTrue(Regex("""\(around:500,""").findAll(ql).count() >= 3)
        assertTrue(client.searchAlong("boulangerie", emptyList()).isEmpty())
        assertTrue(client.searchAlong("a", corridor).isEmpty())
    }
}
