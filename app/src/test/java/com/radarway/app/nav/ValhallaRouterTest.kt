package com.radarway.app.nav

import com.radarway.app.core.LatLon
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Pure JVM tests for [ValhallaRouter]. The `post` lambda is always injected: no test touches the
 * network.
 */
class ValhallaRouterTest {

    // ---------------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------------

    private val drivingQuery = RouteQuery(
        origin = LatLon(48.8566, 2.3522),
        stops = listOf(LatLon(48.86, 2.34), LatLon(48.87, 2.33)),
        mode = TravelMode.DRIVING,
        avoidTolls = true,
        alternatives = 3
    )

    /** First leg: 4 vertices. */
    private val leg1 = listOf(
        LatLon(48.8566, 2.3522),
        LatLon(48.858, 2.348),
        LatLon(48.86, 2.34),
        LatLon(48.862, 2.337)
    )

    /** Second leg: 3 vertices, starting where [leg1] ends. */
    private val leg2 = listOf(
        LatLon(48.862, 2.337),
        LatLon(48.866, 2.334),
        LatLon(48.87, 2.33)
    )

    private val altShape = listOf(
        LatLon(48.8566, 2.3522),
        LatLon(48.857, 2.345),
        LatLon(48.87, 2.33)
    )

    private val leg1Shape: String = encodePolyline(leg1)
    private val leg2Shape: String = encodePolyline(leg2)

    /** One trip, one leg (4 vertices), two maneuvers; 12.5 km / 900 s, with tolls. */
    private val oneLegFixture: String = """
        {
          "trip": {
            "status": 0,
            "units": "kilometers",
            "summary": {"length": 12.5, "time": 900.0, "has_toll": true},
            "legs": [
              {
                "shape": ${jsonString(leg1Shape)},
                "summary": {"length": 12.5, "time": 900.0},
                "maneuvers": [
                  {
                    "type": 1,
                    "instruction": "Drive east on Main Street.",
                    "verbal_post_transition_instruction": "Drive east.",
                    "length": 5.0,
                    "time": 300.0,
                    "begin_shape_index": 0,
                    "street_names": ["Main Street"]
                  },
                  {
                    "type": 10,
                    "instruction": "Turn right onto Oak Avenue.",
                    "length": 7.5,
                    "time": 600.0,
                    "begin_shape_index": 2,
                    "street_names": []
                  }
                ]
              }
            ]
          }
        }
    """.trimIndent()

    /** One trip, two legs (4 + 3 vertices), maneuvers in each leg. */
    private val twoLegFixture: String = """
        {
          "trip": {
            "status": 0,
            "units": "kilometers",
            "summary": {"length": 8.0, "time": 600.0},
            "legs": [
              {
                "shape": ${jsonString(leg1Shape)},
                "summary": {"length": 5.0, "time": 360.0},
                "maneuvers": [
                  {"type": 1, "instruction": "Start.", "length": 2.0, "time": 120.0, "begin_shape_index": 0, "street_names": ["Rue A"]},
                  {"type": 4, "instruction": "Arrive at waypoint.", "length": 3.0, "time": 240.0, "begin_shape_index": 2}
                ]
              },
              {
                "shape": ${jsonString(leg2Shape)},
                "summary": {"length": 3.0, "time": 240.0},
                "maneuvers": [
                  {"type": 1, "instruction": "Continue.", "length": 1.0, "time": 80.0, "begin_shape_index": 0},
                  {"type": 4, "instruction": "Arrive at destination.", "length": 2.0, "time": 160.0, "begin_shape_index": 1}
                ]
              }
            ]
          }
        }
    """.trimIndent()

    // ---------------------------------------------------------------------------------------
    // buildRequestJson
    // ---------------------------------------------------------------------------------------

