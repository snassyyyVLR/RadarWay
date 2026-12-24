package com.radarway.app.map

import com.radarway.app.core.FuelStation
import com.radarway.app.core.FuelType
import com.radarway.app.core.LatLon
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** GeoJSON and icon-id checks for the fuel-price plate layer ([buildFuelFeatureCollection]). */
class FuelMapMarkersTest {

    private fun station(
        id: String,
        lat: Double,
        lon: Double,
        prices: Map<FuelType, Double>
    ): FuelStation = FuelStation(id = id, lat = lat, lon = lon, prices = prices)

    private fun iconsOf(json: String): Set<String> {
        val features = JSONObject(json).getJSONArray("features")
        val icons = HashSet<String>()
        for (i in 0 until features.length()) {
            icons.add(features.getJSONObject(i).getJSONObject("properties").getString("icon"))
        }
        return icons
    }

    @Test
    fun propertiesAndCoordinates_forTwoStations() {
        val stations = listOf(
            station("s1", 48.8566, 2.3522, mapOf(FuelType.GAZOLE to 1.879)),
            station("s2", 48.8600, 2.3600, mapOf(FuelType.GAZOLE to 1.912))
        )
        val root = JSONObject(buildFuelFeatureCollection(stations, listOf(FuelType.GAZOLE), near = null))
        assertEquals("FeatureCollection", root.getString("type"))
        val features = root.getJSONArray("features")
        assertEquals(2, features.length())

        val first = features.getJSONObject(0)
        val props = first.getJSONObject("properties")
        assertEquals("s1", props.getString("id"))
        assertEquals("Gazole 1.879", props.getString("label"))
        assertEquals("1.879", props.getString("price"))
        assertEquals("rw_fuel_gazole_1879", props.getString("icon"))
        assertEquals(fuelIconId(FuelType.GAZOLE, 1.879), props.getString("icon"))
        val geometry = first.getJSONObject("geometry")
        assertEquals("Point", geometry.getString("type"))
        val coords = geometry.getJSONArray("coordinates")
        assertEquals(2.3522, coords.getDouble(0), 1e-9)
        assertEquals(48.8566, coords.getDouble(1), 1e-9)

        val second = features.getJSONObject(1).getJSONObject("properties")
        assertEquals("s2", second.getString("id"))
        assertEquals("1.912", second.getString("price"))
        assertEquals("rw_fuel_gazole_1912", second.getString("icon"))
    }

    @Test
    fun labelUsesTheFirstEnabledFuelTheStationSells_primaryFirst() {
        val both = station(
            "s1", 48.85, 2.35,
            mapOf(FuelType.GAZOLE to 1.879, FuelType.E85 to 1.049)
        )
        // My Car = E85: orderedFuels puts E85 first → the label is the E85 price even though
        // Gazole is enabled and more expensive.
        val e85First = JSONObject(
            buildFuelFeatureCollection(listOf(both), listOf(FuelType.E85, FuelType.GAZOLE), near = null)
        )
        val props = e85First.getJSONArray("features").getJSONObject(0).getJSONObject("properties")
        assertEquals("E85 1.049", props.getString("label"))
        assertEquals("1.049", props.getString("price"))
        assertEquals("rw_fuel_e85_1049", props.getString("icon"))

        // Primary (E85) missing at a station → falls back to the next enabled fuel it sells.
        val gazoleOnly = station("s2", 48.86, 2.36, mapOf(FuelType.GAZOLE to 1.879))
        val fallback = JSONObject(
            buildFuelFeatureCollection(listOf(gazoleOnly), listOf(FuelType.E85, FuelType.GAZOLE), near = null)
        )
        val fb = fallback.getJSONArray("features").getJSONObject(0).getJSONObject("properties")
        assertEquals("Gazole 1.879", fb.getString("label"))
        assertEquals("1.879", fb.getString("price"))
        assertEquals("rw_fuel_gazole_1879", fb.getString("icon"))
    }

    @Test
    fun stationWithoutEnabledPrice_isSkipped() {
        val gazoleOnly = station("s1", 48.85, 2.35, mapOf(FuelType.GAZOLE to 1.879))
        val sp98Only = station("s2", 48.86, 2.36, mapOf(FuelType.SP98 to 1.989))
        val root = JSONObject(
            buildFuelFeatureCollection(listOf(gazoleOnly, sp98Only), listOf(FuelType.SP98), near = null)
        )
        val features = root.getJSONArray("features")
        assertEquals(1, features.length())
        val props = features.getJSONObject(0).getJSONObject("properties")
        assertEquals("s2", props.getString("id"))
        assertEquals("rw_fuel_sp98_1989", props.getString("icon"))
    }

