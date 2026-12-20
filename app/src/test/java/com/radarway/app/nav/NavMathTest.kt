package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavMathTest {

    // Five vertices along the same meridian, 0.001° (~111.2 m) apart.
    private val origin = LatLon(48.0, 2.0)
    private val geometry: List<LatLon> = (0..4).map { LatLon(48.0 + it * 0.001, 2.0) }
    private val segment: Double = Geo.distanceMeters(geometry[0], geometry[1])
    private val total: Double = NavMath.cumulativeDistances(geometry).last()
    private val steps = listOf(
        RouteStep("Head north", "Rue A", 333.0, 30.0, beginIndex = 0, type = 1),
        RouteStep("Turn left onto Rue B", "Rue B", 111.0, 10.0, beginIndex = 3, type = 14)
    )

    @Test
    fun cumulativeDistances_startsAtZeroAndAccumulates() {
        val cum = NavMath.cumulativeDistances(geometry)
        assertEquals(5, cum.size)
        assertEquals(0.0, cum[0], 1e-9)
        for (i in 1..4) {
            assertEquals(i * segment, cum[i], 0.5)
        }
        assertEquals(total, cum.last(), 1e-9)
        assertEquals(0, NavMath.cumulativeDistances(emptyList()).size)
    }

    @Test
    fun driverAtVertexOne_isOnFirstStep_andNextManeuverIsAtVertexThree() {
        val progress = NavMath.progress(geometry, steps, geometry[1], total, 50.0)
        assertEquals(1, progress.nearestIndex)
        assertEquals(0.0, progress.offRouteMeters, 1e-6)
        assertEquals(0, progress.currentStepIndex)
        assertEquals("Head north", progress.currentInstruction)
        // Three segments remain (vertices 1 -> 4).
        assertEquals(3 * segment, progress.remainingMeters, 0.5)
        // Next manoeuvre is at vertex 3: two segments away.
        assertEquals(2 * segment, progress.distanceToNextManeuverMeters, 0.5)
        assertFalse(progress.arrived)
    }

    @Test
    fun driverOnSecondStep_reportsSecondInstruction_andFinalManeuverUsesRemainingDistance() {
        val progress = NavMath.progress(geometry, steps, geometry[3], total, 50.0)
        assertEquals(1, progress.currentStepIndex)
        assertEquals("Turn left onto Rue B", progress.currentInstruction)
        // Last step: no following step, so distance to the next manoeuvre is the remaining distance.
        assertEquals(progress.remainingMeters, progress.distanceToNextManeuverMeters, 1e-6)
        assertEquals(segment, progress.remainingMeters, 0.5)
        // Entirely inside the last step (10 s): the remaining time is that step's duration.
        assertEquals(10.0, progress.remainingSeconds, 0.5)
        assertFalse(progress.arrived)
    }

    @Test
    fun driverAtDestination_isArrived() {
        val progress = NavMath.progress(geometry, steps, geometry[4], total, 50.0)
        assertTrue(progress.arrived)
        assertEquals(0.0, progress.remainingMeters, 1e-6)
        assertEquals(0.0, progress.remainingSeconds, 1e-6)
        assertEquals("Turn left onto Rue B", progress.currentInstruction)
    }

    @Test
    fun driverFarFromTheRoute_isFlaggedOffRoute() {
        val far = Geo.destination(geometry[2], 90.0, 250.0)
        val progress = NavMath.progress(geometry, steps, far, total, 50.0)
        assertTrue(progress.offRouteMeters > NavMath.OFF_ROUTE_METERS)
    }

    @Test
    fun remainingTimeFollowsStepDurations() {
        // Vertex 2 is one third through step 0 (30 s): 20 s left on that step + 10 s for step 1.
        val mid = NavMath.progress(geometry, steps, geometry[2], total, 100.0)
        assertEquals(20.0, mid.remainingSeconds, 0.5)
        // Vertex 1 is two thirds through step 0: 30 * 2/3 + 10 = 30 s.
        val early = NavMath.progress(geometry, steps, geometry[1], total, 100.0)
        assertEquals(30.0, early.remainingSeconds, 0.5)
    }

    @Test
    fun remainingTimeFallsBackToGeometryFractionWithoutSteps() {
        val mid = NavMath.progress(geometry, emptyList(), geometry[2], total, 100.0)
        // Half the geometry remains -> half the duration.
        assertEquals(50.0, mid.remainingSeconds, 1.5)
    }

    @Test
    fun distancesAreScaledToTheBackEndLength() {
        // Back-end says 1000 m although the geometry measures ~444.8 m.
        val progress = NavMath.progress(geometry, steps, geometry[1], 1000.0, 100.0)
        assertEquals(750.0, progress.remainingMeters, 1.0)
        assertEquals(500.0, progress.distanceToNextManeuverMeters, 1.0)
    }

    @Test
    fun emptyGeometry_returnsSafeDefaults() {
        val progress = NavMath.progress(emptyList(), steps, origin, 500.0, 30.0)
        assertFalse(progress.arrived)
        assertEquals(0, progress.nearestIndex)
        assertEquals(0.0, progress.remainingMeters, 1e-9)
        assertTrue(progress.offRouteMeters.isInfinite())
        assertEquals("Head north", progress.currentInstruction)
    }

    @Test
    fun noSteps_stillProducesProgress() {
        val progress = NavMath.progress(geometry, emptyList(), geometry[2], total, 50.0)
        assertEquals(2, progress.nearestIndex)
        assertEquals("", progress.currentInstruction)
        assertEquals(0, progress.currentStepIndex)
        assertEquals(progress.remainingMeters, progress.distanceToNextManeuverMeters, 1e-6)
    }
}
