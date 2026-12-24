package com.radarway.app.data

import com.radarway.app.core.FuelType
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** URL building, input clamping, probe sampling and merged results of [FuelPriceClient]. */
class FuelPriceClientTest {

    private val origin = LatLon(48.85, 2.35)

    /** Point [km] kilometres due north of [origin] (exact great-circle distance). */
    private fun north(km: Double): LatLon = Geo.destination(origin, 0.0, km * 1000.0)

    // ---------------------------------------------------------------------------------------
    // recordsUrl
    // ---------------------------------------------------------------------------------------

    @Test
    fun recordsUrl_encodes_where_and_select() {
        val client = FuelPriceClient { error("network must not be used for URL tests") }
        val url = client.recordsUrl(48.85, 2.35, 10.0, 100)
        assertTrue(
            url.startsWith(
                "https://data.economie.gouv.fr/api/explore/v2.1/catalog/datasets/" +
                    "prix-des-carburants-en-france-flux-instantane-v2/records?"
            )
        )
        assertTrue(
            "where clause: $url",
            url.contains("where=within_distance%28geom%2C%20geom%27POINT%282.350000%2048.850000%29%27%2C%2010km%29")
        )
        assertTrue(
            "select clause: $url",
            url.contains(
                "select=id%2Cgeom%2Clatitude%2Clongitude%2Cadresse%2Cville%2Ccp%2C" +
                    "gazole_prix%2Csp95_prix%2Csp98_prix%2Ce10_prix%2Ce85_prix%2Cgplc_prix"
            )
        )
        assertTrue(url.endsWith("&limit=100"))
        assertFalse("spaces must be encoded as %20, not '+': $url", url.contains("+"))
    }

    @Test
    fun recordsUrl_formats_fractional_radius_negative_lon_and_limit() {
        val client = FuelPriceClient { error("network must not be used for URL tests") }
        val url = client.recordsUrl(48.85, 2.35, 15.5, 25)
        assertTrue(url.contains("POINT%282.350000%2048.850000%29%27%2C%2015.5km%29"))
        assertTrue(url.endsWith("&limit=25"))

        val south = client.recordsUrl(43.2965, -5.3698, 0.5, 1)
        assertTrue(
            south.contains("within_distance%28geom%2C%20geom%27POINT%28-5.369800%2043.296500%29%27%2C%200.5km%29")
        )
        assertTrue(south.endsWith("&limit=1"))
    }

    // ---------------------------------------------------------------------------------------
    // nearby
    // ---------------------------------------------------------------------------------------

    @Test
    fun nearby_parses_stations_and_drops_duplicate_ids() = runBlocking {
        var requested = ""
        val client = FuelPriceClient { url ->
            requested = url
            """
            {"total_count":3,"results":[
              {"id":92230008,"geom":{"lon":2.3044,"lat":48.9327},"adresse":"192 Avenue Louis Roche","ville":"Gennevilliers","cp":"92230","gazole_prix":1.999,"sp95_prix":1.999},
              {"id":75001,"geom":{"lon":2.3522,"lat":48.8567},"adresse":"1 Rue de Rivoli","ville":"Paris","cp":"75001","gazole_prix":1.879},
              {"id":92230008,"geom":{"lon":2.0,"lat":48.0},"gazole_prix":1.111}
            ]}
            """.trimIndent()
        }
        val stations = client.nearby(48.85, 2.35)
        assertEquals(2, stations.size)
        assertEquals(listOf("92230008", "75001"), stations.map { it.id })
        assertEquals(1.999, stations[0].price(FuelType.GAZOLE)!!, 1e-9)
        assertEquals("Gennevilliers", stations[0].city)
        assertTrue(requested.contains("POINT%282.350000%2048.850000%29%27%2C%2010km%29"))
        assertTrue(requested.endsWith("&limit=100"))
    }

    @Test
    fun nearby_clamps_radius_and_limit() = runBlocking {
        val urls = ArrayList<String>()
        val client = FuelPriceClient { url ->
            urls += url
            """{"results":[]}"""
        }
        client.nearby(48.85, 2.35, radiusKm = 999.0, limit = 500)
        assertTrue(urls.last().contains("%2C%2050km%29"))
        assertTrue(urls.last().endsWith("&limit=100"))

        client.nearby(48.85, 2.35, radiusKm = 0.01, limit = 0)
        assertTrue(urls.last().contains("%2C%200.5km%29"))
        assertTrue(urls.last().endsWith("&limit=1"))

        client.nearby(48.85, 2.35, radiusKm = Double.NaN, limit = 10)
        assertTrue(urls.last().contains("%2C%2010km%29"))
        assertTrue(urls.last().endsWith("&limit=10"))

        assertEquals(3, urls.size)
    }

    @Test
    fun nearby_rejects_invalid_coordinates_without_fetching() = runBlocking {
        var called = false
        val client = FuelPriceClient { called = true; """{"results":[]}""" }
        assertTrue(client.nearby(Double.NaN, 2.35).isEmpty())
        assertTrue(client.nearby(48.85, Double.POSITIVE_INFINITY).isEmpty())
        assertTrue(client.nearby(95.0, 2.35).isEmpty())
        assertTrue(client.nearby(-90.5, 2.35).isEmpty())
        assertTrue(client.nearby(48.85, 181.0).isEmpty())
        assertFalse("fetch must not run for invalid coordinates", called)
    }