    @Test
    fun nearAndLimit_keepsNearestInDistanceOrder() {
        val far = station("far", 48.80, 2.35, mapOf(FuelType.GAZOLE to 1.879))
        val mid = station("mid", 48.86, 2.35, mapOf(FuelType.GAZOLE to 1.879))
        val here = station("here", 48.85, 2.35, mapOf(FuelType.GAZOLE to 1.879))
        val root = JSONObject(
            buildFuelFeatureCollection(
                listOf(far, mid, here),
                listOf(FuelType.GAZOLE),
                near = LatLon(48.85, 2.35),
                limit = 2
            )
        )
        val features = root.getJSONArray("features")
        assertEquals(2, features.length())
        assertEquals("here", features.getJSONObject(0).getJSONObject("properties").getString("id"))
        assertEquals("mid", features.getJSONObject(1).getJSONObject("properties").getString("id"))
    }

    @Test
    fun zeroOrNegativeLimit_andEmptyInput_produceNoFeatures() {
        val stations = listOf(station("s1", 48.85, 2.35, mapOf(FuelType.GAZOLE to 1.879)))
        val zero = JSONObject(buildFuelFeatureCollection(stations, listOf(FuelType.GAZOLE), null, limit = 0))
        assertEquals("FeatureCollection", zero.getString("type"))
        assertEquals(0, zero.getJSONArray("features").length())
        val negative = JSONObject(buildFuelFeatureCollection(stations, listOf(FuelType.GAZOLE), null, limit = -3))
        assertEquals(0, negative.getJSONArray("features").length())
        val empty = JSONObject(buildFuelFeatureCollection(emptyList(), listOf(FuelType.GAZOLE), null))
        assertEquals("FeatureCollection", empty.getString("type"))
        assertEquals(0, empty.getJSONArray("features").length())
    }

    @Test
    fun fuelIconId_stripsTheDecimalDot() {
        assertEquals("rw_fuel_gazole_1879", fuelIconId(FuelType.GAZOLE, 1.879))
        assertEquals("rw_fuel_sp95_2000", fuelIconId(FuelType.SP95, 2.0))
        assertEquals("rw_fuel_gplc_1500", fuelIconId(FuelType.GPLC, 1.5))
        assertEquals("rw_fuel_e10_1049", fuelIconId(FuelType.E10, 1.049))
        assertTrue(fuelIconId(FuelType.SP98, 1.989).startsWith(MarkerImages.FUEL_PREFIX))
    }

    @Test
    fun fuelIconSpecs_mapsEachIdToLabelAndShortPrice_firstEnabledFuelWins() {
        val both = station("s1", 48.85, 2.35, mapOf(FuelType.GAZOLE to 1.879, FuelType.E85 to 1.049))
        val gazoleOnly = station("s2", 48.86, 2.36, mapOf(FuelType.GAZOLE to 1.852))
        val noneEnabled = station("s3", 48.87, 2.37, mapOf(FuelType.SP98 to 1.989))
        val specs = fuelIconSpecs(
            listOf(both, gazoleOnly, noneEnabled),
            listOf(FuelType.E85, FuelType.GAZOLE)
        )
        assertEquals(
            mapOf(
                "rw_fuel_e85_1049" to ("E85" to "1.049"),
                "rw_fuel_gazole_1852" to ("Gazole" to "1.852")
            ),
            specs
        )
        // A repeated (fuel, price) pair collapses into one id.
        val duplicate = fuelIconSpecs(
            listOf(gazoleOnly, station("s4", 48.88, 2.38, mapOf(FuelType.GAZOLE to 1.852))),
            listOf(FuelType.GAZOLE)
        )
        assertEquals(mapOf("rw_fuel_gazole_1852" to ("Gazole" to "1.852")), duplicate)
    }

    @Test
    fun fuelIconSpecs_matchesTheIconsUsedByTheFeatures() {
        val stations = listOf(
            station("s1", 48.85, 2.35, mapOf(FuelType.GAZOLE to 1.879, FuelType.E85 to 1.049)),
            station("s2", 48.86, 2.36, mapOf(FuelType.GAZOLE to 1.852)),
            station("s3", 48.87, 2.37, mapOf(FuelType.SP98 to 1.989)),
            station("s4", 48.84, 2.34, mapOf(FuelType.SP98 to 1.989))
        )
        val fuels = listOf(FuelType.E85, FuelType.GAZOLE, FuelType.SP98)
        val specs = fuelIconSpecs(stations, fuels)
        val json = buildFuelFeatureCollection(stations, fuels, near = LatLon(48.85, 2.35), limit = 10)
        val featureIcons = iconsOf(json)

        assertEquals(specs.keys, featureIcons)
        val features = JSONObject(json).getJSONArray("features")
        for (i in 0 until features.length()) {
            val props = features.getJSONObject(i).getJSONObject("properties")
            val spec = specs.getValue(props.getString("icon"))
            assertEquals(props.getString("price"), spec.second)
            assertTrue(props.getString("label").startsWith(spec.first))
            assertEquals(props.getString("label"), spec.first + " " + spec.second)
        }
    }
}
