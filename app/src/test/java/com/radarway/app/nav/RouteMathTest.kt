package com.radarway.app.nav

import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteMathTest {

    private fun line(offsetLat: Double, km: Double, points: Int = 12): List<LatLon> {
        val out = ArrayList<LatLon>(points)
        for (i in 0 until points) {
            out += LatLon(48.0 + offsetLat + (km / 111.0) * i / (points - 1), 2.0)
        }
        return out
    }

    private fun candidate(
        km: Double,
        seconds: Double,
        offsetLat: Double = 0.0,
        steps: List<RouteStep> = emptyList()
    ): RouteCandidate = RouteCandidate(
        distanceMeters = km * 1000.0,
        durationSeconds = seconds,
        geometry = line(offsetLat, km),
        steps = steps
    )

    // ----------------------------------------------------------------------------------------
    // Driving duration calibration
    // ----------------------------------------------------------------------------------------

    @Test
    fun calibrate_scalesDrivingDurationsAndSteps_butNeverWalking() {
        val steps = listOf(RouteStep("Turn left", "D 23", 100.0, 100.0, 0))
        val driving = RouteMath.calibrate(candidate(10.0, 1000.0, steps = steps), TravelMode.DRIVING)
        assertEquals(1000.0 * RouteMath.DRIVING_TIME_FACTOR, driving.durationSeconds, 1e-9)
        assertEquals(100.0 * RouteMath.DRIVING_TIME_FACTOR, driving.steps.single().durationSeconds, 1e-9)
        assertEquals(10_000.0, driving.distanceMeters, 1e-9)

        val walking = RouteMath.calibrate(candidate(10.0, 1000.0, steps = steps), TravelMode.WALKING)
        assertEquals(1000.0, walking.durationSeconds, 1e-9)
        assertEquals(100.0, walking.steps.single().durationSeconds, 1e-9)
    }

    @Test
    fun drivingCalibration_matchesTheReferenceTrip() {
        // Sergines → Évry (89140): Valhalla 16.4 min, Google Maps 12 / Waze 11 → ~11.8 min.
        val valhalla = candidate(10.958, 16.4 * 60.0)
        val calibrated = RouteMath.calibrate(valhalla, TravelMode.DRIVING)
        assertEquals(11.8, calibrated.durationSeconds / 60.0, 0.3)
    }

    // ----------------------------------------------------------------------------------------
    // Classification into the four option kinds
    // ----------------------------------------------------------------------------------------

    @Test
    fun buildOptions_driving_producesFourDistinctKinds() {
        val candidates = listOf(
            candidate(11.0, 1000.0, offsetLat = 0.00),  // fastest
            candidate(9.0, 1300.0, offsetLat = 0.10),   // shortest, slow and thirsty (low avg speed)
            candidate(12.0, 1100.0, offsetLat = 0.20),  // moderate speed → lowest fuel estimate
            candidate(11.5, 1050.0, offsetLat = 0.30)   // safest
        )
        val risk = mapOf(0 to 40.0, 10 to 30.0, 20 to 25.0, 30 to 15.0)
        val options = RouteMath.buildOptions(candidates, TravelMode.DRIVING, includeRisk = true) { c ->
            risk[Math.round((c.geometry.first().lat - 48.0) * 100.0).toInt()] ?: 50.0
        }

        assertEquals(4, options.size)
        assertEquals(RouteKind.FASTEST, options[0].kind)
        assertEquals(RouteKind.SHORTEST, options[1].kind)
        assertEquals(RouteKind.FUEL_SAVING, options[2].kind)
        assertEquals(RouteKind.LOWEST_RISK, options[3].kind)
        // Calibrated duration is exposed on the option.
        assertEquals(1000.0 * RouteMath.DRIVING_TIME_FACTOR, options[0].durationSeconds, 1e-6)
        assertEquals(RouteKind.SHORTEST, options[1].kind)
        assertEquals(9000.0, options[1].distanceMeters, 1e-6)
    }

    @Test
    fun buildOptions_withoutRiskFlag_hasThreeKinds_butAlwaysContainsFastest() {
        val candidates = listOf(candidate(10.0, 600.0), candidate(12.0, 700.0, offsetLat = 0.1))
        val options = RouteMath.buildOptions(candidates, TravelMode.DRIVING, includeRisk = false) { 0.0 }
        assertEquals(listOf(RouteKind.FASTEST, RouteKind.SHORTEST, RouteKind.FUEL_SAVING), options.map { it.kind })
    }

    @Test
    fun buildOptions_singleCandidate_stillYieldsEveryDrivingKind() {
        val options = RouteMath.buildOptions(listOf(candidate(5.0, 300.0)), TravelMode.DRIVING, includeRisk = true) { 10.0 }
        assertEquals(4, options.size)
        assertTrue(options.all { it.distanceMeters == 5000.0 })
    }

    @Test
    fun buildOptions_walking_hasOnlyFastestAndShortest() {
        val options = RouteMath.buildOptions(
            listOf(candidate(1.0, 720.0), candidate(1.2, 700.0, offsetLat = 0.1)),
            TravelMode.WALKING,
            includeRisk = true
        ) { 0.0 }
        assertEquals(listOf(RouteKind.FASTEST, RouteKind.SHORTEST), options.map { it.kind })
    }

    @Test
    fun buildOptions_empty_returnsEmpty() {
        assertTrue(RouteMath.buildOptions(emptyList(), TravelMode.DRIVING, true) { 0.0 }.isEmpty())
    }

    // ----------------------------------------------------------------------------------------
    // Detour cap: never offer a 50-minute "saving" on a 12-minute trip
    // ----------------------------------------------------------------------------------------

    @Test
    fun lowestRiskAndFuelSaving_neverPickAnAbsurdDetour() {
        val fast = candidate(11.0, 600.0, offsetLat = 0.00)
        val medium = candidate(12.0, 700.0, offsetLat = 0.10)
        val absurd = candidate(30.0, 3000.0, offsetLat = 0.20)
        val risk = mapOf(0 to 80.0, 10 to 40.0, 20 to 0.0)

        val options = RouteMath.buildOptions(listOf(fast, medium, absurd), TravelMode.DRIVING, includeRisk = true) { c ->
            risk[Math.round((c.geometry.first().lat - 48.0) * 100.0).toInt()] ?: 50.0
        }
        val riskOption = options.first { it.kind == RouteKind.LOWEST_RISK }
        val fuelOption = options.first { it.kind == RouteKind.FUEL_SAVING }
        // The 50-minute "safe" route exceeds 1.35 × fastest → it must not be offered.
        assertTrue(
            "LOWEST_RISK chose the absurd detour: ${riskOption.durationSeconds / 60.0} min",
            riskOption.durationSeconds <= 600.0 * RouteMath.MAX_DETOUR_FACTOR
        )
        assertTrue(fuelOption.durationSeconds <= 600.0 * RouteMath.MAX_DETOUR_FACTOR)
        assertNotEquals(30_000.0, riskOption.distanceMeters, 1e-6)
    }

    // ----------------------------------------------------------------------------------------
    // Fuel estimate
    // ----------------------------------------------------------------------------------------

    @Test
    fun fuelUseIndex_prefersMediumSpeedOverHighSpeed() {
        // Same distance: 110 km/h average scores worse (higher index) than 70 km/h.
        val fast = RouteCandidate(10_000.0, 10.0 / 110.0 * 3600.0, line(0.0, 10.0), emptyList())
        val medium = RouteCandidate(10_000.0, 10.0 / 70.0 * 3600.0, line(0.1, 10.0), emptyList())
        assertTrue(RouteMath.fuelUseIndex(fast) > RouteMath.fuelUseIndex(medium))
        // Unitless index, no litres are implied or displayed anywhere.
        assertTrue(RouteMath.fuelUseIndex(medium) > 0.0)
    }

    @Test
    fun avoidTolls_dropsTolledCandidatesWhenATollFreeOneExists() {
        val tolled = candidate(11.0, 700.0, offsetLat = 0.0).copy(hasTolls = true, tollMeters = 8000.0)
        val tolledFast = candidate(10.5, 650.0, offsetLat = 0.1).copy(hasTolls = true, tollMeters = 7500.0)
        val free = candidate(12.5, 800.0, offsetLat = 0.2).copy(hasTolls = false)

        val options = RouteMath.buildOptions(
            listOf(tolled, tolledFast, free),
            TravelMode.DRIVING,
            includeRisk = false,
            avoidTolls = true
        ) { 0.0 }
        assertTrue(options.isNotEmpty())
        assertTrue("no tolled route may be offered when avoiding tolls", options.none { it.hasTolls })

        // Without the flag the fastest tolled route wins again.
        val all = RouteMath.buildOptions(listOf(tolled, tolledFast, free), TravelMode.DRIVING, false, avoidTolls = false) { 0.0 }
        assertTrue(all.first().hasTolls)
    }

    @Test
    fun avoidTolls_keepsTolledRoutesWhenNoTollFreeAlternativeExists() {
        val tolled = candidate(11.0, 700.0).copy(hasTolls = true, tollMeters = 9000.0)
        val options = RouteMath.buildOptions(listOf(tolled), TravelMode.DRIVING, false, avoidTolls = true) { 0.0 }
        assertTrue(options.isNotEmpty())
        assertTrue("only the tolled route exists, so it is still offered (with its Tolls badge)", options.all { it.hasTolls })
    }

    @Test
    fun tollCostEstimate_isDerivedFromTollMeters() {
        val tolled = candidate(11.0, 700.0).copy(hasTolls = true, tollMeters = 50_000.0)
        val option = RouteOption(RouteKind.FASTEST, tolled)
        // 50 km of toll road at the APRR class-1 median rate (0.096 €/km).
        assertEquals(4.8, option.tollCostEur ?: -1.0, 1e-9)
        val free = RouteOption(RouteKind.SHORTEST, candidate(11.0, 700.0))
        assertNull("a toll-free route carries no price", free.tollCostEur)
        // Too short to price → no invented number (the UI then shows a plain "Tolls" badge).
        val short = RouteOption(RouteKind.FASTEST, candidate(11.0, 700.0).copy(hasTolls = true, tollMeters = 600.0))
        assertNull(short.tollCostEur)
    }

    @Test
    fun dedupe_removesIdenticalCandidates_keepsDistinct() {
        val a = candidate(10.0, 600.0)
        val aCopy = a.copy(durationSeconds = 601.0)
        val b = candidate(11.0, 650.0, offsetLat = 0.1)
        assertEquals(2, RouteMath.dedupe(listOf(a, aCopy, b)).size)
    }

    @Test
    fun riskPer100Km_isExposedOnTheOption() {
        val options = RouteMath.buildOptions(listOf(candidate(10.0, 600.0)), TravelMode.DRIVING, true) { 33.4 }
        val option = options.firstOrNull { it.kind == RouteKind.LOWEST_RISK }
        assertNotNull(option)
        assertEquals(33, option!!.riskScore)
    }
}