    @Test
    fun nearby_returns_empty_on_fetch_failure_or_garbage() = runBlocking {
        assertTrue(FuelPriceClient { throw IOException("offline") }.nearby(48.85, 2.35).isEmpty())
        assertTrue(FuelPriceClient { "<html>error</html>" }.nearby(48.85, 2.35).isEmpty())
        assertTrue(FuelPriceClient { "" }.nearby(48.85, 2.35).isEmpty())
        assertTrue(FuelPriceClient { """{"results":[]}""" }.nearby(48.85, 2.35).isEmpty())
    }

    @Test
    fun nearby_rethrows_cancellation() {
        var cancelled = false
        try {
            runBlocking {
                FuelPriceClient { throw CancellationException("cancelled") }.nearby(48.85, 2.35)
            }
        } catch (e: CancellationException) {
            cancelled = true
        }
        assertTrue("CancellationException must propagate", cancelled)
    }

    // ---------------------------------------------------------------------------------------
    // alongRoute (client)
    // ---------------------------------------------------------------------------------------

    @Test
    fun alongRoute_probes_sampled_points_and_merges_by_id() = runBlocking {
        val calls = ArrayList<String>()
        val client = FuelPriceClient { url ->
            calls += url
            val coords = url.substringAfter("POINT%28").substringBefore("%29")
            val (lon, lat) = coords.split("%20")
            """{"total_count":2,"results":[
                {"id":9000,"geom":{"lat":48.85,"lon":2.35},"gazole_prix":1.90},
                {"id":"p-$lat-$lon","geom":{"lat":$lat,"lon":$lon},"gazole_prix":1.85}
            ]}"""
        }
        val destination = north(50.0)
        val stations = client.alongRoute(listOf(origin, destination))

        // 50 km at the default 25 km step → probes at 0, 25 and 50 km.
        assertEquals(3, calls.size)
        // Three probe-unique stations plus the shared 9000, kept once although every probe returns it.
        assertEquals(4, stations.size)
        assertEquals(4, stations.map { it.id }.distinct().size)
        assertEquals(1, stations.count { it.id == "9000" })

        // Radius: (3000 + 25000 / 2) / 1000 = 15.5 km, limit 100.
        assertTrue(
            calls.any {
                it.contains("within_distance%28geom%2C%20geom%27POINT%282.350000%2048.850000%29%27%2C%2015.5km%29")
            }
        )
        val lastLat = String.format(Locale.ROOT, "%.6f", destination.lat)
        assertTrue(calls.any { it.contains("POINT%282.350000%20$lastLat%29") })
        assertTrue(calls.all { it.endsWith("&limit=100") })
    }

    @Test
    fun alongRoute_grows_the_step_on_long_routes_and_caps_probes() = runBlocking {
        val calls = ArrayList<String>()
        val client = FuelPriceClient { url ->
            calls += url
            """{"results":[]}"""
        }
        client.alongRoute(listOf(origin, north(390.0)))

        // 390 km at 25 km step would need 17 points; capped to 14 probes spread evenly
        // (13 gaps of 30 km) → probe radius (3000 + 30000 / 2) / 1000 = 18 km.
        assertEquals(14, calls.size)
        assertEquals(14, calls.distinct().size)
        assertTrue("radius not grown: ${calls.first()}", calls.all { it.contains("%27%2C%2018km%29") })
        assertTrue(calls.any { it.contains("POINT%282.350000%2048.850000%29") })
    }

    @Test
    fun alongRoute_counts_a_failed_probe_as_empty() = runBlocking {
        val destination = north(50.0)
        val midLat = String.format(Locale.ROOT, "%.6f", origin.lat + (destination.lat - origin.lat) * 0.5)
        var calls = 0
        val client = FuelPriceClient { url ->
            calls++
            if (url.contains("POINT%282.350000%20$midLat%29")) throw IOException("probe failed")
            val coords = url.substringAfter("POINT%28").substringBefore("%29")
            val (lon, lat) = coords.split("%20")
            """{"results":[{"id":"p-$lat-$lon","geom":{"lat":$lat,"lon":$lon},"gazole_prix":1.85}]}"""
        }
        val stations = client.alongRoute(listOf(origin, destination))
        assertEquals(3, calls)
        assertEquals(2, stations.size)
        assertTrue(stations.none { it.id == "p-$midLat-2.350000" })
        assertTrue(stations.any { it.id == "p-48.850000-2.350000" })
        val endLat = String.format(Locale.ROOT, "%.6f", destination.lat)
        assertTrue(stations.any { it.id == "p-$endLat-2.350000" })

        // Every probe failing still yields an empty list.
        val offline = FuelPriceClient { throw IOException("offline") }
        assertTrue(offline.alongRoute(listOf(origin, destination)).isEmpty())
    }

