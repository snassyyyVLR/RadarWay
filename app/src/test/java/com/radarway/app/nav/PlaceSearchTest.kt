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

    private fun placeSearch(
        photon: PhotonClient,
        geocoding: GeocodingClient = GeocodingClient(get = { "[]" }),
        index: PoiIndex = NoPoiIndex,
        retryDelayMs: Long = 0L
    ): PlaceSearch = PlaceSearch(photon, geocoding, index, retryDelayMs = retryDelayMs)

    private fun fuelPlace(name: String, lat: Double, lon: Double): Place = Place(
        name = name,
        displayName = "$name, Station service",
        lat = lat,
        lon = lon,
        kind = PlaceKind.POI
    )

    /** Records every call; returns [places] (or [byFilter] when a name filter is given). */
    private class FakeIndex(
        private val places: List<Place>,
        private val byFilter: Map<String, List<Place>> = emptyMap(),
        private val available: Boolean = true,
        private val byName: List<Place> = emptyList(),
        /** When set, both category queries throw it (a broken index, e.g. missing SQLite rtree). */
        private val failWith: Throwable? = null
    ) : PoiIndex {
        val categoryCalls = ArrayList<Triple<List<String>, LatLon, String?>>()
        val alongCalls = ArrayList<Triple<List<String>, List<LatLon>, String?>>()
        val nameCalls = ArrayList<String>()

        override suspend fun queryCategory(
            categoryIds: List<String>,
            near: LatLon,
            radiusMeters: Double,
            nameFilter: String?,
            limit: Int
        ): List<Place> {
            categoryCalls += Triple(categoryIds, near, nameFilter)
            failWith?.let { throw it }
            return byFilter[nameFilter] ?: if (nameFilter == null) places else emptyList()
        }

        override suspend fun queryCategoryAlong(
            categoryIds: List<String>,
            corridor: List<LatLon>,
            radiusMeters: Double,
            nameFilter: String?,
            limit: Int
        ): List<Place> {
            alongCalls += Triple(categoryIds, corridor, nameFilter)
            failWith?.let { throw it }
            return byFilter[nameFilter] ?: if (nameFilter == null) places else emptyList()
        }

        override suspend fun searchByName(
            text: String,
            near: LatLon,
            radiusMeters: Double,
            limit: Int
        ): List<Place> {
            nameCalls += text
            return byName
        }

        override fun status(): PoiIndexStatus =
            if (available) PoiIndexStatus(available = true, dataDate = "2026-12-22", poiCount = 1)
            else PoiIndexStatus()
    }

    // -- remote path (unchanged behaviour) ---------------------------------------------------------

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
    fun shortQuery_callsNoSourceAndIsNotReportedAsFailure() {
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
            val index = FakeIndex(listOf(fuelPlace("Total", 48.34, 3.26)))

            val outcome = placeSearch(photon, geocoding, index).search("S", near = near)

            assertEquals(0, photonCalls)
            assertEquals(0, geocodingCalls)
            assertTrue(index.categoryCalls.isEmpty())
            assertTrue(outcome.places.isEmpty())
            assertFalse(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun skippedSources_areNotRetriedOrCountedAsFailed() {
        runBlocking {
            var geocodingCalls = 0
            val photon = PhotonClient(get = { photonFixture })
            val geocoding = GeocodingClient(get = {
                geocodingCalls++
                "[]"
            })

            // 2-character query: Nominatim is skipped (needs 3+ chars).
            val outcome = placeSearch(photon, geocoding).search("Se", near = null)

            assertEquals(0, geocodingCalls)
            assertEquals(1, outcome.places.size)
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun categoryWithoutIndex_goesThroughPhoton() {
        runBlocking {
            var photonCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonFixture
            })
            val outcome = placeSearch(photon, index = NoPoiIndex).search("boulangerie", near = near)

            assertEquals(1, photonCalls)
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    // -- on-device index path -----------------------------------------------------------------------

    @Test
    fun categoryWithIndex_isAnsweredLocallyWithoutAnyNetworkCall() {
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
            val index = FakeIndex(
                listOf(
                    fuelPlace("Total", 48.3425, 3.2600),
                    fuelPlace("Intermarché", 48.3500, 3.2800)
                )
            )

            val outcome = placeSearch(photon, geocoding, index).search("station service", near = near)

            assertEquals(0, photonCalls)
            assertEquals(0, geocodingCalls)
            assertEquals(1, index.categoryCalls.size)
            assertEquals(listOf("fuel"), index.categoryCalls[0].first)
            assertEquals(near, index.categoryCalls[0].second)
            assertEquals(null, index.categoryCalls[0].third)
            assertEquals(2, outcome.places.size)
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun categoryWithIndexEmpty_succeedsWithoutPhotonWhenPhotonAlsoEmpty() {
        runBlocking {
            var photonCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonEmpty
            })
            val index = FakeIndex(emptyList())

            val outcome = placeSearch(photon, index = index).search("station service", near = near)

            assertEquals(1, index.categoryCalls.size)
            assertEquals(2, photonCalls) // Photon fallback, retried once
            assertTrue(outcome.places.isEmpty())
            assertTrue(outcome.anySourceSucceeded) // the index answered: "nothing found", not "failed"
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun categoryWithResidualNameFilter_dropsTheFilterWhenItMatchesNothing() {
        runBlocking {
            val photon = PhotonClient(get = { photonEmpty })
            val index = FakeIndex(
                places = listOf(fuelPlace("Total", 48.3425, 3.2600)),
                byFilter = mapOf("marie" to emptyList())
            )

            val outcome = placeSearch(photon, index = index).search("boulangerie Marie", near = near)

            assertEquals(2, index.categoryCalls.size)
            assertEquals("marie", index.categoryCalls[0].third)
            assertEquals(null, index.categoryCalls[1].third)
            assertEquals(listOf("bakery"), index.categoryCalls[1].first)
            assertEquals(1, outcome.places.size)
        }
    }

    @Test
    fun locationHint_isResolvedWithOnePhotonCallAndUsedAsIndexCentre() {
        runBlocking {
            var photonCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonFixture
            })
            val index = FakeIndex(listOf(fuelPlace("Total", 48.3425, 3.2600)))

            val outcome = placeSearch(photon, index = index).search("station service près de Sergines", near = null)

            assertEquals(1, photonCalls)
            assertEquals(1, index.categoryCalls.size)
            assertEquals(LatLon(48.3411, 3.2641), index.categoryCalls[0].second)
            assertEquals(1, outcome.places.size)
        }
    }

    @Test
    fun categoryWithCorridor_usesTheAlongRouteQuery() {
        runBlocking {
            var photonCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonFixture
            })
            val index = FakeIndex(listOf(fuelPlace("Total", 48.3425, 3.2600)))
            val corridor = listOf(LatLon(48.30, 3.20), LatLon(48.36, 3.30))

            val outcome = placeSearch(photon, index = index).search("station service", near = near, corridor = corridor)

            assertEquals(0, photonCalls)
            assertEquals(0, index.categoryCalls.size)
            assertEquals(1, index.alongCalls.size)
            assertEquals(listOf("fuel"), index.alongCalls[0].first)
            assertEquals(corridor, index.alongCalls[0].second)
            assertEquals(1, outcome.places.size)
        }
    }

    @Test
    fun failingIndexOnCorridorQuery_fallsBackToPhotonInsteadOfSurfacingTheError() {
        runBlocking {
            var photonCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonFixture
            })
            val index = FakeIndex(
                emptyList(),
                failWith = IllegalStateException("no such module: rtree (code 1 SQLITE_ERROR)")
            )
            val corridor = listOf(LatLon(48.30, 3.20), LatLon(48.36, 3.30))

            val outcome = placeSearch(photon, index = index).search("station service", near = near, corridor = corridor)

            assertEquals(1, index.alongCalls.size)
            assertEquals(0, index.categoryCalls.size)
            assertEquals(1, photonCalls)
            assertTrue(outcome.places.any { it.name == "Sergines" })
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }

    @Test
    fun failingIndexOnCategoryQuery_retriesWithoutNameFilterThenFallsBack() {
        runBlocking {
            var photonCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonEmpty
            })
            val index = FakeIndex(
                emptyList(),
                failWith = IllegalStateException("no such module: rtree (code 1 SQLITE_ERROR)")
            )
            val outcome = placeSearch(photon, index = index).search("boulangerie Marie", near = near)

            assertEquals(1, index.categoryCalls.size)
            assertTrue(outcome.places.isEmpty())
            assertTrue(photonCalls >= 1)
            // The index did not answer and Photon returned nothing: reported as a failure, not
            // as "nothing found".
            assertFalse(outcome.anySourceSucceeded)
            assertTrue(outcome.allSourcesFailed)
        }
    }

    @Test
    fun namedQuery_neverTouchesTheIndex() {
        runBlocking {
            var photonCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonFixture
            })
            val index = FakeIndex(listOf(fuelPlace("Total", 48.3425, 3.2600)))

            val outcome = placeSearch(photon, index = index).search("Sergines", near = near)

            assertEquals(1, photonCalls)
            assertTrue(index.categoryCalls.isEmpty())
            assertTrue(index.alongCalls.isEmpty())
            assertTrue(outcome.places.any { it.name == "Sergines" })
        }
    }

    @Test
    fun unavailableIndex_fallsBackToTheRemotePath() {
        runBlocking {
            var photonCalls = 0
            var geocodingCalls = 0
            val photon = PhotonClient(get = {
                photonCalls++
                photonFixture
            })
            val geocoding = GeocodingClient(get = {
                geocodingCalls++
                "[]"
            })
            val index = FakeIndex(listOf(fuelPlace("Total", 48.3425, 3.2600)), available = false)

            val outcome = placeSearch(photon, geocoding, index).search("station service", near = near)

            assertTrue(index.categoryCalls.isEmpty())
            assertEquals(1, photonCalls)
            assertEquals(2, geocodingCalls) // empty first attempt is retried once
            assertTrue(outcome.anySourceSucceeded)
            assertFalse(outcome.allSourcesFailed)
        }
    }
}