    @Test
    fun buildRequestJson_drivingWithAvoidTolls_locationsCostingAndAlternates() {
        val raw = ValhallaRouter().buildRequestJson(drivingQuery, shortest = false, useHighways = null)
        val json = JSONObject(raw)

        assertTrue(raw.contains("\"costing\":\"auto\""))
        assertTrue(raw.contains("\"use_tolls\""))
        assertEquals("auto", json.getString("costing"))

        val locations = json.getJSONArray("locations")
        assertEquals(3, locations.length())
        assertEquals(48.8566, locations.getJSONObject(0).getDouble("lat"), 1e-9)
        assertEquals(2.3522, locations.getJSONObject(0).getDouble("lon"), 1e-9)
        assertEquals(48.86, locations.getJSONObject(1).getDouble("lat"), 1e-9)
        assertEquals(2.34, locations.getJSONObject(1).getDouble("lon"), 1e-9)
        assertEquals(48.87, locations.getJSONObject(2).getDouble("lat"), 1e-9)
        assertEquals(2.33, locations.getJSONObject(2).getDouble("lon"), 1e-9)
        // Intermediate points are "break"; the destination needs no type.
        assertEquals("break", locations.getJSONObject(0).getString("type"))
        assertEquals("break", locations.getJSONObject(1).getString("type"))
        assertFalse(locations.getJSONObject(2).has("type"))

        assertEquals(3, json.getInt("alternates"))
        val directions = json.getJSONObject("directions_options")
        assertEquals("kilometers", directions.getString("units"))
        assertEquals("fr-FR", directions.getString("language"))

        val auto = json.getJSONObject("costing_options").getJSONObject("auto")
        assertEquals(0.0, auto.getDouble("use_tolls"), 0.0)
        assertFalse(auto.has("shortest"))
        assertFalse(auto.has("use_highways"))
    }

    @Test
    fun buildRequestJson_shortestAndHighwayFlags_onlyWhenRequested() {
        val router = ValhallaRouter()
        val noTollsQuery = drivingQuery.copy(avoidTolls = false)

        val plain = JSONObject(router.buildRequestJson(noTollsQuery, shortest = false, useHighways = null))
        assertFalse(plain.has("costing_options"))

        val shortest = JSONObject(router.buildRequestJson(noTollsQuery, shortest = true, useHighways = null))
        val shortestAuto = shortest.getJSONObject("costing_options").getJSONObject("auto")
        assertTrue(shortestAuto.getBoolean("shortest"))
        assertFalse(shortestAuto.has("use_highways"))
        assertFalse(shortestAuto.has("use_tolls"))

        val highways = JSONObject(router.buildRequestJson(noTollsQuery, shortest = false, useHighways = 0.35))
        val highwayAuto = highways.getJSONObject("costing_options").getJSONObject("auto")
        assertEquals(0.35, highwayAuto.getDouble("use_highways"), 1e-9)
        assertFalse(highwayAuto.has("shortest"))
        assertFalse(highwayAuto.has("use_tolls"))

        val both = JSONObject(router.buildRequestJson(drivingQuery, shortest = true, useHighways = 0.35))
        val bothAuto = both.getJSONObject("costing_options").getJSONObject("auto")
        assertTrue(bothAuto.getBoolean("shortest"))
        assertEquals(0.35, bothAuto.getDouble("use_highways"), 1e-9)
        assertEquals(0.0, bothAuto.getDouble("use_tolls"), 0.0)
    }

    @Test
    fun buildRequestJson_walking_usesPedestrianWithoutAlternatesOrCostingOptions() {
        val walking = drivingQuery.copy(mode = TravelMode.WALKING, avoidTolls = true, alternatives = 3)

        val json = JSONObject(ValhallaRouter().buildRequestJson(walking, shortest = true, useHighways = 0.35))

        assertEquals("pedestrian", json.getString("costing"))
        assertFalse(json.has("alternates"))
        assertFalse(json.has("costing_options"))
        assertEquals(3, json.getJSONArray("locations").length())
    }

    @Test
    fun buildRequestJson_zeroAlternatives_omitsAlternates() {
        val json = JSONObject(
            ValhallaRouter().buildRequestJson(drivingQuery.copy(alternatives = 0), shortest = false, useHighways = null)
        )

        assertFalse(json.has("alternates"))
    }

    @Test
    fun buildRequestJson_languageOverload_setsDirectionsLanguage() {
        val json = JSONObject(ValhallaRouter().buildRequestJson(drivingQuery, shortest = false, useHighways = null, language = "fr-FR"))

        assertEquals("fr-FR", json.getJSONObject("directions_options").getString("language"))
        assertEquals("kilometers", json.getJSONObject("directions_options").getString("units"))
    }

