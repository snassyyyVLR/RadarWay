package com.radarway.app.data

import com.radarway.app.core.LatLon
import com.radarway.app.core.VehicleProfile
import com.radarway.app.core.VehicleSpeedLimits
import com.radarway.app.core.VehicleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Vehicle-adaptive speed limits: the posted limit of the road AND the vehicle's own statutory
 * ceiling (Code de la route R413-8 trucks, R413-10 buses), plus the OSM `maxspeed:hgv` /
 * `maxspeed:bus` tags. Car and van stay on the posted limit.
 */
class VehicleSpeedLimitsTest {

    private val point = LatLon(48.2641, 3.2607)

    private fun way(
        highway: String,
        explicitLimit: Int?,
        hgv: Int? = null,
        bus: Int? = null
    ): RoadWay = RoadWay(
        id = "1",
        highway = highway,
        name = "D 606",
        ref = "D 606",
        maxspeed = explicitLimit,
        wayLimitKmh = explicitLimit ?: RoadGeometry.implicitLimitKmh(highway)!!,
        explicit = explicitLimit != null,
        points = listOf(LatLon(point.lat - 0.002, point.lon), LatLon(point.lat + 0.002, point.lon)),
        maxspeedHgv = hgv,
        maxspeedBus = bus
    )

    private fun truck(weightT: Double = 19.0) =
        VehicleProfile(type = VehicleType.TRUCK, weightT = weightT)

    private fun bus(weightT: Double = 19.0) =
        VehicleProfile(type = VehicleType.BUS, weightT = weightT)

    @Test
    fun carAndVan_followThePostedLimitOnly() {
        val motorway = listOf(way("motorway", 130))
        assertEquals(130, WaySpeedResolver.resolve(motorway, point)!!.limitKmh)
        assertEquals(130, WaySpeedResolver.resolve(motorway, point, vehicle = VehicleProfile(type = VehicleType.VAN, weightT = 3.5))!!.limitKmh)
        assertNull(VehicleSpeedLimits.capKmh(VehicleProfile(type = VehicleType.VAN, weightT = 3.5), "motorway", false))
        // A vehicle-class tag is only read for that vehicle.
        val tagged = listOf(way("primary", 80, hgv = 60, bus = 70))
        assertEquals(80, WaySpeedResolver.resolve(tagged, point)!!.limitKmh)
    }

    @Test
    fun truck_getsItsStatutoryCeilingOnTopOfThePostedLimit() {
        val motorway = listOf(way("motorway", 130))
        val truckLimit = WaySpeedResolver.resolve(motorway, point, vehicle = truck())!!
        assertEquals(90, truckLimit.limitKmh)
        assertEquals(WaySpeedResolver.SOURCE_VEHICLE_CAP, truckLimit.source)

        // Dual carriageway (trunk): 90 up to 12 t, 80 above.
        assertEquals(90, WaySpeedResolver.resolve(listOf(way("trunk", 110)), point, vehicle = truck(12.0))!!.limitKmh)
        assertEquals(80, WaySpeedResolver.resolve(listOf(way("trunk", 110)), point, vehicle = truck(19.0))!!.limitKmh)

        // Ordinary road: the posted 80 stays 80.
        val road = WaySpeedResolver.resolve(listOf(way("primary", 80)), point, vehicle = truck())!!
        assertEquals(80, road.limitKmh)
        assertEquals(WaySpeedResolver.SOURCE_EXPLICIT, road.source)

        // A posted limit below the truck ceiling wins (30 zone).
        assertEquals(30, WaySpeedResolver.resolve(listOf(way("residential", 30)), point, vehicle = truck())!!.limitKmh)

        // Built-up area: 50, even when the posted limit is higher.
        assertEquals(50, VehicleSpeedLimits.capKmh(truck(), "primary", builtUp = true))
        assertEquals(50, WaySpeedResolver.resolve(listOf(way("primary", 70)), point, builtUp = true, vehicle = truck())!!.limitKmh)
    }

    @Test
    fun bus_getsItsOwnCeiling() {
        assertEquals(100, VehicleSpeedLimits.capKmh(bus(10.0), "motorway", false))
        assertEquals(90, VehicleSpeedLimits.capKmh(bus(19.0), "motorway", false))
        assertEquals(100, VehicleSpeedLimits.capKmh(bus(10.0), "trunk", false))
        assertEquals(90, VehicleSpeedLimits.capKmh(bus(19.0), "trunk", false))
        assertEquals(90, VehicleSpeedLimits.capKmh(bus(19.0), "primary", false))
        assertEquals(50, VehicleSpeedLimits.capKmh(bus(19.0), "primary", true))

        assertEquals(100, WaySpeedResolver.resolve(listOf(way("motorway", 130)), point, vehicle = bus(9.0))!!.limitKmh)
        assertEquals(90, WaySpeedResolver.resolve(listOf(way("motorway", 130)), point, vehicle = bus(19.0))!!.limitKmh)
        // Bus on a posted 80 road: the sign wins.
        assertEquals(80, WaySpeedResolver.resolve(listOf(way("primary", 80)), point, vehicle = bus(19.0))!!.limitKmh)
    }

    @Test
    fun vehicleClassTag_overridesTheSignForThatVehicleOnly() {
        val ways = listOf(way("primary", 80, hgv = 60, bus = 70))
        val hgv = WaySpeedResolver.resolve(ways, point, vehicle = truck())!!
        assertEquals(60, hgv.limitKmh)
        assertEquals(WaySpeedResolver.SOURCE_VEHICLE_TAG, hgv.source)
        assertEquals(70, WaySpeedResolver.resolve(ways, point, vehicle = bus())!!.limitKmh)
        // The statutory ceiling still applies on top of the tag.
        val fastTag = listOf(way("motorway", 130, hgv = 110))
        assertEquals(90, WaySpeedResolver.resolve(fastTag, point, vehicle = truck())!!.limitKmh)
    }

    @Test
    fun overpassParser_readsVehicleClassTags() {
        val json = """{"elements":[{"type":"way","id":7,
            "tags":{"highway":"primary","maxspeed":"80","maxspeed:hgv":"60","maxspeed:bus":"70"},
            "geometry":[{"lat":48.26,"lon":3.26},{"lat":48.27,"lon":3.26}]}]}"""
        val way = RoadGeometry.parseOverpassWays(json).single()
        assertEquals(80, way.maxspeed)
        assertEquals(60, way.maxspeedHgv)
        assertEquals(70, way.maxspeedBus)
    }

    @Test
    fun osmMapParser_readsVehicleClassTags() {
        val xml = """<osm version="0.6">
            <node id="1" lat="48.26" lon="3.26"/>
            <node id="2" lat="48.27" lon="3.26"/>
            <way id="9">
              <nd ref="1"/><nd ref="2"/>
              <tag k="highway" v="motorway"/>
              <tag k="maxspeed" v="130"/>
              <tag k="maxspeed:hgv" v="90"/>
            </way>
        </osm>"""
        val way = RoadGeometry.parseOsmMapWays(xml).single()
        assertEquals(130, way.maxspeed)
        assertEquals(90, way.maxspeedHgv)
        assertNull(way.maxspeedBus)
    }
}
