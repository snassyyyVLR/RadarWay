package com.radarway.app.data

import com.radarway.app.core.LatLon
import java.net.URLDecoder
import java.util.Locale
import kotlin.math.cos
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [OverpassSpeedLimit], [RoadGeometry], [WaySpeedResolver] and [SpeedLimitProvider]. */
class SpeedLimitProviderTest {

    private val at = LatLon(48.8566, 2.3522)

    /** Offset [from] by metres east/north using the same equirectangular projection as SnapMath. */
    private fun offset(from: LatLon, eastM: Double, northM: Double): LatLon {
        val kx = 111_320.0 * cos(Math.toRadians(from.lat))
        return LatLon(from.lat + northM / 111_320.0, from.lon + eastM / kx)
    }

    /** Horizontal (east-west) polyline passing [northOffsetM] north of [point]. */
    private fun lineNorth(point: LatLon, northOffsetM: Double = 0.0, halfLenM: Double = 50.0): List<LatLon> =
        listOf(
            offset(point, -halfLenM, northOffsetM),
            offset(point, 0.0, northOffsetM),
            offset(point, halfLenM, northOffsetM)
        )

    private fun way(
        id: Int,
        highway: String,
        points: List<LatLon>,
        extraTags: Map<String, String> = emptyMap()
    ): String {
        val tags = buildString {
            append("\"highway\":\"$highway\"")
            for ((key, value) in extraTags) append(",\"$key\":\"$value\"")
        }
        val geometry = points.joinToString(",") { """{"lat":${it.lat},"lon":${it.lon}}""" }
        return """{"type":"way","id":$id,"tags":{$tags},"geometry":[$geometry]}"""
    }

    private fun response(vararg elements: String): String =
        """{"elements":[${elements.joinToString(",")}]}"""