    @Test
    fun buildRequestJson_truckProfile_usesTruckCostingWithDimensions() {
        val router = ValhallaRouter()
        router.vehicle = com.radarway.app.core.VehicleProfile(
            type = com.radarway.app.core.VehicleType.TRUCK,
            heightM = 4.0, widthM = 2.55, lengthM = 12.0, weightT = 19.0, axleLoadT = 11.5,
            axleCount = 5, hazmat = true
        )
        val json = JSONObject(router.buildRequestJson(drivingQuery, shortest = true, useHighways = 0.35))

        assertEquals("truck", json.getString("costing"))
        val opts = json.getJSONObject("costing_options").getJSONObject("truck")
        assertEquals(4.0, opts.getDouble("height"), 1e-9)
        assertEquals(2.55, opts.getDouble("width"), 1e-9)
        assertEquals(12.0, opts.getDouble("length"), 1e-9)
        assertEquals(19.0, opts.getDouble("weight"), 1e-9)
        assertEquals(11.5, opts.getDouble("axle_load"), 1e-9)
        assertEquals(5, opts.getInt("axle_count"))
        assertTrue(opts.getBoolean("hazmat"))
        // The usual driving options live in the truck block as well.
        assertEquals(0.0, opts.getDouble("use_tolls"), 1e-9)
        assertTrue(opts.getBoolean("shortest"))
        assertEquals(0.35, opts.getDouble("use_highways"), 1e-9)
        assertFalse(json.getJSONObject("costing_options").has("auto"))
    }

    @Test
    fun buildRequestJson_vanAndTruckWithoutHazmat_omitsHazmatOption() {
        val router = ValhallaRouter()
        router.vehicle = com.radarway.app.core.VehicleProfile(
            type = com.radarway.app.core.VehicleType.VAN, heightM = 2.2, weightT = 3.5, hazmat = false
        )
        val json = JSONObject(router.buildRequestJson(drivingQuery.copy(avoidTolls = false), shortest = false, useHighways = null))

        assertEquals("truck", json.getString("costing"))
        val opts = json.getJSONObject("costing_options").getJSONObject("truck")
        assertEquals(2.2, opts.getDouble("height"), 1e-9)
        assertFalse(opts.has("hazmat"))
        assertFalse(opts.has("use_tolls"))
    }

    @Test
    fun buildRequestJson_busProfile_usesBusCostingWithoutDimensions() {
        val router = ValhallaRouter()
        router.vehicle = com.radarway.app.core.VehicleProfile(
            type = com.radarway.app.core.VehicleType.BUS, heightM = 3.2, weightT = 19.0
        )
        val json = JSONObject(router.buildRequestJson(drivingQuery, shortest = false, useHighways = null))

        assertEquals("bus", json.getString("costing"))
        val opts = json.getJSONObject("costing_options").getJSONObject("bus")
        assertFalse(opts.has("height"))
        assertFalse(opts.has("weight"))
        assertEquals(0.0, opts.getDouble("use_tolls"), 1e-9)
    }

    @Test
    fun buildRequestJson_carProfile_keepsAutoCosting() {
        val router = ValhallaRouter()
        router.vehicle = com.radarway.app.core.VehicleProfile(type = com.radarway.app.core.VehicleType.CAR)
        val json = JSONObject(router.buildRequestJson(drivingQuery, shortest = false, useHighways = null))

        assertEquals("auto", json.getString("costing"))
        assertTrue(json.getJSONObject("costing_options").has("auto"))
        assertFalse(json.getJSONObject("costing_options").has("truck"))
    }

    @Test
    fun buildRequestJson_walking_keepsPedestrianEvenWithTruckProfile() {
        val router = ValhallaRouter()
        router.vehicle = com.radarway.app.core.VehicleProfile(type = com.radarway.app.core.VehicleType.TRUCK)
        val walking = RouteQuery(
            origin = LatLon(48.8566, 2.3522),
            stops = listOf(LatLon(48.87, 2.33)),
            mode = TravelMode.WALKING,
            avoidTolls = true
        )
        val json = JSONObject(router.buildRequestJson(walking, shortest = false, useHighways = null))

        assertEquals("pedestrian", json.getString("costing"))
        assertFalse(json.has("costing_options"))
    }

