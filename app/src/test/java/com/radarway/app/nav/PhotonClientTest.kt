package com.radarway.app.nav

import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotonClientTest {

    private val near = LatLon(48.3417, 3.2613)

    private val fixture = """
        {
          "type": "FeatureCollection",
          "features": [
            {
              "type": "Feature",
              "geometry": {"type": "Point", "coordinates": [3.2641, 48.3411]},
              "properties": {"osm_key": "shop", "osm_value": "bakery", "name": "Boulangerie Marie",
                             "housenumber": "12", "street": "Rue des Treilles", "postcode": "89140", "city": "Sergines", "country": "France"}
            },
            {
              "type": "Feature",
              "geometry": {"type": "Point", "coordinates": [3.2601, 48.3402]},
              "properties": {"osm_key": "highway", "osm_value": "residential", "name": "",
                             "housenumber": "14", "street": "Rue Henri Faure", "postcode": "89140", "city": "Évry", "country": "France"}
            },
            {
              "type": "Feature",
              "geometry": {"type": "Point", "coordinates": [3.2700, 48.3500]},
              "properties": {"osm_key": "place", "osm_value": "village", "name": "Sergines",
                             "postcode": "89140", "city": "Sergines", "country": "France"}
            },
            {
              "type": "Feature",
              "geometry": {"type": "Point", "coordinates": ["bad", "coords"]},
              "properties": {"name": "Broken"}
            }
          ]
        }
    """.trimIndent()

    @Test
    fun buildUrl_containsQueryLimitLanguageAndPositionBias() {
        val url = PhotonClient().buildUrl("boulangerie", near, 10)
        assertTrue(url.startsWith("https://photon.komoot.io/api/?"))
        assertTrue(url.contains("q=boulangerie"))
        assertTrue(url.contains("limit=10"))
        assertTrue(url.contains("lang=fr"))
        assertTrue(url.contains("lat=48.34170"))
        assertTrue(url.contains("lon=3.26130"))
    }

    @Test
    fun buildUrl_categoryQueryAddsOsmTagFilter() {
        val client = PhotonClient()
        val bakery = client.buildUrl("boulangerie", near, 10)
        assertTrue(bakery, bakery.contains("&osm_tag=shop%3Abakery"))
        assertTrue(bakery.contains("q=boulangerie"))

        val gas = client.buildUrl("gas", near, 15)
        assertTrue(gas, gas.contains("&osm_tag=amenity%3Afuel"))
        assertTrue(gas.contains("q=gas"))

        val toilets = client.buildUrl("toilettes", near, 15)
        assertTrue(toilets, toilets.contains("&osm_tag=amenity%3Atoilets"))

        val parking = client.buildUrl("parking", near, 15)
        assertTrue(parking, parking.contains("&osm_tag=amenity%3Aparking"))
    }

    @Test
    fun buildUrl_categoryQueryWithExtraWordsKeepsOsmTag() {
        val url = PhotonClient().buildUrl("boulangerie Marie", near, 15)
        assertTrue(url, url.contains("q=boulangerie+Marie"))
        assertTrue(url, url.contains("&osm_tag=shop%3Abakery"))
    }

    @Test
    fun buildUrl_nonCategoryQueryHasNoOsmTag() {
        val client = PhotonClient()
        assertTrue(!client.buildUrl("Sergines", near, 5).contains("osm_tag="))
        assertTrue(!client.buildUrl("Leclerc", near, 5).contains("osm_tag="))
        assertTrue(!client.buildUrl("TotalEnergies", near, 5).contains("osm_tag="))
    }

    @Test
    fun buildUrl_isDeterministicAndHandlesEndpointWithExistingQuery() {
        val client = PhotonClient(get = { "" }, endpoint = "https://photon.example/api/?key=1")
        val url = client.buildUrl("boulangerie", near, 10)
        assertEquals(
            "https://photon.example/api/?key=1&q=boulangerie&limit=10&lang=fr&osm_tag=shop%3Abakery&lat=48.34170&lon=3.26130",
            url
        )
        assertEquals(url, client.buildUrl("boulangerie", near, 10))
    }

    @Test
    fun buildUrl_withoutPositionOmitsLatLon() {
        val url = PhotonClient().buildUrl("Sergines", null, 5)
        assertTrue(!url.contains("lat="))
        assertTrue(url.contains("q=Sergines"))
        assertTrue(!url.contains("osm_tag="))
    }

    @Test
    fun parseResponse_mapsPoisAddressesAndTownsToCleanPlaces() {
        val places = PhotonClient.parseResponse(fixture)
        assertEquals(3, places.size)

        // Named POI: name kept, subtitle "street · postcode city".
        assertEquals("Boulangerie Marie", places[0].name)
        assertEquals("12 Rue des Treilles · 89140 Sergines", places[0].displayName)
        assertEquals(48.3411, places[0].lat, 1e-9)
        assertEquals(3.2641, places[0].lon, 1e-9)

        // Address without a name: title is "housenumber street".
        assertEquals("14 Rue Henri Faure", places[1].name)
        assertEquals("89140 Évry", places[1].displayName)

        // Town: name kept, subtitle is "postcode city".
        assertEquals("Sergines", places[2].name)
        assertEquals("89140 Sergines", places[2].displayName)

        // Kinds mapped from osm_key/osm_value; importance defaults to 0 when absent.
        assertEquals(PlaceKind.POI, places[0].kind)
        assertEquals(PlaceKind.STREET, places[1].kind)
        assertEquals(PlaceKind.VILLAGE, places[2].kind)
        assertEquals(0.0, places[2].importance, 1e-9)
    }

    @Test
    fun parseResponse_mapsKindsAndImportance() {
        val json = """
            {"features":[
              {"geometry":{"coordinates":[3.2833,48.1972]},"properties":{"osm_key":"place","osm_value":"city","type":"city","name":"Sens","importance":0.63}},
              {"geometry":{"coordinates":[3.26,48.34]},"properties":{"osm_key":"place","osm_value":"town","type":"town","name":"Pont-sur-Yonne"}},
              {"geometry":{"coordinates":[3.26,48.34]},"properties":{"osm_key":"place","osm_value":"hamlet","name":"Boutigny"}},
              {"geometry":{"coordinates":[3.26,48.34]},"properties":{"osm_key":"place","osm_value":"suburb","name":"Les Champs"}},
              {"geometry":{"coordinates":[3.26,48.34]},"properties":{"osm_key":"highway","osm_value":"residential","type":"street","name":"Rue de Sens"}},
              {"geometry":{"coordinates":[3.26,48.34]},"properties":{"osm_key":"place","osm_value":"house","type":"house","housenumber":"3","street":"Rue de Sens","name":"Maison"}},
              {"geometry":{"coordinates":[3.26,48.34]},"properties":{"osm_key":"amenity","osm_value":"pharmacy","name":"Pharmacie"}},
              {"geometry":{"coordinates":[3.26,48.34]},"properties":{"name":"Untagged"}}
            ]}
        """.trimIndent()
        val places = PhotonClient.parseResponse(json)
        assertEquals(8, places.size)
        assertEquals(PlaceKind.CITY, places[0].kind)
        assertEquals(0.63, places[0].importance, 1e-9)
        assertEquals(PlaceKind.TOWN, places[1].kind)
        assertEquals(PlaceKind.HAMLET, places[2].kind)
        assertEquals(PlaceKind.SUBURB, places[3].kind)
        assertEquals(PlaceKind.STREET, places[4].kind)
        assertEquals(PlaceKind.ADDRESS, places[5].kind)
        assertEquals(PlaceKind.POI, places[6].kind)
        assertEquals(PlaceKind.OTHER, places[7].kind)
        assertEquals(0.0, places[1].importance, 1e-9)
    }

    @Test
    fun parseResponse_garbage_returnsEmpty() {
        assertTrue(PhotonClient.parseResponse("").isEmpty())
        assertTrue(PhotonClient.parseResponse("<html>403</html>").isEmpty())
        assertTrue(PhotonClient.parseResponse("{\"features\":[]}").isEmpty())
    }

    @Test
    fun search_categoryQueryRequestsOsmTagFilteredUrl() = kotlinx.coroutines.runBlocking {
        val urls = ArrayList<String>()
        val client = PhotonClient(get = { url -> urls += url; fixture })
        client.search("gas", near, limit = 15)
        assertEquals(1, urls.size)
        assertTrue(urls.single(), urls.single().contains("q=gas"))
        assertTrue(urls.single(), urls.single().contains("osm_tag=amenity%3Afuel"))
        assertTrue(urls.single(), urls.single().contains("limit=15"))
    }

    @Test
    fun search_shortQuery_returnsEmptyWithoutFetching() = kotlinx.coroutines.runBlocking {
        var calls = 0
        val client = PhotonClient(get = { calls++; fixture })
        assertTrue(client.search("a", near).isEmpty())
        assertTrue(client.search("   ", near).isEmpty())
        assertEquals(0, calls)
    }

    @Test
    fun search_success_returnsPlacesUpToLimit() = kotlinx.coroutines.runBlocking {
        val client = PhotonClient(get = { fixture })
        val places = client.search("sergines", near, limit = 2)
        assertEquals(2, places.size)
    }

    @Test
    fun search_networkFailure_returnsEmptyAndNeverThrows() = kotlinx.coroutines.runBlocking {
        val client = PhotonClient(get = { throw java.io.IOException("offline") })
        assertTrue(client.search("boulangerie", near).isEmpty())
    }
}