    @Test
    fun alongRoute_respects_max_samples() = runBlocking {
        val calls = ArrayList<String>()
        val client = FuelPriceClient { url ->
            calls += url
            """{"results":[]}"""
        }
        client.alongRoute(listOf(origin, north(200.0)), maxSamples = 4)
        assertEquals(4, calls.size)
        assertTrue(calls.all { it.endsWith("&limit=100") })
    }

    @Test
    fun alongRoute_returns_empty_for_short_geometry_without_fetching() = runBlocking {
        var calls = 0
        val client = FuelPriceClient {
            calls++
            """{"results":[]}"""
        }
        assertTrue(client.alongRoute(emptyList()).isEmpty())
        assertTrue(client.alongRoute(listOf(origin)).isEmpty())
        assertEquals(0, calls)

        // A zero-length route still probes its single point once.
        assertTrue(client.alongRoute(listOf(origin, origin)).isEmpty())
        assertEquals(1, calls)
    }

    // ---------------------------------------------------------------------------------------
    // samplePoints
    // ---------------------------------------------------------------------------------------

    @Test
    fun samplePoints_walks_a_straight_line_at_the_step() {
        val destination = north(50.0)
        val points = FuelPriceClient.samplePoints(listOf(origin, destination), 25_000.0, 14)
        assertEquals(3, points.size)
        assertEquals(origin, points[0])
        assertEquals(destination, points[2])
        assertEquals(25_000.0, Geo.distanceMeters(points[0], points[1]), 0.5)
        assertEquals(25_000.0, Geo.distanceMeters(points[1], points[2]), 0.5)
        assertEquals(north(25.0).lat, points[1].lat, 1e-6)
    }

    @Test
    fun samplePoints_grows_the_step_and_never_exceeds_max_samples() {
        val far = north(390.0)
        val capped = FuelPriceClient.samplePoints(listOf(origin, far), 25_000.0, 14)
        assertEquals(14, capped.size)
        assertEquals(origin, capped.first())
        assertEquals(far, capped.last())
        for (i in 1 until capped.size) {
            assertEquals(30_000.0, Geo.distanceMeters(capped[i - 1], capped[i]), 1.0)
        }

        // 100 km with a 1 km step and a 5-sample cap: spread over 4 gaps of 25 km.
        val tiny = FuelPriceClient.samplePoints(listOf(origin, north(100.0)), 1_000.0, 5)
        assertEquals(5, tiny.size)
        assertEquals(origin, tiny.first())
        assertEquals(north(100.0), tiny.last())
        assertEquals(25_000.0, Geo.distanceMeters(tiny[0], tiny[1]), 1.0)
    }

    @Test
    fun samplePoints_always_ends_on_the_last_point() {
        val destination = north(60.0)
        // 60 km at a 25 km step: 0, 25, 50 and the destination at 60 km.
        val walked = FuelPriceClient.samplePoints(listOf(origin, destination), 25_000.0, 14)
        assertEquals(4, walked.size)
        assertEquals(origin, walked.first())
        assertEquals(destination, walked.last())
        assertEquals(25_000.0, Geo.distanceMeters(walked[0], walked[1]), 1.0)
        assertEquals(25_000.0, Geo.distanceMeters(walked[1], walked[2]), 1.0)
        assertEquals(10_000.0, Geo.distanceMeters(walked[2], walked[3]), 1.0)
    }

    @Test
    fun samplePoints_handles_edge_inputs() {
        val destination = north(60.0)
        assertTrue(FuelPriceClient.samplePoints(emptyList(), 25_000.0, 14).isEmpty())
        assertTrue(FuelPriceClient.samplePoints(listOf(origin), 25_000.0, 14).isEmpty())
        assertTrue(FuelPriceClient.samplePoints(listOf(origin, destination), 25_000.0, 0).isEmpty())
        assertEquals(listOf(origin), FuelPriceClient.samplePoints(listOf(origin, destination), 25_000.0, 1))
        assertEquals(listOf(origin), FuelPriceClient.samplePoints(listOf(origin, origin), 25_000.0, 14))
        assertEquals(listOf(origin, destination), FuelPriceClient.samplePoints(listOf(origin, destination), 25_000.0, 2))
    }

    @Test
    fun samplePoints_interpolates_across_polyline_vertices() {
        val route = listOf(LatLon(48.85, 2.30), LatLon(48.85, 2.40), LatLon(48.95, 2.40))
        val firstSeg = Geo.distanceMeters(route[0], route[1])
        val secondSeg = Geo.distanceMeters(route[1], route[2])
        val total = firstSeg + secondSeg
        assertEquals(18_430.0, total, 30.0)

        val points = FuelPriceClient.samplePoints(route, 10_000.0, 14)
        assertEquals(3, points.size)
        assertEquals(route[0], points[0])
        assertEquals(route[2], points[2])
        // The 10 km sample is (10 km - firstSeg) into the north-bound second segment.
        val t = (10_000.0 - firstSeg) / secondSeg
        assertEquals(48.85 + 0.10 * t, points[1].lat, 1e-4)
        assertEquals(2.40, points[1].lon, 1e-6)
    }
}