    // ---------------------------------------------------------------------------------------
    // parseRouteResponse / parseTrip
    // ---------------------------------------------------------------------------------------

    @Test
    fun parseRouteResponse_singleLeg_fillsGeometryStepsAndSummary() {
        val candidates = ValhallaRouter.parseRouteResponse(oneLegFixture)

        assertEquals(1, candidates.size)
        val candidate = candidates[0]
        assertEquals("primary", candidate.label)
        assertEquals(leg1, candidate.geometry)
        assertEquals(12_500.0, candidate.distanceMeters, 1e-6)
        assertEquals(900.0, candidate.durationSeconds, 1e-9)
        assertTrue(candidate.hasTolls)

        assertEquals(2, candidate.steps.size)
        val first = candidate.steps[0]
        assertEquals("Drive east on Main Street.", first.instruction)
        assertEquals("Main Street", first.name)
        assertEquals(5_000.0, first.distanceMeters, 1e-6)
        assertEquals(300.0, first.durationSeconds, 1e-9)
        assertEquals(0, first.beginIndex)
        assertEquals(1, first.type)
        assertEquals("Drive east.", first.verbalInstruction)

        val second = candidate.steps[1]
        assertEquals("Turn right onto Oak Avenue.", second.instruction)
        assertEquals("", second.name)
        assertEquals(7_500.0, second.distanceMeters, 1e-6)
        assertEquals(600.0, second.durationSeconds, 1e-9)
        assertEquals(2, second.beginIndex)
        assertEquals(10, second.type)
        assertEquals("", second.verbalInstruction)
    }

    @Test
    fun parseRouteResponse_twoLegs_concatenatesGeometryAndOffsetsBeginIndex() {
        val candidates = ValhallaRouter.parseRouteResponse(twoLegFixture)

        assertEquals(1, candidates.size)
        val candidate = candidates[0]
        assertEquals(7, candidate.geometry.size)
        assertEquals(leg1 + leg2, candidate.geometry)
        // Second-leg maneuvers start after the 4 vertices of the first leg.
        assertEquals(listOf(0, 2, 4, 5), candidate.steps.map { it.beginIndex })
        assertTrue(candidate.steps.all { it.beginIndex in candidate.geometry.indices })
        assertEquals(8_000.0, candidate.distanceMeters, 1e-6)
        assertEquals(600.0, candidate.durationSeconds, 1e-9)
        assertEquals("Rue A", candidate.steps[0].name)
        assertEquals("", candidate.steps[1].name)
        assertFalse(candidate.hasTolls)
    }

    @Test
    fun parseRouteResponse_withAlternate_returnsPrimaryThenAlternate() {
        val fixture = """
            {
              "trip": ${tripJson(leg1, 12.5, 900.0)},
              "alternates": [
                {"trip": ${tripJson(altShape, 14.0, 840.0, hasToll = true)}}
              ]
            }
        """.trimIndent()

        val candidates = ValhallaRouter.parseRouteResponse(fixture)

        assertEquals(2, candidates.size)
        assertEquals(listOf("primary", "alternate"), candidates.map { it.label })
        assertEquals(leg1, candidates[0].geometry)
        assertEquals(altShape, candidates[1].geometry)
        assertEquals(14_000.0, candidates[1].distanceMeters, 1e-6)
        assertEquals(840.0, candidates[1].durationSeconds, 1e-9)
        assertTrue(candidates[1].hasTolls)
        assertFalse(candidates[0].hasTolls)
        assertEquals(12_500.0, candidates[0].distanceMeters, 1e-6)
    }

