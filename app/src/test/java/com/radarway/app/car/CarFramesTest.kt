package com.radarway.app.car

import com.radarway.app.audio.ProximityState
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertType
import com.radarway.app.core.DriverLocation
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.Radar
import com.radarway.app.core.RadarKind
import com.radarway.app.core.SabreAlert
import com.radarway.app.drive.NavHud
import com.radarway.app.nav.RouteCandidate
import com.radarway.app.nav.RouteKind
import com.radarway.app.nav.RouteOption
import com.radarway.app.ui.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarFramesTest {

    private fun radar(lat: Double, lon: Double) = Radar(
        number = "1", kind = RadarKind.ETF, rawKind = "ETF", commissionedRaw = "",
        vmaKmh = null, lat = lat, lon = lon
    )

    private fun alert(lat: Double, lon: Double, type: AlertType) = SabreAlert(
        source = "waze", id = "a1", type = type, rawType = type.code, lat = lat, lon = lon,
        headingDeg = null, streetName = "", reportTs = 0L, confirmTs = null
    )

    @Test
    fun markerKind_mapsCategoriesToMarkerFamilies() {
        assertEquals(CarMarkerKind.CAMERA, CarFrames.markerKind(AlertCategory.CAMERA))
        assertEquals(CarMarkerKind.POLICE, CarFrames.markerKind(AlertCategory.POLICE))
        assertEquals(CarMarkerKind.HAZARD, CarFrames.markerKind(AlertCategory.ROAD_HAZARD))
        assertEquals(CarMarkerKind.HAZARD, CarFrames.markerKind(AlertCategory.WEATHER))
        assertEquals(CarMarkerKind.HAZARD, CarFrames.markerKind(AlertCategory.ACCIDENT))
        assertEquals(CarMarkerKind.HAZARD, CarFrames.markerKind(AlertCategory.TRAFFIC))
        assertEquals(CarMarkerKind.HAZARD, CarFrames.markerKind(AlertCategory.OTHER))
    }

    @Test
    fun markers_keepOnlyWhatIsWithinTheHorizonNearestFirst() {
        val origin = LatLon(48.0, 3.0)
        val dLat = 100.0 / CarProjection.METERS_PER_DEG_LAT // 100 m per step
        val markers = CarFrames.markers(
            radars = listOf(radar(48.0 + 3 * dLat, 3.0), radar(48.0 + 40 * dLat, 3.0)),
            alerts = listOf(alert(48.0 + dLat, 3.0, AlertType.POLICE_VISIBLE)),
            position = origin,
            maxMeters = 1_500.0
        )

        assertEquals(2, markers.size)
        assertEquals(CarMarkerKind.POLICE, markers[0].kind)
        assertEquals(100.0, markers[0].distanceMeters, 2.0)
        assertEquals(CarMarkerKind.CAMERA, markers[1].kind)
        assertEquals(300.0, markers[1].distanceMeters, 3.0)
    }

    @Test
    fun markers_defaultHorizonCoversTheWholeViewport() {
        // The nearest official radar to Evry is ~1.8 km away: it must still reach the frame (the
        // renderer culls to the visible viewport), only something 30 km away is dropped.
        val origin = LatLon(48.629, 2.441)
        val dLat = 2000.0 / CarProjection.METERS_PER_DEG_LAT
        val markers = CarFrames.markers(
            radars = listOf(radar(48.629 + dLat, 2.441), radar(48.629 + 15 * dLat, 2.441)),
            alerts = emptyList(),
            position = origin
        )
        assertEquals(1, markers.size)
        assertEquals(2000.0, markers[0].distanceMeters, 5.0)
    }

    @Test
    fun alertOf_buildsTheNearestProximityBanner() {
        val camera = alert(48.63, 2.44, AlertType.FIXED_CAMERA).copy(origin = SabreAlert.Origin.OFFICIAL_CSV)
        val state = ProximityState(
            alertKey = "k",
            alert = camera,
            distanceMeters = 320.0,
            level = ProximityLevel.RED,
            bearingDeg = 10.0
        )
        val previous = UiText.languageCode
        try {
            UiText.languageCode = "fr"
            val fr = CarFrames.alertOf(state)!!
            assertEquals(CarMarkerKind.CAMERA, fr.kind)
            assertEquals("Radar fixe", fr.title)
            assertEquals(320.0, fr.distanceMeters, 1e-9)
            assertEquals(LatLon(48.63, 2.44), fr.position)
            UiText.languageCode = "en"
            assertEquals("Speed camera", CarFrames.alertOf(state)!!.title)
        } finally {
            UiText.languageCode = previous
        }
        assertNull(CarFrames.alertOf(null))
    }

    @Test
    fun build_carriesTheHudTextsAndTheProximityAlert() {
        val hud = NavHud(
            instruction = "Tournez à droite", distanceToManeuverMeters = 120.0,
            remainingMeters = 4300.0, remainingSeconds = 540.0, offRoute = false,
            maneuverType = 10, nextInstruction = "Puis tout droit", nextManeuverType = 8,
            maneuverPoint = LatLon(48.001, 3.0)
        )
        val option = RouteOption(
            kind = RouteKind.FASTEST,
            candidate = RouteCandidate(
                distanceMeters = 2000.0, durationSeconds = 180.0,
                geometry = listOf(LatLon(48.0, 3.0), LatLon(48.001, 3.0)),
                steps = emptyList()
            )
        )
        val state = ProximityState(
            alertKey = "k", alert = alert(48.0, 3.001, AlertType.POLICE_VISIBLE),
            distanceMeters = 250.0, level = ProximityLevel.ORANGE, bearingDeg = 90.0
        )
        val frame = CarFrames.build(
            location = DriverLocation(48.0, 3.0, headingDeg = 0.0, speedMps = 5f, altitudeM = null, accuracyM = 5f, timestampMs = 0L),
            hud = hud, option = option, radars = emptyList(), alerts = emptyList(),
            speedLimitKmh = 50, overSpeed = false, proximityStates = listOf(state)
        )
        assertEquals("Tournez à droite", frame.instruction)
        assertEquals(120.0, frame.distanceToManeuverMeters, 1e-9)
        assertEquals(10, frame.maneuverType)
        assertEquals("Puis tout droit", frame.nextInstruction)
        assertEquals(8, frame.nextManeuverType)
        assertEquals(4300.0, frame.remainingMeters, 1e-9)
        assertEquals(540.0, frame.remainingSeconds, 1e-9)
        assertEquals(CarMarkerKind.POLICE, frame.alert!!.kind)
        assertEquals(ProximityLevel.ORANGE, frame.alert!!.level)
    }

    @Test
    fun markers_withoutPositionAreAllReturned() {
        val markers = CarFrames.markers(
            radars = listOf(radar(48.0, 3.0)),
            alerts = listOf(alert(49.0, 3.0, AlertType.HAZARD_ON_ROAD)),
            position = null
        )
        assertEquals(2, markers.size)
    }

    @Test
    fun nearestIndex_scansForwardAndPicksTheClosestRoutePoint() {
        val route = (0..20).map { LatLon(48.0 + it * 0.0001, 3.0) } // ~11 m per step, ~220 m
        val near = LatLon(48.0 + 10.2 * 0.0001, 3.0)

        val idx = CarFrames.nearestIndex(route, near, fromIndex = 0)

        assertEquals(10, idx)
    }

    @Test
    fun nearestIndex_doesNotJumpBackToAnEarlyLoopOfTheRoute() {
        // Route point 0 is the same place as point 50 (out-and-back loop).
        val route = (0..60).map { LatLon(48.0 + (if (it <= 30) it else 60 - it) * 0.0001, 3.0) }
        val idx = CarFrames.nearestIndex(route, LatLon(48.0, 3.0), fromIndex = 40)
        assertTrue("should stay near the end of the route, was $idx", idx >= 40)
    }

    @Test
    fun nearestIndex_withoutPositionOrRouteIsHarmless() {
        assertEquals(0, CarFrames.nearestIndex(emptyList(), LatLon(48.0, 3.0)))
        val route = (0..5).map { LatLon(48.0 + it * 0.001, 3.0) }
        assertEquals(2, CarFrames.nearestIndex(route, null, fromIndex = 2))
    }

    @Test
    fun build_collectsNavigationStateIntoOneFrame() {
        val location = DriverLocation(48.0008, 3.0, headingDeg = 45.0, speedMps = 20f, altitudeM = null, accuracyM = 5f, timestampMs = 0L)
        val hud = NavHud(
            instruction = "Turn right", distanceToManeuverMeters = 250.0, remainingMeters = 1200.0,
            remainingSeconds = 95.0, offRoute = false, maneuverType = 15,
            maneuverPoint = LatLon(48.001, 3.0005)
        )
        val option = RouteOption(
            kind = RouteKind.FASTEST,
            candidate = RouteCandidate(
                distanceMeters = 2000.0, durationSeconds = 180.0,
                geometry = listOf(LatLon(48.0, 3.0), LatLon(48.001, 3.0), LatLon(48.002, 3.0)),
                steps = emptyList()
            )
        )

        val frame = CarFrames.build(
            location = location, hud = hud, option = option,
            radars = listOf(radar(48.003, 3.0)), alerts = emptyList(),
            speedLimitKmh = 80, overSpeed = true
        )

        assertTrue(frame.navigating)
        assertEquals(45.0, frame.headingDeg, 1e-9)
        assertEquals(20.0, frame.speedMps!!, 1e-6)
        assertEquals(3, frame.route.size)
        assertEquals(1, frame.routeStartIndex)
        assertEquals(LatLon(48.001, 3.0005), frame.maneuverPoint)
        assertEquals(1, frame.markers.size)
        assertEquals(80, frame.speedLimitKmh)
        assertTrue(frame.overSpeed)
    }

    @Test
    fun build_carriesTheDirectionsConnectorTrafficAndFuelLayers() {
        val segment = com.radarway.app.core.TrafficSegment(
            listOf(LatLon(48.0, 3.0), LatLon(48.001, 3.0)),
            com.radarway.app.core.TrafficLevel.SLOW,
            0.5
        )
        val fuel = CarFuelMarker(LatLon(48.002, 3.001), "Gazole 1.879", com.radarway.app.core.FuelType.GAZOLE, 1.879)
        val frame = CarFrames.build(
            location = DriverLocation(48.0, 3.0, headingDeg = 0.0, speedMps = 5f, altitudeM = null, accuracyM = 5f, timestampMs = 0L),
            hud = null, option = null, radars = emptyList(), alerts = emptyList(),
            speedLimitKmh = null, overSpeed = false,
            thenLabel = CarNav.thenWord("fr"), traffic = listOf(segment), fuel = listOf(fuel)
        )
        assertEquals("puis", frame.thenLabel)
        assertEquals(1, frame.traffic.size)
        assertEquals(1, frame.fuel.size)
        assertEquals("Gazole 1.879", frame.fuel[0].label)
    }

    @Test
    fun markerCache_reusesTheSelectionUntilListsOrCellChange() {
        val cache = CarMarkerCache()
        val radars = listOf(radar(48.6295, 2.441), radar(48.95, 2.441)) // near + ~35 km away
        val alerts = listOf(alert(48.6305, 2.4415, AlertType.HAZARD_ON_ROAD))
        val first = cache.markers(radars, alerts, LatLon(48.629, 2.441))
        assertEquals(2, first.size)
        // Same list instances, same ~500 m cell: the cached list is returned as-is.
        assertTrue(first === cache.markers(radars, alerts, LatLon(48.6294, 2.4411)))
        // Moved to another cell: recomputed (the far radar is still outside the horizon).
        val moved = cache.markers(radars, alerts, LatLon(48.65, 2.441))
        assertTrue(moved !== first)
        assertEquals(2, moved.size)
        // Changed alert list: recomputed from the new list.
        val second = cache.markers(radars, emptyList(), LatLon(48.65, 2.441))
        assertTrue(second !== moved)
        assertEquals(1, second.size)
        // No position: every marker (no cache).
        assertEquals(3, cache.markers(radars, alerts, null).size)
    }

    @Test
    fun build_usesTheMarkerCacheWhenProvided() {
        val cache = CarMarkerCache()
        val radars = listOf(radar(48.0005, 3.0))
        val first = CarFrames.build(
            location = DriverLocation(48.0, 3.0, headingDeg = 0.0, speedMps = 5f, altitudeM = null, accuracyM = 5f, timestampMs = 0L),
            hud = null, option = null, radars = radars, alerts = emptyList(),
            speedLimitKmh = null, overSpeed = false, markerCache = cache
        )
        assertEquals(1, first.markers.size)
        val second = CarFrames.build(
            location = DriverLocation(48.0001, 3.0001, headingDeg = 0.0, speedMps = 5f, altitudeM = null, accuracyM = 5f, timestampMs = 1000L),
            hud = null, option = null, radars = radars, alerts = emptyList(),
            speedLimitKmh = null, overSpeed = false, markerCache = cache
        )
        assertTrue(first.markers === second.markers)
    }

    @Test
    fun build_withoutNavigationHasNoRouteAndIsIdle() {
        val frame = CarFrames.build(
            location = DriverLocation(48.0, 3.0, headingDeg = null, speedMps = null, altitudeM = null, accuracyM = null, timestampMs = 0L),
            hud = null, option = null, radars = emptyList(), alerts = emptyList(),
            speedLimitKmh = null, overSpeed = false
        )

        assertFalse(frame.navigating)
        assertTrue(frame.route.isEmpty())
        assertNull(frame.maneuverPoint)
        assertEquals(0.0, frame.headingDeg, 1e-9)
    }
}
