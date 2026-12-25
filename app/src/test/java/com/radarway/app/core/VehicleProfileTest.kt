package com.radarway.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [VehicleProfile] / [VehicleType] (truck & bus routing profile). */
class VehicleProfileTest {

    @Test
    fun vehicleType_fromCode_isForgiving() {
        assertEquals(VehicleType.CAR, VehicleType.fromCode(null))
        assertEquals(VehicleType.CAR, VehicleType.fromCode(""))
        assertEquals(VehicleType.CAR, VehicleType.fromCode("bogus"))
        assertEquals(VehicleType.TRUCK, VehicleType.fromCode("TRUCK"))
        assertEquals(VehicleType.BUS, VehicleType.fromCode(" bus "))
        assertEquals(VehicleType.VAN, VehicleType.fromCode("Van"))
    }

    @Test
    fun costing_mapsEachTypeToItsValhallaModel() {
        assertEquals("auto", VehicleProfile(type = VehicleType.CAR).costing)
        assertEquals("truck", VehicleProfile(type = VehicleType.VAN).costing)
        assertEquals("truck", VehicleProfile(type = VehicleType.TRUCK).costing)
        assertEquals("bus", VehicleProfile(type = VehicleType.BUS).costing)
    }

    @Test
    fun onlyVanAndTruck_sendTheTruckDimensions() {
        assertTrue(VehicleProfile(type = VehicleType.VAN).usesTruckDimensions)
        assertTrue(VehicleProfile(type = VehicleType.TRUCK).usesTruckDimensions)
        assertFalse(VehicleProfile(type = VehicleType.CAR).usesTruckDimensions)
        assertFalse(VehicleProfile(type = VehicleType.BUS).usesTruckDimensions)
    }

    @Test
    fun isHeavy_isFalseOnlyForCar() {
        assertFalse(VehicleProfile(type = VehicleType.CAR).isHeavy)
        assertTrue(VehicleProfile(type = VehicleType.VAN).isHeavy)
        assertTrue(VehicleProfile(type = VehicleType.TRUCK).isHeavy)
        assertTrue(VehicleProfile(type = VehicleType.BUS).isHeavy)
    }

    @Test
    fun presets_haveSensibleDimensions() {
        val van = VehicleProfile.preset(VehicleType.VAN)
        assertEquals(VehicleType.VAN, van.type)
        assertEquals(2.2, van.heightM, 1e-9)
        assertEquals(3.5, van.weightT, 1e-9)
        assertEquals(2, van.axleCount)
        assertFalse(van.hazmat)

        val truck = VehicleProfile.preset(VehicleType.TRUCK)
        assertEquals(VehicleType.TRUCK, truck.type)
        assertEquals(4.0, truck.heightM, 1e-9)
        assertEquals(2.55, truck.widthM, 1e-9)
        assertEquals(12.0, truck.lengthM, 1e-9)
        assertEquals(19.0, truck.weightT, 1e-9)
        assertEquals(11.5, truck.axleLoadT, 1e-9)
        assertEquals(5, truck.axleCount)
        assertFalse(truck.hazmat)

        val bus = VehicleProfile.preset(VehicleType.BUS)
        assertEquals(VehicleType.BUS, bus.type)
        assertEquals(3.2, bus.heightM, 1e-9)
        assertEquals(2, bus.axleCount)
        assertFalse(bus.hazmat)

        val car = VehicleProfile.preset(VehicleType.CAR)
        assertEquals(VehicleType.CAR, car.type)
        // Every preset is inside the bounds.
        for (type in VehicleType.entries) {
            val p = VehicleProfile.preset(type)
            assertEquals(p.clamped(), p)
        }
    }

    @Test
    fun clamped_keepsEveryValueInsideTheBounds() {
        val wild = VehicleProfile(
            type = VehicleType.TRUCK,
            heightM = 99.0, widthM = 0.1, lengthM = 100.0, weightT = -3.0,
            axleLoadT = 50.0, axleCount = 99
        ).clamped()
        assertEquals(VehicleProfile.MAX_HEIGHT_M, wild.heightM, 1e-9)
        assertEquals(VehicleProfile.MIN_WIDTH_M, wild.widthM, 1e-9)
        assertEquals(VehicleProfile.MAX_LENGTH_M, wild.lengthM, 1e-9)
        assertEquals(VehicleProfile.MIN_WEIGHT_T, wild.weightT, 1e-9)
        assertEquals(VehicleProfile.MAX_AXLE_LOAD_T, wild.axleLoadT, 1e-9)
        assertEquals(VehicleProfile.MAX_AXLE_COUNT, wild.axleCount)

        val tiny = VehicleProfile(heightM = 0.0, axleCount = 1).clamped()
        assertEquals(VehicleProfile.MIN_HEIGHT_M, tiny.heightM, 1e-9)
        assertEquals(VehicleProfile.MIN_AXLE_COUNT, tiny.axleCount)

        val normal = VehicleProfile.preset(VehicleType.TRUCK)
        assertEquals(normal, normal.clamped())
    }

    @Test
    fun summaryLabel_describesHeavyVehiclesAndHidesCars() {
        assertNull(VehicleProfile(type = VehicleType.CAR).summaryLabel())
        assertEquals("Bus", VehicleProfile(type = VehicleType.BUS).summaryLabel())
        assertEquals(
            "Truck 4.0 m · 19.0 t",
            VehicleProfile(type = VehicleType.TRUCK, heightM = 4.0, weightT = 19.0).summaryLabel()
        )
        assertEquals(
            "Truck 4.2 m · 26.0 t · hazmat",
            VehicleProfile(type = VehicleType.TRUCK, heightM = 4.2, weightT = 26.0, hazmat = true).summaryLabel()
        )
        assertEquals(
            "Van 2.2 m · 3.5 t",
            VehicleProfile(type = VehicleType.VAN, heightM = 2.2, weightT = 3.5).summaryLabel()
        )
    }

    @Test
    fun snap_roundsOntoTheStepGrid() {
        assertEquals(4.1, VehicleProfile.snap(4.13, 0.1), 1e-9)
        assertEquals(4.0, VehicleProfile.snap(3.96, 0.1), 1e-9)
        assertEquals(2.55, VehicleProfile.snap(2.56, 0.05), 1e-9)
        assertEquals(Double.NaN, VehicleProfile.snap(Double.NaN, 0.1), 0.0)
        assertEquals(7.0, VehicleProfile.snap(7.0, 0.0), 0.0)
    }
}