    @Test
    fun parseRouteResponse_errorAndGarbageBodies_returnEmpty() {
        assertTrue(
            ValhallaRouter.parseRouteResponse(
                """{"error_code": 442, "error": "No path could be found", "status_code": 400}"""
            ).isEmpty()
        )
        assertTrue(ValhallaRouter.parseRouteResponse("""{"error": "Something failed"}""").isEmpty())
        assertTrue(ValhallaRouter.parseRouteResponse("not json").isEmpty())
        assertTrue(ValhallaRouter.parseRouteResponse("").isEmpty())
        assertTrue(ValhallaRouter.parseRouteResponse("   ").isEmpty())
        assertTrue(ValhallaRouter.parseRouteResponse("[]").isEmpty())
        assertTrue(ValhallaRouter.parseRouteResponse("{}").isEmpty())
        assertTrue(ValhallaRouter.parseRouteResponse("""{"trip": {"status": 0, "legs": []}}""").isEmpty())
        // One decoded vertex is not a usable geometry.
        assertTrue(
            ValhallaRouter.parseRouteResponse(
                """{"trip": {"status": 0, "summary": {"length": 1.0, "time": 60.0}, "legs": [{"shape": "??", "maneuvers": []}]}}"""
            ).isEmpty()
        )
        // Undecodable shape -> no geometry -> skipped.
        assertTrue(
            ValhallaRouter.parseRouteResponse(
                """{"trip": {"status": 0, "legs": [{"shape": "abc", "maneuvers": []}]}}"""
            ).isEmpty()
        )
    }

    @Test
    fun parseTrip_distanceFallsBackToLegSummaries_thenToStepLengths() {
        val noTripSummary = """
            {"status": 0, "legs": [
              {"shape": ${jsonString(leg1Shape)}, "summary": {"length": 4.0, "time": 240.0},
               "maneuvers": [{"length": 4.0, "time": 240.0, "begin_shape_index": 0}]},
              {"shape": ${jsonString(leg2Shape)}, "summary": {"length": 1.5, "time": 90.0},
               "maneuvers": [{"length": 1.5, "time": 90.0, "begin_shape_index": 0}]}
            ]}
        """.trimIndent()
        val fromLegs = ValhallaRouter.parseTrip(JSONObject(noTripSummary))
        assertNotNull(fromLegs)
        assertEquals(5_500.0, fromLegs!!.distanceMeters, 1e-6)
        assertEquals(330.0, fromLegs.durationSeconds, 1e-9)
        assertEquals(7, fromLegs.geometry.size)
        assertEquals(4, fromLegs.steps[1].beginIndex)

        val noSummaries = """
            {"status": 0, "legs": [
              {"shape": ${jsonString(leg1Shape)},
               "maneuvers": [
                 {"length": 2.0, "time": 100.0, "begin_shape_index": 0},
                 {"length": 3.0, "time": 150.0, "begin_shape_index": 2}
               ]}
            ]}
        """.trimIndent()
        val fromSteps = ValhallaRouter.parseTrip(JSONObject(noSummaries))
        assertNotNull(fromSteps)
        assertEquals(5_000.0, fromSteps!!.distanceMeters, 1e-6)
        assertEquals(250.0, fromSteps.durationSeconds, 1e-9)
        assertEquals("", fromSteps.steps[0].instruction)
        assertEquals("", fromSteps.steps[0].name)
    }

    @Test
    fun parseTrip_nonZeroStatusOrMissingLegs_returnsNull() {
        val failed = """{"status": 1, "legs": [{"shape": ${jsonString(leg1Shape)}}]}"""
        val noLegs = """{"status": 0, "summary": {"length": 1.0, "time": 60.0}}"""

        assertNull(ValhallaRouter.parseTrip(JSONObject(failed)))
        assertNull(ValhallaRouter.parseTrip(JSONObject(noLegs)))
    }

    // ---------------------------------------------------------------------------------------
    // route()
    // ---------------------------------------------------------------------------------------