    /** Builds an OSM API 0.6 `map` XML document with one `<node>` per point and one `<way>` per entry. */
    private fun osmXml(ways: List<Pair<List<LatLon>, Map<String, String>>>): String {
        val out = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><osm version=\"0.6\">")
        var nodeId = 1
        var wayId = 1
        for ((points, tags) in ways) {
            val ids = points.map { p ->
                val id = nodeId++
                out.append(
                    String.format(Locale.US, "<node id=\"%d\" lat=\"%.7f\" lon=\"%.7f\"/>", id, p.lat, p.lon)
                )
                id
            }
            out.append("<way id=\"${wayId++}\">")
            for (id in ids) out.append("<nd ref=\"$id\"/>")
            for ((k, v) in tags) out.append("<tag k=\"$k\" v=\"$v\"/>")
            out.append("</way>")
        }
        out.append("</osm>")
        return out.toString()
    }

    private val secondaryWayJson = way(
        id = 1,
        highway = "secondary",
        points = lineNorth(at),
        extraTags = mapOf("maxspeed" to "50", "name" to "D 222", "ref" to "D 222")
    )

    private val secondaryJson = response(secondaryWayJson)

    /** Number of URLs tried for one cell when every source fails (3 Overpass endpoints + OSM API). */
    private val urlsPerFailedCell = OverpassSpeedLimit.ALL_ENDPOINTS.size + 1

    // ---------------------------------------------------------------- parseMaxspeed

    private fun checkMaxspeed(raw: String?, expected: Int?) {
        assertEquals("maxspeed=$raw", expected, OverpassSpeedLimit.parseMaxspeed(raw))
    }

    @Test
    fun parseMaxspeed_numericAndUnits() {
        checkMaxspeed("50", 50)
        checkMaxspeed("70", 70)
        checkMaxspeed(" 90 ", 90)
        checkMaxspeed("50 km/h", 50)
        checkMaxspeed("50km/h", 50)
        checkMaxspeed("50 kph", 50)
        checkMaxspeed("50 kmh", 50)
        checkMaxspeed("30 mph", 48)
        checkMaxspeed("50mph", 80)
        checkMaxspeed("WALK", 20)
        checkMaxspeed("walk", 20)
    }

    @Test
    fun parseMaxspeed_nonNumericAndMissing() {
        checkMaxspeed("none", null)
        checkMaxspeed("signals", null)
        checkMaxspeed("variable", null)
        checkMaxspeed("NONE", null)
        checkMaxspeed("", null)
        checkMaxspeed("   ", null)
        checkMaxspeed(null, null)
    }

    @Test
    fun parseMaxspeed_implicitCountryAndZoneCodes() {
        checkMaxspeed("FR:urban", 50)
        checkMaxspeed(":urban", 50)
        checkMaxspeed("fr:URBAN", 50)
        checkMaxspeed("FR:rural", 80)
        checkMaxspeed("FR:motorway", 130)
        checkMaxspeed("FR:zone30", 30)
        checkMaxspeed("DE:zone30", 30)
        checkMaxspeed("FR:living_street", 20)
        checkMaxspeed("FR:trunk", 110)
        checkMaxspeed("XX:unknown", null)
    }

    @Test
    fun parseMaxspeed_rangesTakeFirstNumber() {
        checkMaxspeed("50;70", 50)
        checkMaxspeed("70;50", 70)
        checkMaxspeed("30-50", 30)
        checkMaxspeed("90 - 110", 90)
    }

    @Test
    fun parseMaxspeed_outOfRangeIsNull() {
        checkMaxspeed("0", null)
        checkMaxspeed("5", null)
        checkMaxspeed("9", null)
        checkMaxspeed("10", 10)
        checkMaxspeed("150", 150)
        checkMaxspeed("151", null)
        checkMaxspeed("160", null)
        checkMaxspeed("200 mph", null)
    }

    // ---------------------------------------------------------------- buildQuery / buildUrl

    @Test
    fun buildQuery_containsAroundLatLonAndHighwayRegex() {
        val query = OverpassSpeedLimit.buildQuery(48.8566, 2.3522)
        assertTrue(query.contains("[out:json][timeout:8]"))
        assertTrue(query.contains("around:45,48.856600,2.352200"))
        assertTrue(
            query.contains(
                "[\"highway\"~\"^(motorway|trunk|primary|secondary|tertiary|unclassified|" +
                    "residential|living_street|service|motorway_link|trunk_link|primary_link|" +
                    "secondary_link|tertiary_link)$\"]"
            )
        )
        assertTrue(query.endsWith("out tags center geom;"))
    }

    @Test
    fun buildQuery_customRadius() {
        val query = OverpassSpeedLimit.buildQuery(45.0, 5.0, 80)
        assertTrue(query.contains("around:80,45.000000,5.000000"))
    }

    @Test
    fun buildUrl_isEndpointWithEncodedQuery() {
        val query = OverpassSpeedLimit.buildQuery(48.8566, 2.3522)
        val url = OverpassSpeedLimit.buildUrl(48.8566, 2.3522)
        val prefix = OverpassSpeedLimit.ENDPOINT + "?data="
        assertTrue(url.startsWith(prefix))

        val encoded = url.removePrefix(prefix)
        assertFalse(encoded.contains("["))
        assertFalse(encoded.contains(" "))
        assertTrue(encoded.contains("%5Bout%3Ajson%5D"))
        assertEquals(query, URLDecoder.decode(encoded, "UTF-8"))
    }

    @Test
    fun buildUrl_supportsMirrorEndpointsInOrder() {
        assertEquals(OverpassSpeedLimit.ENDPOINT, OverpassSpeedLimit.ALL_ENDPOINTS.first())
        assertTrue(OverpassSpeedLimit.ALL_ENDPOINTS.contains("https://overpass.kumi.systems/api/interpreter"))
        val mirror = OverpassSpeedLimit.ALL_ENDPOINTS[1]
        val url = OverpassSpeedLimit.buildUrl(mirror, 48.8566, 2.3522, 185)
        val prefix = mirror + "?data="
        assertTrue(url.startsWith(prefix))
        val query = URLDecoder.decode(url.removePrefix(prefix), "UTF-8")
        assertEquals(OverpassSpeedLimit.buildQuery(48.8566, 2.3522, 185), query)
    }

    // ---------------------------------------------------------------- parseResponse (polyline resolution)

    @Test
    fun parseResponse_closestWayWinsOverHigherClass() {
        val json = response(
            way(1, "residential", lineNorth(at, 5.0), mapOf("maxspeed" to "30")),
            way(2, "motorway", lineNorth(at, 30.0), mapOf("maxspeed" to "130"))
        )
        val limit = OverpassSpeedLimit.parseResponse(json, at)
        assertNotNull(limit)
        assertEquals(30, limit?.limitKmh)
        assertEquals("residential", limit?.roadClass)
        assertEquals("OpenStreetMap", limit?.source)
        assertNull(limit?.roadName)
        assertNull(limit?.roadRef)
        assertEquals(0L, limit?.fetchedAtMs)
    }

    @Test
    fun parseResponse_explicitBeatsImplicitOnNearTie() {
        val json = response(
            way(1, "residential", lineNorth(at, 5.0), mapOf("name" to "Default road")),
            way(2, "residential", lineNorth(at, 7.0), mapOf("maxspeed" to "30", "name" to "Tagged road"))
        )
        val limit = OverpassSpeedLimit.parseResponse(json, at)
        assertEquals(30, limit?.limitKmh)
        assertEquals("OpenStreetMap", limit?.source)
        assertEquals("Tagged road", limit?.roadName)
    }

    @Test
    fun parseResponse_higherClassWinsNearTieBetweenImplicitWays() {
        val json = response(
            way(1, "residential", lineNorth(at, 5.0)),
            way(2, "secondary", lineNorth(at, 7.0))
        )
        val limit = OverpassSpeedLimit.parseResponse(json, at)
        assertEquals(80, limit?.limitKmh)
        assertEquals("secondary", limit?.roadClass)
        assertEquals("OpenStreetMap (default)", limit?.source)
    }

    @Test
    fun parseResponse_sameClassPicksNearest() {
        val json = response(
            way(1, "secondary", lineNorth(at, 30.0), mapOf("maxspeed" to "70", "name" to "Far road")),
            way(2, "secondary", lineNorth(at, 10.0), mapOf("maxspeed" to "50", "name" to "Near road"))
        )
        val limit = OverpassSpeedLimit.parseResponse(json, at)
        assertEquals(50, limit?.limitKmh)
        assertEquals("Near road", limit?.roadName)
    }

    @Test
    fun parseResponse_extractsNameAndRef() {
        val json = response(
            way(
                1, "secondary", lineNorth(at),
                mapOf("maxspeed" to "50", "name" to "D 222", "ref" to "D 222")
            )
        )
        val limit = OverpassSpeedLimit.parseResponse(json, at)
        assertEquals("D 222", limit?.roadName)
        assertEquals("secondary", limit?.roadClass)
        assertEquals("D 222", limit?.roadRef)
        assertEquals("OpenStreetMap", limit?.source)
    }

    @Test
    fun parseResponse_fallsBackToForwardThenBackward() {
        val forwardJson = response(
            way(
                1, "residential", lineNorth(at),
                mapOf("maxspeed:forward" to "30", "name" to "Rue de l'Église")
            )
        )
        val forward = OverpassSpeedLimit.parseResponse(forwardJson, at)
        assertEquals(30, forward?.limitKmh)
        assertEquals("OpenStreetMap", forward?.source)
        assertEquals("Rue de l'Église", forward?.roadName)

        val backwardJson = response(
            way(
                1, "residential", lineNorth(at),
                mapOf("maxspeed" to "none", "maxspeed:forward" to "variable", "maxspeed:backward" to "50")
            )
        )
        assertEquals(50, OverpassSpeedLimit.parseResponse(backwardJson, at)?.limitKmh)
    }

    @Test
    fun parseResponse_usesImplicitFrenchDefaultsWhenNoMaxspeedTag() {
        val expected = mapOf(
            "motorway" to 130,
            "trunk" to 110,
            "motorway_link" to 110,
            "trunk_link" to 90,
            "primary" to 80,
            "secondary" to 80,
            "tertiary" to 80,
            "unclassified" to 80,
            "residential" to 50,
            "living_street" to 20,
            "service" to 30
        )
        for ((highway, limitKmh) in expected) {
            val json = response(way(1, highway, lineNorth(at)))
            val limit = OverpassSpeedLimit.parseResponse(json, at)
            assertEquals("class $highway", limitKmh, limit?.limitKmh)
            assertEquals("class $highway", "OpenStreetMap (default)", limit?.source)
            assertEquals("class $highway", highway, limit?.roadClass)
        }
    }

    @Test
    fun parseResponse_unusableMaxspeedFallsBackToImplicitDefault() {
        val residentialNone = response(way(1, "residential", lineNorth(at), mapOf("maxspeed" to "none")))
        val residential = OverpassSpeedLimit.parseResponse(residentialNone, at)
        assertEquals(50, residential?.limitKmh)
        assertEquals("OpenStreetMap (default)", residential?.source)

        // "5" is outside the accepted 10..150 range, so the service default (30) applies.
        val serviceFive = response(way(1, "service", lineNorth(at), mapOf("maxspeed" to "5")))
        val service = OverpassSpeedLimit.parseResponse(serviceFive, at)
        assertEquals(30, service?.limitKmh)
        assertEquals("OpenStreetMap (default)", service?.source)
    }

    @Test
    fun parseResponse_classesWithoutImplicitDefaultAreSkippedUnlessExplicit() {
        for (highway in listOf("primary_link", "secondary_link", "tertiary_link")) {
            val json = response(way(1, highway, lineNorth(at)))
            assertNull("class $highway without maxspeed", OverpassSpeedLimit.parseResponse(json, at))

            val explicitJson = response(way(2, highway, lineNorth(at), mapOf("maxspeed" to "70")))
            val explicit = OverpassSpeedLimit.parseResponse(explicitJson, at)
            assertEquals("class $highway explicit", 70, explicit?.limitKmh)
            assertEquals("OpenStreetMap", explicit?.source)
        }
        // Non-drivable classes are ignored even with a maxspeed tag.
        val footway = response(way(1, "footway", lineNorth(at), mapOf("maxspeed" to "20")))
        assertNull(OverpassSpeedLimit.parseResponse(footway, at))
    }

    @Test
    fun parseResponse_matchRadiusBoundary() {
        val inside = response(way(1, "residential", lineNorth(at, 34.0), mapOf("maxspeed" to "50")))
        assertEquals(50, OverpassSpeedLimit.parseResponse(inside, at)?.limitKmh)

        val outside = response(way(1, "residential", lineNorth(at, 36.0), mapOf("maxspeed" to "50")))
        assertNull(OverpassSpeedLimit.parseResponse(outside, at))
    }

    @Test
    fun parseResponse_resolvesByPolylineDistanceNotWayCenter() {
        // Long L-shaped way: node-mean centre ~100 m north-west of `at`, but its first segment
        // passes 10 m north of `at` (east-west from -200 m to 0 m).
        val longWay = listOf(
            offset(at, -200.0, 10.0),
            offset(at, 0.0, 10.0),
            offset(at, 0.0, 210.0)
        )
        // Short way whose centre is only 60 m away and whose geometry is 60 m away (outside the
        // 35 m match radius). A centre-based lookup would have preferred it.
        val shortWay = lineNorth(at, 60.0, halfLenM = 10.0)
        val json = response(
            way(1, "residential", shortWay, mapOf("maxspeed" to "50", "name" to "Short road")),
            way(2, "secondary", longWay, mapOf("maxspeed" to "70", "name" to "Long road"))
        )
        val limit = OverpassSpeedLimit.parseResponse(json, at)
        assertEquals(70, limit?.limitKmh)
        assertEquals("Long road", limit?.roadName)
        assertEquals("secondary", limit?.roadClass)
    }

    @Test
    fun parseResponse_garbageReturnsNull() {
        assertNull(OverpassSpeedLimit.parseResponse("not json", at))
        assertNull(OverpassSpeedLimit.parseResponse("", at))
        assertNull(OverpassSpeedLimit.parseResponse("{}", at))
        assertNull(OverpassSpeedLimit.parseResponse("""{"elements":[]}""", at))
        assertNull(OverpassSpeedLimit.parseResponse("""{"elements":[{"type":"way"}]}""", at))
        assertNull(OverpassSpeedLimit.parseResponse("""{"elements":[42,"x",null]}""", at))
    }

    // ---------------------------------------------------------------- RoadGeometry + XML

    @Test
    fun roadGeometry_parsesOverpassWaysWithGeometryAndSpeed() {
        val json = response(
            secondaryWayJson,
            way(2, "residential", lineNorth(at, 30.0), mapOf("name" to "Rue Sans Panneau"))
        )
        val ways = RoadGeometry.parseOverpassWays(json)
        assertEquals(2, ways.size)

        val secondary = ways[0]
        assertEquals("1", secondary.id)
        assertEquals("secondary", secondary.highway)
        assertEquals("D 222", secondary.name)
        assertEquals("D 222", secondary.ref)
        assertEquals(50, secondary.maxspeed)
        assertEquals(50, secondary.wayLimitKmh)
        assertTrue(secondary.explicit)
        assertEquals(3, secondary.points.size)

        val residential = ways[1]
        assertEquals("residential", residential.highway)
        assertEquals("Rue Sans Panneau", residential.name)
        assertNull(residential.ref)
        assertNull(residential.maxspeed)
        assertEquals(50, residential.wayLimitKmh)
        assertFalse(residential.explicit)

        val roads = RoadGeometry.parseOverpassRoads(json)
        assertEquals(2, roads.size)
        assertEquals("D 222", roads[0].name)
        assertEquals(3, roads[0].points.size)
        assertEquals("residential", roads[1].highway)
    }

    @Test
    fun roadGeometry_parsesOsmMapXmlWaysWithGeometryAndSpeed() {
        val xml = osmXml(
            listOf(
                lineNorth(at) to mapOf(
                    "highway" to "secondary",
                    "maxspeed" to "50",
                    "name" to "D 222",
                    "ref" to "D 222"
                ),
                lineNorth(at, 30.0) to mapOf("highway" to "residential", "name" to "Rue Sans Panneau")
            )
        )
        val ways = RoadGeometry.parseOsmMapWays(xml)
        assertEquals(2, ways.size)

        val secondary = ways[0]
        assertEquals("secondary", secondary.highway)
        assertEquals("D 222", secondary.name)
        assertEquals("D 222", secondary.ref)
        assertEquals(50, secondary.maxspeed)
        assertEquals(50, secondary.wayLimitKmh)
        assertTrue(secondary.explicit)
        assertEquals(3, secondary.points.size)

        val residential = ways[1]
        assertEquals("residential", residential.highway)
        assertEquals("Rue Sans Panneau", residential.name)
        assertNull(residential.maxspeed)
        assertEquals(50, residential.wayLimitKmh)
        assertFalse(residential.explicit)

        val roads = RoadGeometry.parseOsmMapXml(xml)
        assertEquals(2, roads.size)
        assertEquals("D 222", roads[0].name)

        // Non-OSM payloads yield nothing.
        assertTrue(RoadGeometry.parseOsmMapWays("<html>502</html>").isEmpty())
        assertTrue(RoadGeometry.parseOsmMapXml("").isEmpty())
    }

    @Test
    fun osmMapXml_resolvesSpeedByPolylineAndImplicitDefault() {
        val explicitXml = osmXml(
            listOf(
                lineNorth(at) to mapOf(
                    "highway" to "residential",
                    "maxspeed" to "30",
                    "name" to "Rue de l'Église"
                )
            )
        )
        val explicit = OsmMapSpeedLimit.parseResponse(explicitXml, at)
        assertEquals(30, explicit?.limitKmh)
        assertEquals("OpenStreetMap", explicit?.source)
        assertEquals("residential", explicit?.roadClass)
        assertEquals("Rue de l'Église", explicit?.roadName)
        assertEquals(0L, explicit?.fetchedAtMs)

        val implicitXml = osmXml(listOf(lineNorth(at) to mapOf("highway" to "secondary")))
        val implicit = OsmMapSpeedLimit.parseResponse(implicitXml, at)
        assertEquals(80, implicit?.limitKmh)
        assertEquals("OpenStreetMap (default)", implicit?.source)
    }

    // ---------------------------------------------------------------- SpeedLimitProvider.lookup

    @Test
    fun lookup_cachesWithinSameCellAndStampsFetchedAt() = runBlocking {
        var calls = 0
        val now = 1_000L
        val provider = SpeedLimitProvider(fetch = { calls++; secondaryJson }, nowMs = { now })

        val first = provider.lookup(at)
        assertNotNull(first)
        assertEquals(50, first?.limitKmh)
        assertEquals("OpenStreetMap", first?.source)
        assertEquals("D 222", first?.roadName)
        assertEquals("secondary", first?.roadClass)
        assertEquals("D 222", first?.roadRef)
        assertEquals(1_000L, first?.fetchedAtMs)
        assertEquals(1, calls)
        assertEquals(first, provider.lastKnown)
        assertEquals(1, provider.roads.size)

        // ~5 m away: same ~200 m cell and within 0.75 * cellMeters of the fetch point → cached
        // ways resolved at the new point, no second fetch.
        val second = provider.lookup(LatLon(at.lat + 0.00005, at.lon))
        assertEquals(first, second)
        assertEquals(1, calls)
    }

    @Test
    fun lookup_requestsAreaCoveringTheFreshWindow() = runBlocking {
        val urls = ArrayList<String>()
        val provider = SpeedLimitProvider(
            fetch = { url -> urls += url; secondaryJson },
            nowMs = { 1_000L }
        )
        provider.lookup(at)
        assertEquals(1, urls.size)
        val query = URLDecoder.decode(urls[0].substringAfter("?data="), "UTF-8")
        // Default cell 200 m → fresh radius 150 m + match radius 35 m = 185 m around the point.
        assertTrue(query.contains("around:185,48.856600,2.352200"))
    }

    @Test
    fun lookup_returnsImplicitDefaultForWayWithoutMaxspeed() = runBlocking {
        val json = response(
            way(
                1, "residential", lineNorth(at),
                mapOf("name" to "Rue Sans Panneau", "ref" to "C 1")
            )
        )
        val provider = SpeedLimitProvider(fetch = { json }, nowMs = { 500L })
        val limit = provider.lookup(at)
        assertEquals(50, limit?.limitKmh)
        assertEquals("OpenStreetMap (default)", limit?.source)
        assertEquals("Rue Sans Panneau", limit?.roadName)
        assertEquals("residential", limit?.roadClass)
        assertEquals("C 1", limit?.roadRef)
        assertEquals(500L, limit?.fetchedAtMs)
        assertEquals(limit, provider.lastKnown)
    }

    @Test
    fun lookup_explicitBeatsImplicitOnNearTie() = runBlocking {
        val json = response(
            way(1, "residential", lineNorth(at, 5.0), mapOf("name" to "Default road")),
            way(2, "residential", lineNorth(at, 7.0), mapOf("maxspeed" to "30", "name" to "Tagged road"))
        )
        val provider = SpeedLimitProvider(fetch = { json }, nowMs = { 1_000L })
        val limit = provider.lookup(at)
        assertEquals(30, limit?.limitKmh)
        assertEquals("OpenStreetMap", limit?.source)
        assertEquals("Tagged road", limit?.roadName)
    }

    @Test
    fun lookup_movingFarAwayTriggersSecondFetch() = runBlocking {
        var calls = 0
        val provider = SpeedLimitProvider(fetch = { calls++; secondaryJson }, nowMs = { 1_000L })

        provider.lookup(at)
        assertEquals(1, calls)

        provider.lookup(LatLon(at.lat + 0.01, at.lon))
        assertEquals(2, calls)
    }

    @Test
    fun lookup_multiCellCacheEachPointFetchesOnceAndReturningDoesNotRefetch() = runBlocking {
        var calls = 0
        val provider = SpeedLimitProvider(fetch = { calls++; secondaryJson }, nowMs = { 1_000L })
        val p2 = LatLon(at.lat + 0.005, at.lon) // ~556 m north: different cell

        val first = provider.lookup(at)
        assertEquals(50, first?.limitKmh)
        assertEquals(1, calls)

        provider.lookup(p2)
        assertEquals(2, calls)

        // Returning to the first cell hits its cache entry: no refetch, limit still resolved.
        val back = provider.lookup(at)
        assertEquals(50, back?.limitKmh)
        assertEquals(2, calls)

        // The second cell is cached too (even though the fixture has no road near p2).
        assertNull(provider.lookup(p2))
        assertEquals(2, calls)
    }

    @Test
    fun lookup_ttlExpiryTriggersRefetch() = runBlocking {
        var calls = 0
        var now = 1_000L
        val provider = SpeedLimitProvider(
            fetch = { calls++; secondaryJson },
            nowMs = { now },
            ttlMs = 180_000L
        )

        provider.lookup(at)
        assertEquals(1, calls)

        now += 179_999L
        provider.lookup(at)
        assertEquals(1, calls)

        now += 1L
        val refreshed = provider.lookup(at)
        assertEquals(2, calls)
        assertEquals(now, refreshed?.fetchedAtMs)
    }

    @Test
    fun lookup_failingFetchNeverThrowsAndFallsBackToCache() = runBlocking {
        var failing = true
        var calls = 0
        val provider = SpeedLimitProvider(
            fetch = { calls++; if (failing) throw RuntimeException("network down") else secondaryJson },
            nowMs = { 1_000L }
        )

        // Nothing cached yet → null, no exception. Every source is tried (Overpass primary,
        // mirrors, then OSM API).
        assertNull(provider.lookup(at))
        assertEquals(urlsPerFailedCell, calls)
        assertNull(provider.lastKnown)

        failing = false
        val ok = provider.lookup(at)
        assertEquals(50, ok?.limitKmh)
        assertEquals(urlsPerFailedCell + 1, calls)

        failing = true
        // Same cell, fresh cache → the cached value is returned without any fetch.
        assertEquals(50, provider.lookup(at)?.limitKmh)
        assertEquals(urlsPerFailedCell + 1, calls)

        // Move away: different cell → all fetches fail → null, never throws.
        assertNull(provider.lookup(LatLon(at.lat + 0.01, at.lon)))
        assertEquals(2 * urlsPerFailedCell + 1, calls)
        // The failed fetch must not clobber the still-valid cache of the original cell.
        assertEquals(50, provider.lookup(at)?.limitKmh)
        assertEquals(2 * urlsPerFailedCell + 1, calls)
    }

    @Test
    fun lookup_failedFetchIsNotCached() = runBlocking {
        var failing = true
        var calls = 0
        val provider = SpeedLimitProvider(
            fetch = { calls++; if (failing) throw RuntimeException("boom") else secondaryJson },
            nowMs = { 1_000L }
        )
        assertNull(provider.lookup(at))
        assertEquals(urlsPerFailedCell, calls)

        failing = false
        val limit = provider.lookup(at)
        assertEquals(50, limit?.limitKmh)
        assertEquals(urlsPerFailedCell + 1, calls)
    }

    @Test
    fun lookup_failedFetchAfterTtlReturnsNull() = runBlocking {
        var failing = false
        var now = 1_000L
        val provider = SpeedLimitProvider(
            fetch = { if (failing) throw RuntimeException("boom") else secondaryJson },
            nowMs = { now },
            ttlMs = 10_000L
        )
        assertEquals(50, provider.lookup(at)?.limitKmh)
        failing = true
        now += 10_000L
        assertNull(provider.lookup(at))
        // lastKnown still remembers the last successful limit.
        assertEquals(50, provider.lastKnown?.limitKmh)
    }

    @Test
    fun lookup_nonFinitePositionReturnsNullWithoutFetching() = runBlocking {
        var calls = 0
        val provider = SpeedLimitProvider(fetch = { calls++; secondaryJson }, nowMs = { 1_000L })
        assertNull(provider.lookup(LatLon(Double.NaN, 2.3522)))
        assertNull(provider.lookup(LatLon(48.8566, Double.POSITIVE_INFINITY)))
        assertEquals(0, calls)
    }

    @Test
    fun lookup_emptyResponseReturnsNullAndDoesNotThrow() = runBlocking {
        val provider = SpeedLimitProvider(fetch = { """{"elements":[]}""" }, nowMs = { 1_000L })
        assertNull(provider.lookup(at))
        assertNull(provider.lastKnown)
    }

    @Test
    fun lookup_mirrorIsTriedWhenPrimaryReturnsErrorPage() = runBlocking {
        val urls = ArrayList<String>()
        val provider = SpeedLimitProvider(
            fetch = { url ->
                urls += url
                if (url.startsWith(OverpassSpeedLimit.ENDPOINT + "?")) "<html>502 Bad Gateway</html>"
                else secondaryJson
            },
            nowMs = { 1_000L }
        )
        val limit = provider.lookup(at)
        assertEquals(50, limit?.limitKmh)
        assertEquals(2, urls.size)
        assertTrue(urls[0].startsWith(OverpassSpeedLimit.ENDPOINT + "?data="))
        assertTrue(urls[1].startsWith(OverpassSpeedLimit.MIRROR_ENDPOINTS[0] + "?data="))
    }

    @Test
    fun lookup_fallsBackToOsmMapXmlWhenOverpassFails() = runBlocking {
        val xml = osmXml(
            listOf(
                lineNorth(at) to mapOf(
                    "highway" to "residential",
                    "maxspeed" to "30",
                    "name" to "Rue de l'Église"
                )
            )
        )
        val urls = ArrayList<String>()
        val provider = SpeedLimitProvider(
            fetch = { url ->
                urls += url
                if (url.startsWith(OsmMapSpeedLimit.ENDPOINT)) xml
                else throw RuntimeException("overpass down")
            },
            nowMs = { 1_000L }
        )
        val limit = provider.lookup(at)
        assertEquals(30, limit?.limitKmh)
        assertEquals("OpenStreetMap", limit?.source)
        assertEquals("Rue de l'Église", limit?.roadName)
        assertEquals("residential", limit?.roadClass)
        assertEquals(1_000L, limit?.fetchedAtMs)
        assertEquals(OverpassSpeedLimit.ALL_ENDPOINTS.size + 1, urls.size)
        OverpassSpeedLimit.ALL_ENDPOINTS.forEachIndexed { index, endpoint ->
            assertTrue(urls[index].startsWith(endpoint + "?data="))
        }
        assertTrue(urls.last().startsWith(OsmMapSpeedLimit.ENDPOINT + "?bbox="))
        assertEquals(1, provider.roads.size)
        assertEquals(limit, provider.lastKnown)
    }

    @Test
    fun invalidate_forcesRefetchAndKeepsLastKnown() = runBlocking {
        var calls = 0
        val provider = SpeedLimitProvider(fetch = { calls++; secondaryJson }, nowMs = { 1_000L })
        provider.lookup(at)
        assertEquals(1, calls)
        assertEquals(1, provider.roads.size)

        provider.invalidate()
        assertEquals(50, provider.lastKnown?.limitKmh)
        assertEquals(1, provider.roads.size)

        provider.lookup(at)
        assertEquals(2, calls)
    }

    // ---------------------------------------------------------------- prefetch

    @Test
    fun prefetch_warmsCellsSoFollowingLookupFetchesNothing() = runBlocking {
        var calls = 0
        val provider = SpeedLimitProvider(fetch = { calls++; secondaryJson }, nowMs = { 1_000L })
        val p2 = LatLon(at.lat + 0.005, at.lon) // different cell

        val cached = provider.prefetch(listOf(at, p2))
        assertEquals(2, cached)
        assertEquals(2, calls)
        // Prefetch must not move the driver-facing state.
        assertNull(provider.lastKnown)
        assertTrue(provider.roads.isEmpty())

        val limit = provider.lookup(at)
        assertEquals(50, limit?.limitKmh)
        assertEquals(2, calls)
        assertEquals(1, provider.roads.size)
        assertEquals(limit, provider.lastKnown)

        // The prefetched second cell is served from cache too: still no network.
        provider.lookup(p2)
        assertEquals(2, calls)
    }

    @Test
    fun prefetch_skipsCachedFreshCellsAndDuplicates() = runBlocking {
        var calls = 0
        val provider = SpeedLimitProvider(fetch = { calls++; secondaryJson }, nowMs = { 1_000L })
        provider.lookup(at)
        assertEquals(1, calls)

        val p2 = LatLon(at.lat + 0.005, at.lon)
        val cached = provider.prefetch(listOf(at, at, p2, p2))
        assertEquals(1, cached)
        assertEquals(2, calls)
    }

    @Test
    fun prefetch_isBoundedToMaxPrefetchCellsPerCall() = runBlocking {
        var calls = 0
        val provider = SpeedLimitProvider(
            fetch = { calls++; """{"elements":[]}""" },
            nowMs = { 1_000L }
        )
        val points = (1..10).map { LatLon(at.lat + it * 0.01, at.lon) }

        val first = provider.prefetch(points)
        assertEquals(SpeedLimitProvider.MAX_PREFETCH_CELLS, first)
        assertEquals(SpeedLimitProvider.MAX_PREFETCH_CELLS, calls)

        // Next call skips the 6 warmed cells and fetches the remaining 4.
        val second = provider.prefetch(points)
        assertEquals(4, second)
        assertEquals(10, calls)
    }

    @Test
    fun prefetch_failedFetchIsNotCachedAndNeverThrows() = runBlocking {
        var failing = true
        var calls = 0
        val provider = SpeedLimitProvider(
            fetch = { calls++; if (failing) throw RuntimeException("down") else secondaryJson },
            nowMs = { 1_000L }
        )
        assertEquals(0, provider.prefetch(listOf(at)))
        assertEquals(urlsPerFailedCell, calls)

        failing = false
        val limit = provider.lookup(at)
        assertEquals(50, limit?.limitKmh)
        assertEquals(urlsPerFailedCell + 1, calls)
    }

    // ---------------------------------------------------------------- LRU bound

    @Test
    fun cache_evictsLeastRecentlyUsedCellBeyondBound() = runBlocking {
        var calls = 0
        val provider = SpeedLimitProvider(
            fetch = { calls++; """{"elements":[]}""" },
            nowMs = { 1_000L }
        )
        val points = (1..SpeedLimitProvider.MAX_CACHED_CELLS + 1)
            .map { LatLon(at.lat + it * 0.01, at.lon) }
        for (point in points) provider.lookup(point)
        assertEquals(points.size, calls)

        // Oldest cell was evicted: looking it up again fetches once more.
        provider.lookup(points.first())
        assertEquals(points.size + 1, calls)

        // The newest cell is still cached.
        provider.lookup(points.last())
        assertEquals(points.size + 1, calls)
    }
}
