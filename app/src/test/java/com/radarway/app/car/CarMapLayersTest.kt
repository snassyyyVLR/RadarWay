package com.radarway.app.car

import com.radarway.app.core.FuelStation
import com.radarway.app.core.FuelType
import com.radarway.app.core.LatLon
import com.radarway.app.core.TrafficLevel
import com.radarway.app.core.TrafficSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Car map traffic / fuel layer helpers (same data and labels as the phone map). */
class CarMapLayersTest {

    private fun station(id: String, lat: Double, lon: Double, vararg prices: Pair<FuelType, Double>) =
        FuelStation(id = id, lat = lat, lon = lon, prices = prices.toMap())

    @Test
    fun fuelMarkers_useTheFirstEnabledFuelTheStationSellsNearestFirst() {
        val near = LatLon(48.0, 3.0)
        val far = station("a", 48.02, 3.0, FuelType.SP95 to 1.859)
        val close = station("b", 48.005, 3.0, FuelType.GAZOLE to 1.879, FuelType.SP95 to 1.799)
        val noPrice = station("c", 48.002, 3.0)

        val markers = CarMapLayers.fuelMarkers(
            listOf(far, close, noPrice),
            listOf(FuelType.GAZOLE, FuelType.SP95),
            near
        )
        assertEquals(2, markers.size)
        assertEquals("Gazole 1.879", markers[0].label)
        assertEquals("SP95 1.859", markers[1].label)
        assertEquals(FuelType.GAZOLE, markers[0].fuel)

        // The first enabled fuel the station sells leads the label.
        val sp95First = CarMapLayers.fuelMarkers(
            listOf(close), listOf(FuelType.SP95, FuelType.GAZOLE), near
        )
        assertEquals("SP95 1.799", sp95First.single().label)

        // Limit and empty fuel list.
        assertEquals(1, CarMapLayers.fuelMarkers(listOf(far, close), listOf(FuelType.GAZOLE, FuelType.SP95), near, limit = 1).size)
        assertTrue(CarMapLayers.fuelMarkers(listOf(far, close), emptyList(), near).isEmpty())
        // Without a reference position the input order is kept.
        val unordered = CarMapLayers.fuelMarkers(listOf(far, close), listOf(FuelType.GAZOLE, FuelType.SP95), null)
        assertEquals("SP95 1.859", unordered[0].label)
    }

    @Test
    fun fuelLabel_matchesThePhoneMapFormat() {
        val s = station("s", 48.0, 3.0, FuelType.E10 to 1.7429, FuelType.GAZOLE to 1.8799)
        assertEquals("Gazole 1.880", CarMapLayers.fuelLabel(s, listOf(FuelType.GAZOLE, FuelType.E10)))
        assertEquals("E10 1.743", CarMapLayers.fuelLabel(s, listOf(FuelType.E10)))
        assertEquals(null, CarMapLayers.fuelLabel(s, listOf(FuelType.SP98)))
        assertEquals(null, CarMapLayers.fuelLabel(station("n", 48.0, 3.0), listOf(FuelType.GAZOLE)))
    }

    @Test
    fun fuelPriceLine_listsEveryEnabledFuelWithAPriceOrADash() {
        val s = station("s", 48.0, 3.0, FuelType.GAZOLE to 1.879, FuelType.E10 to 1.7429)
        assertEquals(
            "Gazole 1.879 · E10 1.743 · SP95 —",
            CarMapLayers.fuelPriceLine(s, listOf(FuelType.GAZOLE, FuelType.E10, FuelType.SP95))
        )
    }

    @Test
    fun trafficColors_matchThePhoneMapLayer() {
        assertEquals(0xFF2E9E5B.toInt(), CarMapLayers.trafficColor(TrafficLevel.FREE))
        assertEquals(0xFFF2A03D.toInt(), CarMapLayers.trafficColor(TrafficLevel.SLOW))
        assertEquals(0xFFE53935.toInt(), CarMapLayers.trafficColor(TrafficLevel.JAM))
        assertEquals(0xFF8E1B1B.toInt(), CarMapLayers.trafficColor(TrafficLevel.CLOSED))
    }

    @Test
    fun segmentNear_checksTheFirstMiddleAndLastPoints() {
        val centre = LatLon(48.0, 3.0)
        val inside = TrafficSegment(listOf(LatLon(48.001, 3.001), LatLon(48.002, 3.001)), TrafficLevel.FREE, 1.0)
        assertTrue(CarMapLayers.segmentNear(inside, centre, 2_000.0))

        val farAway = TrafficSegment(listOf(LatLon(49.0, 3.0), LatLon(49.1, 3.0)), TrafficLevel.JAM, 0.1)
        assertFalse(CarMapLayers.segmentNear(farAway, centre, 2_000.0))

        // Long segment crossing the view: its middle point is inside the box.
        val crossing = TrafficSegment(
            listOf(LatLon(47.9, 3.0), LatLon(48.0, 3.0), LatLon(48.1, 3.0)), TrafficLevel.SLOW, 0.5
        )
        assertTrue(CarMapLayers.segmentNear(crossing, centre, 2_000.0))

        assertFalse(CarMapLayers.segmentNear(TrafficSegment(emptyList(), TrafficLevel.FREE, null), centre, 2_000.0))
    }
}