    @Test
    fun route_fakePost_returnsCandidatesAndMakesSecondRequestForDriving() {
        runBlocking {
            val extraFixture = """{"trip": ${tripJson(altShape, 14.0, 840.0)}}"""
            val bodies = ArrayList<String>()
            val router = ValhallaRouter(post = { url, body ->
                bodies += body
                assertEquals(ValhallaRouter.DEFAULT_ENDPOINT, url)
                if (bodies.size == 1) oneLegFixture else extraFixture
            })

            val candidates = router.route(drivingQuery)

            assertEquals(2, bodies.size)
            assertEquals(2, candidates.size)
            assertEquals("primary", candidates[0].label)
            assertEquals(leg1, candidates[0].geometry)
            assertEquals(altShape, candidates[1].geometry)

            val firstRequest = JSONObject(bodies[0])
            assertEquals("auto", firstRequest.getString("costing"))
            assertEquals(3, firstRequest.getInt("alternates"))
            val firstAuto = firstRequest.getJSONObject("costing_options").getJSONObject("auto")
            assertFalse(firstAuto.has("shortest"))
            assertFalse(firstAuto.has("use_highways"))
            assertEquals(0.0, firstAuto.getDouble("use_tolls"), 0.0)

            val secondRequest = JSONObject(bodies[1])
            assertEquals("auto", secondRequest.getString("costing"))
            val secondAuto = secondRequest.getJSONObject("costing_options").getJSONObject("auto")
            assertTrue(secondAuto.getBoolean("shortest"))
            assertEquals(0.35, secondAuto.getDouble("use_highways"), 1e-9)
        }
    }

    @Test
    fun route_fewerThanFourDistinctCandidates_mergesAndDedupesSecondRequest() {
        runBlocking {
            val secondShape = listOf(LatLon(48.8566, 2.3522), LatLon(48.86, 2.341), LatLon(48.87, 2.33))
            // The extra request repeats the primary candidate (same signature) plus one new route.
            val extraFixture = """
                {
                  "trip": ${tripJson(leg1, 12.5, 900.0, hasToll = true)},
                  "alternates": [{"trip": ${tripJson(secondShape, 15.0, 1000.0)}}]
                }
            """.trimIndent()
            var callCount = 0
            val router = ValhallaRouter(post = { _, _ ->
                callCount++
                if (callCount == 1) oneLegFixture else extraFixture
            })

            val candidates = router.route(drivingQuery)

            assertEquals(2, callCount)
            assertEquals(2, candidates.size)
            // Primary candidate first, then only the genuinely new candidate from the second request.
            assertEquals(leg1, candidates[0].geometry)
            assertEquals(12_500.0, candidates[0].distanceMeters, 1e-6)
            assertEquals(secondShape, candidates[1].geometry)
            assertEquals(15_000.0, candidates[1].distanceMeters, 1e-6)
            assertEquals(1, candidates.count { it.signature() == candidates[0].signature() })
        }
    }

    @Test
    fun route_fourDistinctCandidates_doesNotMakeSecondRequest() {
        runBlocking {
            val shape2 = listOf(LatLon(48.8566, 2.3522), LatLon(48.858, 2.345), LatLon(48.87, 2.33))
            val shape3 = listOf(LatLon(48.8566, 2.3522), LatLon(48.859, 2.343), LatLon(48.865, 2.335), LatLon(48.87, 2.33))
            val shape4 = listOf(LatLon(48.8566, 2.3522), LatLon(48.8575, 2.344), LatLon(48.87, 2.33))
            val fixture = """
                {
                  "trip": ${tripJson(leg1, 12.5, 900.0)},
                  "alternates": [
                    {"trip": ${tripJson(shape2, 13.0, 880.0)}},
                    {"trip": ${tripJson(shape3, 13.5, 870.0)}},
                    {"trip": ${tripJson(shape4, 14.0, 860.0)}}
                  ]
                }
            """.trimIndent()
            var callCount = 0
            val router = ValhallaRouter(post = { _, _ ->
                callCount++
                fixture
            })

            val candidates = router.route(drivingQuery)

            assertEquals(1, callCount)
            assertEquals(4, candidates.size)
            assertEquals(listOf("primary", "alternate", "alternate", "alternate"), candidates.map { it.label })
        }
    }

    @Test
    fun route_walking_makesOnlyOneRequestWithPedestrianCosting() {
        runBlocking {
            val bodies = ArrayList<String>()
            val router = ValhallaRouter(post = { _, body ->
                bodies += body
                oneLegFixture
            })

            val candidates = router.route(drivingQuery.copy(mode = TravelMode.WALKING))

            assertEquals(1, bodies.size)
            assertEquals(1, candidates.size)
            val request = JSONObject(bodies[0])
            assertEquals("pedestrian", request.getString("costing"))
            assertFalse(request.has("alternates"))
            assertFalse(request.has("costing_options"))
        }
    }

