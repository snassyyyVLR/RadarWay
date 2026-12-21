package com.radarway.app.nav

import com.radarway.app.core.LatLon
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceSearchTest {

    private val near = LatLon(48.3417, 3.2613)

    private val photonEmpty = """{"type":"FeatureCollection","features":[]}"""

    private val photonFixture = """
        {
          "type": "FeatureCollection",
          "features": [
            {
              "type": "Feature",
              "geometry": {"type": "Point", "coordinates": [3.2641, 48.3411]},
              "properties": {"osm_key": "place", "osm_value": "village", "name": "Sergines",
                             "postcode": "89140", "city": "Sergines", "country": "France"}
            }
          ]
        }
    """.trimIndent()

    private val nominatimFixture = """
        [
          {"lat": "48.3411", "lon": "3.2641", "name": "Sergines",
           "display_name": "Sergines, Yonne, France", "importance": 0.5,
           "category": "place", "type": "village",
           "address": {"village": "Sergines", "postcode": "89140"}}
        ]
    """.trimIndent()

    private val overpassEmpty = """{"elements":[]}"""

    private val overpassFixture = """
        {
          "elements": [
            {"type": "node", "lat": 48.341, "lon": 3.261,
             "tags": {"name": "Boulangerie Marie", "shop": "bakery"}}
          ]
        }
    """.trimIndent()

    private fun placeSearch(
        photon: PhotonClient,
        geocoding: GeocodingClient = GeocodingClient(get = { "[]" }),
        poi: OverpassPoiClient = OverpassPoiClient(fetch = { overpassEmpty }, endpoints = listOf("https://x")),
        retryDelayMs: Long = 0L
    ): PlaceSearch = PlaceSearch(photon, geocoding, poi, retryDelayMs = retryDelayMs)

    @Test
    fun emptyFirstAttempt_isRetriedAndPlaceIsReturned() {
        runBlocking {
            var photonCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                if (photonCalls == 1) photonEmpty else photonFixture
            })
            var geocodingCalls = 0
            val geocoding = GeocodingClient(get = {
                geocodingCalls++
                "[]"
            })

            val outcome = placeSearch(photon, geocoding).search("Sergines", near = null)

            assertEquals(2, photonCalls)
            assertEquals(2, geocodingCalls)
            assertTrue(outcome.places.any { it.name == "Sergines" })
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun allAttemptedSourcesEmptyOnBothAttempts_reportsAllSourcesFailed() {
        runBlocking {
            var photonCalls = 0
            var geocodingCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonEmpty
            })
            val geocoding = GeocodingClient(get = {
                geocodingCalls++
                "[]"
            })

            // near = null and no corridor: Overpass is skipped and must not count as failed.
            val outcome = placeSearch(photon, geocoding).search("Sergines", near = null)

            assertTrue(outcome.places.isEmpty())
            assertTrue(outcome.allSourcesFailed)
            assertFalse(outcome.anySourceSucceeded)
            assertEquals(2, photonCalls)
            assertEquals(2, geocodingCalls)
        }
    }

    @Test
    fun oneSourceSucceedsWhileAnotherKeepsFailing_returnsPlacesAndNotAllFailed() {
        runBlocking {
            var photonCalls = 0
            var geocodingCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonFixture
            })
            val geocoding = GeocodingClient(get = {
                geocodingCalls++
                throw IOException("HTTP 503")
            })

            val outcome = placeSearch(photon, geocoding).search("Sergines", near = null)

            assertEquals(1, photonCalls)
            assertEquals(2, geocodingCalls) // failing source is retried once
            assertTrue(outcome.places.any { it.name == "Sergines" })
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun sourceReturningResultsOnFirstAttempt_isNotCalledASecondTime() {
        runBlocking {
            var photonCalls = 0
            var geocodingCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonFixture
            })
            val geocoding = GeocodingClient(get = {
                geocodingCalls++
                nominatimFixture
            })

            val outcome = placeSearch(photon, geocoding).search("Sergines", near = null)

            assertEquals(1, photonCalls)
            assertEquals(1, geocodingCalls)
            assertEquals(listOf("Sergines"), outcome.places.map { it.name })
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun geocodingRetriedWhenEmpty_returnsNominatimPlaces() {
        runBlocking {
            var geocodingCalls = 0
            val photon = PhotonClient(get = { photonEmpty })
            val geocoding = GeocodingClient(get = {
                geocodingCalls++
                if (geocodingCalls == 1) "[]" else nominatimFixture
            })

            val outcome = placeSearch(photon, geocoding).search("Sergines", near = null)

            assertEquals(2, geocodingCalls)
            assertTrue(outcome.places.any { it.name == "Sergines" })
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun overpassRetriedWhenEmpty_returnsPoiPlaces() {
        runBlocking {
            var fetchCalls = 0
            val photon = PhotonClient(get = { photonEmpty })
            val geocoding = GeocodingClient(get = { "[]" })
            val poi = OverpassPoiClient(
                fetch = {
                    fetchCalls++
                    if (fetchCalls == 1) overpassEmpty else overpassFixture
                },
                endpoints = listOf("https://x")
            )

            val outcome = placeSearch(photon, geocoding, poi).search("boulangerie", near = near)

            assertEquals(2, fetchCalls)
            assertTrue(outcome.places.any { it.name == "Boulangerie Marie" })
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun shortQuery_callsNoSourceAndIsNotReportedAsFailure() {
        runBlocking {
            var photonCalls = 0
            var geocodingCalls = 0
            var fetchCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonFixture
            })
            val geocoding = GeocodingClient(get = {
                geocodingCalls++
                nominatimFixture
            })
            val poi = OverpassPoiClient(
                fetch = {
                    fetchCalls++
                    overpassFixture
                },
                endpoints = listOf("https://x")
            )

            val outcome = placeSearch(photon, geocoding, poi).search("S", near = near)

            assertEquals(0, photonCalls)
            assertEquals(0, geocodingCalls)
            assertEquals(0, fetchCalls)
            assertTrue(outcome.places.isEmpty())
            assertFalse(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun skippedSources_areNotRetriedOrCountedAsFailed() {
        runBlocking {
            var geocodingCalls = 0
            var fetchCalls = 0
            val photon = PhotonClient(get = { photonFixture })
            val geocoding = GeocodingClient(get = {
                geocodingCalls++
                "[]"
            })
            val poi = OverpassPoiClient(
                fetch = {
                    fetchCalls++
                    overpassFixture
                },
                endpoints = listOf("https://x")
            )

            // 2-character query: Nominatim is skipped (needs 3+ chars). No position or corridor:
            // Overpass is skipped too.
            val outcome = placeSearch(photon, geocoding, poi).search("Se", near = null)

            assertEquals(0, geocodingCalls)
            assertEquals(0, fetchCalls)
            assertEquals(1, outcome.places.size)
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }
}
