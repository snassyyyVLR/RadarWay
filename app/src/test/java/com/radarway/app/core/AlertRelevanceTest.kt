package com.radarway.app.core

import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertRelevanceTest {

    // Driver at Sergines; "north" is +lat at 111.32 km/deg, "east" is +lon scaled by cos(lat).
    private val driver = LatLon(48.3417, 3.2613)

    private fun north(lat: Double, meters: Double): Double = lat + meters / 111_320.0
    private fun east(lat: Double, meters: Double): Double =
        meters / (111_320.0 * cos(Math.toRadians(lat)))

    private fun alert(
        id: String,
        lat: Double,
        lon: Double,
        type: AlertType = AlertType.MOBILE_CAMERA
    ) = SabreAlert(
        source = "test",
        id = id,
        type = type,
        rawType = type.code,
        lat = lat,
        lon = lon,
        headingDeg = null,
        streetName = "",
        reportTs = 0L,
        confirmTs = null
    )

    private fun ids(alerts: List<SabreAlert>): List<String> = alerts.map { it.id }

    // ----------------------------------------------------------------------------------------
    // forRoute
    // ----------------------------------------------------------------------------------------

    /** Straight route north from 500 m behind the driver to 2 km ahead of it. */
    private fun straightRouteFromBehind(): List<LatLon> {
        val lon = 3.2613
        return listOf(
            LatLon(north(driver.lat, -500.0), lon),
            LatLon(north(driver.lat, 500.0), lon),
            LatLon(north(driver.lat, 2_000.0), lon)
        )
    }

    @Test
    fun forRoute_keepsAlertOnTheRouteAhead() {
        val route = straightRouteFromBehind()
        val onRoute = alert("on", north(driver.lat, 600.0), 3.2613)
        assertEquals(listOf("on"), ids(AlertRelevance.forRoute(driver, listOf(onRoute), route)))
    }

    @Test
    fun forRoute_dropsAlertOnAnotherRoad() {
        val route = straightRouteFromBehind()
        // 300 m east of the route, on a parallel street.
        val elsewhere = alert("far", north(driver.lat, 600.0), 3.2613 + east(driver.lat, 300.0))
        assertTrue(AlertRelevance.forRoute(driver, listOf(elsewhere), route).isEmpty())
    }

    @Test
    fun forRoute_dropsAlertAlreadyPassed() {
        val route = straightRouteFromBehind()
        val passed = alert("behind", north(driver.lat, -200.0), 3.2613)
        val fresh = alert("ahead", north(driver.lat, 300.0), 3.2613)
        // "behind" is 200 m behind the driver on the route → not worth an alert anymore.
        assertEquals(listOf("ahead"), ids(AlertRelevance.forRoute(driver, listOf(passed, fresh), route)))
    }

    @Test
    fun forRoute_keepsAlertJustBehindWithinTolerance() {
        val route = straightRouteFromBehind()
        val justBehind = alert("just", north(driver.lat, -20.0), 3.2613)
        assertEquals(listOf("just"), ids(AlertRelevance.forRoute(driver, listOf(justBehind), route)))
    }

    @Test
    fun forRoute_keepsAlertNearAnUpcomingTurn() {
        // Route: north 922 m, then a right-angle turn east.
        val turnLat = north(driver.lat, 922.0)
        val route = listOf(
            driver,
            LatLon(turnLat, 3.2613),
            LatLon(turnLat, 3.2613 + east(turnLat, 1_000.0))
        )
        // 150 m west of the junction: off the route, but close enough to be on the road being
        // turned onto (or a jittery report at the junction).
        val atJunction = alert("junction", turnLat, 3.2613 - east(turnLat, 150.0))
        // 600 m further along the eastbound leg and 150 m south of it: no junction there → dropped.
        val offLeg = alert("off", turnLat - 150.0 / 111_320.0, 3.2613 + east(turnLat, 600.0))
        assertEquals(
            listOf("junction"),
            ids(AlertRelevance.forRoute(driver, listOf(atJunction, offLeg), route))
        )
    }

    @Test
    fun forRoute_returnsAlertsUnchangedWithoutUsableRoute() {
        val alerts = listOf(
            alert("a", north(driver.lat, 300.0), 3.2613),
            alert("b", north(driver.lat, 600.0), 3.2613 + east(driver.lat, 400.0))
        )
        assertEquals(2, AlertRelevance.forRoute(driver, alerts, emptyList()).size)
        assertEquals(2, AlertRelevance.forRoute(driver, alerts, listOf(driver)).size)
        // Unusable driver position the same.
        assertEquals(2, AlertRelevance.forRoute(LatLon(Double.NaN, 0.0), alerts, straightRouteFromBehind()).size)
    }

    // ----------------------------------------------------------------------------------------
    // forRoad (free driving)
    // ----------------------------------------------------------------------------------------

    private fun currentRoad(): RoadLine = RoadLine(
        id = "1",
        highway = "secondary",
        name = "D 976",
        points = listOf(LatLon(north(driver.lat, -500.0), 3.2613), LatLon(north(driver.lat, 2_000.0), 3.2613))
    )

    @Test
    fun forRoad_keepsAlertOnTheCurrentRoad() {
        val onRoad = alert("on", north(driver.lat, 700.0), 3.2613)
        val result = AlertRelevance.forRoad(driver, 0.0, listOf(onRoad), listOf(currentRoad()))
        assertEquals(listOf("on"), ids(result))
    }

    @Test
    fun forRoad_dropsAlertOnAnotherRoadBesideTheDriver() {
        // 300 m east on a parallel street: not on the current road and 90° away from the heading.
        val beside = alert("beside", driver.lat, 3.2613 + east(driver.lat, 300.0))
        val result = AlertRelevance.forRoad(driver, 0.0, listOf(beside), listOf(currentRoad()))
        assertTrue(result.isEmpty())
    }

    @Test
    fun forRoad_keepsAlertAheadInTheForwardCone() {
        // 200 m ahead and 80 m to the left of the current road: inside the +-45° forward cone.
        val aheadLeft = alert("cone", north(driver.lat, 200.0), 3.2613 - east(driver.lat, 80.0))
        val result = AlertRelevance.forRoad(driver, 0.0, listOf(aheadLeft), listOf(currentRoad()))
        assertEquals(listOf("cone"), ids(result))
    }

    @Test
    fun forRoad_withoutRoadGeometry_usesTheForwardCone() {
        val ahead = alert("ahead", north(driver.lat, 300.0), 3.2613)
        val behind = alert("behind", north(driver.lat, -300.0), 3.2613)
        val result = AlertRelevance.forRoad(driver, 0.0, listOf(ahead, behind), emptyList())
        assertEquals(listOf("ahead"), ids(result))
    }

    @Test
    fun forRoad_withoutRoadGeometryNorHeading_keepsEverything() {
        val alerts = listOf(
            alert("a", north(driver.lat, 300.0), 3.2613),
            alert("b", north(driver.lat, -300.0), 3.2613 + east(driver.lat, 200.0))
        )
        assertEquals(2, AlertRelevance.forRoad(driver, null, alerts, emptyList()).size)
    }

    @Test
    fun forRoad_ignoresNonDrivableRoadsForTheCurrentRoad() {
        val footway = RoadLine(
            id = "2",
            highway = "footway",
            name = null,
            points = listOf(LatLon(driver.lat, 3.2613), LatLon(north(driver.lat, 500.0), 3.2613))
        )
        // Only a footway at the driver's position: no "current road", heading west → the alert
        // 300 m north is outside the cone and must be dropped.
        val northAlert = alert("n", north(driver.lat, 300.0), 3.2613)
        val result = AlertRelevance.forRoad(driver, 270.0, listOf(northAlert), listOf(footway))
        assertTrue(result.isEmpty())
    }
}