    @Test
    fun route_networkFailure_throwsRouteExceptionUnreachable() {
        runBlocking {
            val router = ValhallaRouter(post = { _, _ -> throw IOException("connection refused") })
            try {
                router.route(drivingQuery)
                fail("expected RouteException")
            } catch (e: RouteException) {
                // The message now carries the underlying cause in parentheses, e.g. "(connection refused)".
        org.junit.Assert.assertTrue(
            "unexpected message: ${e.message}",
            e.message!!.startsWith("Routing service unreachable")
        )
            }
        }
    }

    @Test
    fun route_errorBody_throwsRouteExceptionNoRoute() {
        runBlocking {
            val router = ValhallaRouter(post = { _, _ ->
                """{"error_code": 442, "error": "No path could be found", "status_code": 400}"""
            })
            try {
                router.route(drivingQuery)
                fail("expected RouteException")
            } catch (e: RouteException) {
                assertEquals("No route found", e.message)
            }
        }
    }

    @Test
    fun route_invalidQuery_throwsRouteExceptionInvalidRequest() {
        runBlocking {
            var called = false
            val router = ValhallaRouter(post = { _, _ ->
                called = true
                oneLegFixture
            })
            val invalidQueries = listOf(
                drivingQuery.copy(stops = emptyList()),
                drivingQuery.copy(origin = LatLon(Double.NaN, 2.35)),
                drivingQuery.copy(stops = listOf(LatLon(48.86, Double.POSITIVE_INFINITY)))
            )
            for (query in invalidQueries) {
                try {
                    router.route(query)
                    fail("expected RouteException for $query")
                } catch (e: RouteException) {
                    assertEquals("Invalid route request", e.message)
                }
            }
            assertFalse("invalid queries must not reach the network", called)
        }
    }

    @Test
    fun route_secondRequestFails_returnsPrimaryCandidates() {
        runBlocking {
            var callCount = 0
            val router = ValhallaRouter(post = { _, _ ->
                callCount++
                if (callCount == 1) oneLegFixture else throw IOException("timeout")
            })

            val candidates = router.route(drivingQuery)

            assertEquals(2, callCount)
            assertEquals(1, candidates.size)
            assertEquals(leg1, candidates[0].geometry)
        }
    }

