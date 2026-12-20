package com.radarway.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TollMathTest {

    private fun step(
        distanceMeters: Double,
        name: String = "",
        toll: Boolean = false,
        type: Int = 0
    ) = RouteStep(
        instruction = "x",
        name = name,
        distanceMeters = distanceMeters,
        durationSeconds = distanceMeters / 15.0,
        beginIndex = 0,
        type = type,
        toll = toll
    )

    // ----------------------------------------------------------------------------------------
    // Section detection
    // ----------------------------------------------------------------------------------------

    @Test
    fun noTollSteps_noTollMetersNoEstimate() {
        val steps = listOf(step(5_000.0, "D 976"), step(3_000.0, "Rue de la Tour"))
        assertEquals(0.0, TollMath.tollMeters(steps), 0.0)
        assertNull(TollMath.estimateEur(TollMath.tollMeters(steps)))
    }

    @Test
    fun strayFlagOnSlipRoad_isNotATollJourney() {
        // Real Valhalla payload: the roundabout exit before the motorway is flagged `toll` with no
        // street name (0.49 km). On a route that never actually takes the motorway this used to be
        // enough for "hasTolls = true" and a "Tolls ≈ 1 €" badge.
        val steps = listOf(
            step(1_200.0, "D 23"),
            step(490.0, name = "", toll = true, type = 27),
            step(800.0, "D 976")
        )
        assertEquals(0.0, TollMath.tollMeters(steps), 0.0)
        assertNull(TollMath.estimateEur(TollMath.tollMeters(steps)))
    }

    @Test
    fun approachAndExitManoeuvres_areExcludedFromThePaidDistance() {
        // Sampled from the Valhalla /route response for a 37 km trip using the A5:
        //   "Exit the roundabout" 0.49 km [toll, no street name]
        //   "Keep left to take A 5" 13.10 km [toll, street A 5/E 54]
        //   "Take exit" 0.76 km [toll, no street name]
        val steps = listOf(
            step(2_000.0, "D 411"),
            step(490.0, name = "", toll = true, type = 27),
            step(13_100.0, "A 5/E 54", toll = true, type = 24),
            step(760.0, name = "", toll = true, type = 20),
            step(3_000.0, "D 350")
        )
        val sections = TollMath.sections(steps)
        assertEquals(1, sections.size)
        assertEquals(1, sections[0].startIndex)
        assertEquals(3, sections[0].endIndex)
        assertEquals(13_100.0, sections[0].meters, 1e-6)
        assertEquals(13_100.0, TollMath.tollMeters(steps), 1e-6)
    }

    @Test
    fun unnamedRunLongEnough_isKeptAsFallback() {
        // A payload whose toll manoeuvres carry no street names at all still counts when the run
        // itself is long enough to be a real toll road.
        val steps = listOf(step(4_000.0, name = "", toll = true), step(1_000.0, "D 1"))
        assertEquals(4_000.0, TollMath.tollMeters(steps), 1e-6)
    }

    @Test
    fun severalSeparateSections_areSummed() {
        val steps = listOf(
            step(2_000.0, "A 19", toll = true),
            step(5_000.0, "D 976"),
            step(1_500.0, "A 5", toll = true)
        )
        assertEquals(2, TollMath.sections(steps).size)
        assertEquals(3_500.0, TollMath.tollMeters(steps), 1e-6)
    }

    @Test
    fun nonFiniteOrNegativeLengths_doNotPoisonTheDistance() {
        val steps = listOf(
            step(-2_000.0, "A 5", toll = true),
            step(2_500.0, "A 5", toll = true)
        )
        assertEquals(2_500.0, TollMath.tollMeters(steps), 1e-6)
        assertEquals(0.0, TollMath.tollMeters(emptyList()), 0.0)
        assertNull(TollMath.estimateEur(Double.NaN))
    }

    // ----------------------------------------------------------------------------------------
    // Price estimate
    // ----------------------------------------------------------------------------------------

    @Test
    fun priceUsesTheAprrClassOneMedianRate() {
        // 13.1 km × 0.096 €/km = 1.2576 €
        val price = TollMath.estimateEur(13_100.0)
        assertNotNull(price)
        assertEquals(1.2576, price!!, 1e-9)
        // 33.4 km (Sergines → Melun via the A5 toll stretch)
        assertEquals(3.2064, TollMath.estimateEur(33_400.0)!!, 1e-9)
        // 155 km (long motorway trip, whole euros in the UI)
        assertEquals(14.88, TollMath.estimateEur(155_000.0)!!, 1e-9)
    }

    @Test
    fun shortTollStretch_isNotPriced() {
        // Below 1 km a price would be invented: the badge must stay a plain "Tolls".
        assertNull(TollMath.estimateEur(0.0))
        assertNull(TollMath.estimateEur(500.0))
        assertNull(TollMath.estimateEur(999.0))
        assertNotNull(TollMath.estimateEur(1_000.0))
    }

    @Test
    fun minimumFareIsTheSmallestAprrClassOneFare() {
        // 1 km × 0.096 = 0.096 €, but the smallest fare in the APRR grid is 0.20 €.
        assertEquals(TollMath.MIN_FARE_EUR, TollMath.estimateEur(1_000.0)!!, 1e-9)
        assertEquals(0.20, TollMath.estimateEur(1_200.0)!!, 1e-9)
    }

    @Test
    fun formatEur_switchesToWholeEurosAtTen() {
        assertEquals("1.3 €", TollMath.formatEur(1.2576))
        assertEquals("3.2 €", TollMath.formatEur(3.2064))
        assertEquals("9.6 €", TollMath.formatEur(9.6))
        assertEquals("10 €", TollMath.formatEur(10.0))
        assertEquals("12 €", TollMath.formatEur(12.345))
        assertEquals("—", TollMath.formatEur(Double.NaN))
    }
}
