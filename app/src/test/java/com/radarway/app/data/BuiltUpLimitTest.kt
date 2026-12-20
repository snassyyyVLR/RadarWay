package com.radarway.app.data

import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The built-up (agglomération) fallback: an untagged `unclassified`/`tertiary`… street inside a
 * village is 50 km/h, not the 80 km/h rural default. Real case: Rue Henri Faure, Évry (89140) —
 * an `unclassified` way with no `maxspeed` tag, shown as 80 before this.
 */
class BuiltUpLimitTest {

    private val street = LatLon(48.2641, 3.2607)

    private fun way(highway: String, explicitLimit: Int?): RoadWay = RoadWay(
        id = "1",
        highway = highway,
        name = "Rue Henri Faure",
        ref = null,
        maxspeed = explicitLimit,
        wayLimitKmh = explicitLimit ?: RoadGeometry.implicitLimitKmh(highway)!!,
        explicit = explicitLimit != null,
        points = listOf(LatLon(street.lat - 0.002, street.lon), LatLon(street.lat + 0.002, street.lon))
    )

    @Test
    fun implicitLimit_is50InBuiltUpAreaOnlyForLocationDependentClasses() {
        for (cls in listOf("primary", "secondary", "tertiary", "unclassified")) {
            assertEquals("$cls rural", 80, RoadGeometry.implicitLimitKmh(cls))
            assertEquals("$cls built-up", 50, RoadGeometry.implicitLimitKmh(cls, builtUp = true))
        }
        // Classes whose default does not depend on the urban/rural location.
        assertEquals(130, RoadGeometry.implicitLimitKmh("motorway", builtUp = true))
        assertEquals(110, RoadGeometry.implicitLimitKmh("trunk", builtUp = true))
        assertEquals(50, RoadGeometry.implicitLimitKmh("residential", builtUp = false))
        assertEquals(20, RoadGeometry.implicitLimitKmh("living_street", builtUp = true))
        assertEquals(null, RoadGeometry.implicitLimitKmh("primary_link", builtUp = true))
    }

    @Test
    fun resolve_untaggedVillageStreet_is50InsideTheVillageAnd80Outside() {
        val ways = listOf(way("unclassified", null))
        assertEquals(50, WaySpeedResolver.resolve(ways, street, builtUp = true)!!.limitKmh)
        assertEquals(80, WaySpeedResolver.resolve(ways, street, builtUp = false)!!.limitKmh)
        assertEquals(
            WaySpeedResolver.SOURCE_DEFAULT,
            WaySpeedResolver.resolve(ways, street, builtUp = true)!!.source
        )
    }

    @Test
    fun resolve_explicitTagAlwaysWinsOverTheBuiltUpDefault() {
        val ways = listOf(way("unclassified", 70))
        val limit = WaySpeedResolver.resolve(ways, street, builtUp = true)!!
        assertEquals(70, limit.limitKmh)
        assertEquals(WaySpeedResolver.SOURCE_EXPLICIT, limit.source)
    }

    @Test
    fun builtUpInfo_detectsResidentialPolygonContainment() {
        // ~400 m square around the street.
        val d = 0.002
        val ring = listOf(
            LatLon(street.lat - d, street.lon - d),
            LatLon(street.lat - d, street.lon + d),
            LatLon(street.lat + d, street.lon + d),
            LatLon(street.lat + d, street.lon - d)
        )
        val info = RoadGeometry.BuiltUpInfo(areas = listOf(ring))
        assertFalse(info.isEmpty)
        assertTrue(info.isBuiltUp(street))
        assertFalse(info.isBuiltUp(LatLon(street.lat + 0.01, street.lon))) // ~1.1 km north
    }

    @Test
    fun builtUpInfo_detectsPlaceNodeRadius() {
        val village = RoadGeometry.PlaceMarker("village", LatLon(street.lat + 0.001, street.lon)) // ~111 m
        val info = RoadGeometry.BuiltUpInfo(places = listOf(village))
        assertTrue(info.isBuiltUp(street))
        // ~550 m away: outside the 400 m village radius.
        assertFalse(info.isBuiltUp(LatLon(street.lat + 0.006, street.lon)))
    }

    @Test
    fun parseOverpassBuiltUp_readsAreasAndPlaceNodes() {
        val json = """
            {"elements":[
              {"type":"way","tags":{"landuse":"residential"},
               "geometry":[{"lat":48.2621,"lon":3.2587},{"lat":48.2621,"lon":3.2627},
                           {"lat":48.2661,"lon":3.2627},{"lat":48.2661,"lon":3.2587}]},
              {"type":"node","lat":48.2651,"lon":3.2607,"tags":{"place":"village","name":"Évry"}},
              {"type":"way","tags":{"landuse":"farmland"}},
              {"type":"way","tags":{"highway":"unclassified"}}
            ]}
        """.trimIndent()
        val info = RoadGeometry.parseOverpassBuiltUp(json)
        assertEquals(1, info.areas.size)
        assertEquals(1, info.places.size)
        assertEquals("village", info.places[0].place)
        assertTrue(info.isBuiltUp(street))
        // Outside the polygon and the place radius.
        assertFalse(info.isBuiltUp(LatLon(48.2901, 3.2607)))
    }

    @Test
    fun parseOsmMapBuiltUp_readsPlaceNodesAndLanduseWays() {
        val xml = """
            <?xml version="1.0"?>
            <osm version="0.6">
              <node id="1" lat="48.2621" lon="3.2587"/>
              <node id="2" lat="48.2661" lon="3.2587"/>
              <node id="3" lat="48.2661" lon="3.2627"/>
              <node id="4" lat="48.2621" lon="3.2627"/>
              <node id="5" lat="48.2641" lon="3.2607"><tag k="place" v="village"/></node>
              <way id="10"><nd ref="1"/><nd ref="2"/><nd ref="3"/><nd ref="4"><tag k="landuse" v="residential"/></way>
              <way id="11"><nd ref="1"/><nd ref="2"/><tag k="highway" v="unclassified"/></way>
            </osm>
        """.trimIndent()
        val info = RoadGeometry.parseOsmMapBuiltUp(xml)
        assertEquals(1, info.places.size)
        assertEquals("village", info.places[0].place)
        assertTrue(info.isBuiltUp(street))
    }
}