    @Test
    fun route_secondRequestErrorBody_returnsPrimaryCandidates() {
        runBlocking {
            var callCount = 0
            val router = ValhallaRouter(post = { _, _ ->
                callCount++
                if (callCount == 1) oneLegFixture else """{"error_code": 171, "error": "No path"}"""
            })

            val candidates = router.route(drivingQuery)

            assertEquals(2, callCount)
            assertEquals(1, candidates.size)
            assertEquals(leg1, candidates[0].geometry)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Helpers: independent JSON / polyline builders for the fixtures
    // ---------------------------------------------------------------------------------------

    private fun tripJson(
        points: List<LatLon>,
        lengthKm: Double,
        timeSec: Double,
        hasToll: Boolean = false
    ): String {
        val shape = jsonString(encodePolyline(points))
        return """{"status": 0, "units": "kilometers", "summary": {"length": $lengthKm, "time": $timeSec, "has_toll": $hasToll}, "legs": [{"shape": $shape, "summary": {"length": $lengthKm, "time": $timeSec}, "maneuvers": [{"type": 1, "instruction": "Continue.", "length": $lengthKm, "time": $timeSec, "begin_shape_index": 0, "street_names": ["Road"]}]}]}"""
    }

    /** Reference polyline-6 encoder for the fixtures (Google algorithm). */
    private fun encodePolyline(points: List<LatLon>): String {
        val out = StringBuilder()
        var prevLat = 0L
        var prevLon = 0L
        for (point in points) {
            val lat = Math.round(point.lat * 1_000_000.0)
            val lon = Math.round(point.lon * 1_000_000.0)
            appendValue(out, lat - prevLat)
            appendValue(out, lon - prevLon)
            prevLat = lat
            prevLon = lon
        }
        return out.toString()
    }

    private fun appendValue(out: StringBuilder, delta: Long) {
        var value = if (delta < 0) (delta shl 1).inv() else delta shl 1
        while (value >= 0x20) {
            out.append((((value and 0x1f) or 0x20) + 63).toInt().toChar())
            value = value shr 5
        }
        out.append((value + 63).toInt().toChar())
    }

    // ---------------------------------------------------------------------------------------
    // Time-dependent routing (date_time) + self-hosted endpoint with public fallback
    // ---------------------------------------------------------------------------------------

    @Test
    fun buildRequestJson_drivingWithDepartAt_addsDateTimeType1() {
        val json = JSONObject(
            ValhallaRouter().buildRequestJson(
                drivingQuery,
                shortest = false,
                useHighways = null,
                departAt = "2026-12-22T09:15"
            )
        )
        val dateTime = json.getJSONObject("date_time")
        assertEquals(1, dateTime.getInt("type"))
        assertEquals("2026-12-22T09:15", dateTime.getString("value"))
    }

    @Test
    fun buildRequestJson_withoutDepartAt_omitsDateTime() {
        val driving = JSONObject(ValhallaRouter().buildRequestJson(drivingQuery, shortest = false, useHighways = null))
        assertFalse(driving.has("date_time"))
        val walking = drivingQuery.copy(mode = TravelMode.WALKING, avoidTolls = true, alternatives = 0)
        val walk = JSONObject(
            ValhallaRouter().buildRequestJson(walking, shortest = false, useHighways = null, departAt = "2026-12-22T09:15")
        )
        assertFalse("walking requests never carry date_time", walk.has("date_time"))
    }

    @Test
    fun localDepartNow_formatsLocalIsoMinute() {
        val text = ValhallaRouter().localDepartNow(0L)
        assertTrue("unexpected format: $text", Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}").matches(text))
    }

    @Test
    fun route_drivingRequest_carriesDateTime() {
        runBlocking {
            val bodies = ArrayList<String>()
            val router = ValhallaRouter(post = { _, body ->
                bodies += body
                oneLegFixture
            })
            router.route(drivingQuery)
            val first = JSONObject(bodies.first())
            assertTrue("date_time missing in driving request", first.has("date_time"))
            assertEquals(1, first.getJSONObject("date_time").getInt("type"))
        }
    }

    @Test
    fun route_selfHostedUnreachable_fallsBackToPublicEndpoint() {
        runBlocking {
            val urls = ArrayList<String>()
            val router = ValhallaRouter(post = { url, _ ->
                urls += url
                if (url == ValhallaRouter.DEFAULT_ENDPOINT) throw IOException("self-hosted unreachable")
                oneLegFixture
            })
            val candidates = router.route(drivingQuery)
            assertTrue(candidates.isNotEmpty())
            assertEquals(ValhallaRouter.DEFAULT_ENDPOINT, urls.first())
            assertTrue("fallback endpoint not tried: $urls", urls.contains(ValhallaRouter.FALLBACK_ENDPOINT))
        }
    }

    @Test
    fun route_trafficAwareOff_omitsDateTime() {
        runBlocking {
            val bodies = ArrayList<String>()
            val router = ValhallaRouter(post = { _, body ->
                bodies += body
                oneLegFixture
            })
            router.trafficAware = false
            router.route(drivingQuery)
            val first = JSONObject(bodies.first())
            assertFalse("date_time must be omitted when traffic-aware routing is off", first.has("date_time"))
        }
    }

    @Test
    fun defaultEndpoint_isTheSelfHostedValhalla() {
        assertEquals("https://valhalla.snassyyy.eu/route", ValhallaRouter.DEFAULT_ENDPOINT)
        assertEquals("https://valhalla1.openstreetmap.de/route", ValhallaRouter.FALLBACK_ENDPOINT)
    }

    /** Escapes the two characters that encoded polylines can contain and JSON cannot carry raw. */
    private fun jsonString(value: String): String = buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                else -> append(ch)
            }
        }
        append('"')
    }
}
