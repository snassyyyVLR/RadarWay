package com.radarway.app.car

import androidx.car.app.navigation.model.LaneDirection as CarLaneShape
import androidx.car.app.navigation.model.Maneuver
import com.radarway.app.core.LatLon
import com.radarway.app.nav.LaneDirection
import com.radarway.app.nav.LaneGuidance
import com.radarway.app.nav.LaneInfo
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarNavTest {

    @Test
    fun carManeuver_mapsValhallaTurnTypes() {
        assertEquals(Maneuver.TYPE_DEPART, CarNav.carManeuver(1))
        assertEquals(Maneuver.TYPE_DEPART, CarNav.carManeuver(3))
        assertEquals(Maneuver.TYPE_DESTINATION, CarNav.carManeuver(4))
        assertEquals(Maneuver.TYPE_DESTINATION_RIGHT, CarNav.carManeuver(5))
        assertEquals(Maneuver.TYPE_DESTINATION_LEFT, CarNav.carManeuver(6))
        assertEquals(Maneuver.TYPE_NAME_CHANGE, CarNav.carManeuver(7))
        assertEquals(Maneuver.TYPE_STRAIGHT, CarNav.carManeuver(8))
        assertEquals(Maneuver.TYPE_TURN_SLIGHT_RIGHT, CarNav.carManeuver(9))
        assertEquals(Maneuver.TYPE_TURN_NORMAL_RIGHT, CarNav.carManeuver(10))
        assertEquals(Maneuver.TYPE_TURN_SHARP_RIGHT, CarNav.carManeuver(11))
        assertEquals(Maneuver.TYPE_U_TURN_RIGHT, CarNav.carManeuver(12))
        assertEquals(Maneuver.TYPE_U_TURN_LEFT, CarNav.carManeuver(13))
        assertEquals(Maneuver.TYPE_TURN_SHARP_LEFT, CarNav.carManeuver(14))
        assertEquals(Maneuver.TYPE_TURN_NORMAL_LEFT, CarNav.carManeuver(15))
        assertEquals(Maneuver.TYPE_TURN_SLIGHT_LEFT, CarNav.carManeuver(16))
        assertEquals(Maneuver.TYPE_ON_RAMP_NORMAL_RIGHT, CarNav.carManeuver(18))
        assertEquals(Maneuver.TYPE_ON_RAMP_NORMAL_LEFT, CarNav.carManeuver(19))
        assertEquals(Maneuver.TYPE_OFF_RAMP_NORMAL_RIGHT, CarNav.carManeuver(20))
        assertEquals(Maneuver.TYPE_OFF_RAMP_NORMAL_LEFT, CarNav.carManeuver(21))
        assertEquals(Maneuver.TYPE_KEEP_RIGHT, CarNav.carManeuver(23))
        assertEquals(Maneuver.TYPE_KEEP_LEFT, CarNav.carManeuver(24))
        assertEquals(Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED, CarNav.carManeuver(25))
        assertEquals(Maneuver.TYPE_MERGE_RIGHT, CarNav.carManeuver(37))
        assertEquals(Maneuver.TYPE_MERGE_LEFT, CarNav.carManeuver(38))
        assertEquals(Maneuver.TYPE_FERRY_BOAT, CarNav.carManeuver(28))
    }

    @Test
    fun carManeuver_roundaboutsAreCounterClockwiseInFrance() {
        assertEquals(Maneuver.TYPE_ROUNDABOUT_ENTER_CCW, CarNav.carManeuver(26))
        assertEquals(Maneuver.TYPE_ROUNDABOUT_EXIT_CCW, CarNav.carManeuver(27))
    }

    @Test
    fun carManeuver_unknownValhallaTypeFallsBackToUnknown() {
        assertEquals(Maneuver.TYPE_UNKNOWN, CarNav.carManeuver(0))
        assertEquals(Maneuver.TYPE_UNKNOWN, CarNav.carManeuver(99))
    }

    @Test
    fun carLaneShape_mapsEveryAppDirection() {
        assertEquals(CarLaneShape.SHAPE_NORMAL_LEFT, CarNav.carLaneShape(LaneDirection.LEFT))
        assertEquals(CarLaneShape.SHAPE_SLIGHT_LEFT, CarNav.carLaneShape(LaneDirection.SLIGHT_LEFT))
        assertEquals(CarLaneShape.SHAPE_STRAIGHT, CarNav.carLaneShape(LaneDirection.STRAIGHT))
        assertEquals(CarLaneShape.SHAPE_SLIGHT_RIGHT, CarNav.carLaneShape(LaneDirection.SLIGHT_RIGHT))
        assertEquals(CarLaneShape.SHAPE_NORMAL_RIGHT, CarNav.carLaneShape(LaneDirection.RIGHT))
        assertEquals(CarLaneShape.SHAPE_SHARP_LEFT, CarNav.carLaneShape(LaneDirection.SHARP_LEFT))
        assertEquals(CarLaneShape.SHAPE_SHARP_RIGHT, CarNav.carLaneShape(LaneDirection.SHARP_RIGHT))
        assertEquals(CarLaneShape.SHAPE_U_TURN_LEFT, CarNav.carLaneShape(LaneDirection.U_TURN))
        assertEquals(CarLaneShape.SHAPE_UNKNOWN, CarNav.carLaneShape(LaneDirection.MERGE))
        assertEquals(CarLaneShape.SHAPE_UNKNOWN, CarNav.carLaneShape(LaneDirection.UNKNOWN))
    }

    @Test
    fun carLanes_marksTheActiveLaneAsRecommendedAndDropsEmptyLanes() {
        val guidance = LaneGuidance(
            lanes = listOf(
                LaneInfo(directions = listOf(LaneDirection.LEFT), valid = true, active = false),
                LaneInfo(directions = listOf(LaneDirection.STRAIGHT, LaneDirection.SLIGHT_RIGHT), valid = true, active = true),
                LaneInfo(directions = emptyList(), valid = false, active = false)
            )
        )

        val lanes = CarNav.carLanes(guidance)

        assertEquals(2, lanes.size)
        assertEquals(listOf(CarLaneShape.SHAPE_NORMAL_LEFT to false), lanes[0])
        assertEquals(
            listOf(CarLaneShape.SHAPE_STRAIGHT to true, CarLaneShape.SHAPE_SLIGHT_RIGHT to true),
            lanes[1]
        )
    }

    @Test
    fun carLanes_emptyGuidanceYieldsNoLanes() {
        assertTrue(CarNav.carLanes(LaneGuidance()).isEmpty())
    }

    @Test
    fun formatDistance_metersBelowOneKilometreAndKilometresAbove() {
        assertEquals("300 m", CarNav.formatDistance(300.0))
        assertEquals("0 m", CarNav.formatDistance(0.0))
        assertEquals("1.2 km", CarNav.formatDistance(1234.0))
        assertEquals("—", CarNav.formatDistance(-1.0))
        assertEquals("—", CarNav.formatDistance(Double.NaN))
    }

    @Test
    fun formatDuration_minutesAndHours() {
        assertEquals("1 min", CarNav.formatDuration(10.0))
        assertEquals("12 min", CarNav.formatDuration(720.0))
        assertEquals("1 h 05", CarNav.formatDuration(3900.0))
        assertEquals("—", CarNav.formatDuration(0.0))
    }

    @Test
    fun arrivalClock_addsTheRemainingTimeInTheGivenZone() {
        val zone = TimeZone.getTimeZone("UTC")
        val cal = java.util.Calendar.getInstance(zone)
        cal.set(2026, java.util.Calendar.DECEMBER, 22, 20, 0, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        val now = cal.timeInMillis
        assertEquals("21:00", CarNav.arrivalClock(now, 3600.0, zone))
        assertEquals("20:00", CarNav.arrivalClock(now, 0.0, zone))
        assertEquals("20:00", CarNav.arrivalClock(now, 30.0, zone)) // seconds truncate to the minute
        assertEquals("20:01", CarNav.arrivalClock(now, 60.0, zone))
    }

    @Test
    fun stepCue_foldsTheDistanceIntoTheInstruction() {
        assertEquals("In 300 m · Turn right", CarNav.stepCue("Turn right", 300.0))
        assertEquals("Turn right", CarNav.stepCue("Turn right", Double.NaN))
        assertNull(CarNav.stepCue("  ", 100.0))
        assertNull(CarNav.stepCue(null, 100.0))
    }

    // -- projection -----------------------------------------------------------------------------

    @Test
    fun project_centerIsTheAnchor() {
        val p = CarProjection(LatLon(48.0, 3.0), 0.0, 1.0, 400f, 600f, CarProjection.CAR_Y_FRACTION).project(LatLon(48.0, 3.0))
        assertEquals(200f, p.x, 0.01f)
        assertEquals(372f, p.y, 0.01f) // 0.62 × 600
    }

    @Test
    fun project_northUpPointAheadIsAboveTheAnchor() {
        val view = CarProjection(LatLon(48.0, 3.0), 0.0, 1.0, 400f, 600f, CarProjection.CAR_Y_FRACTION)
        val north = view.project(LatLon(48.0 + 100.0 / CarProjection.METERS_PER_DEG_LAT, 3.0))
        assertEquals(200f, north.x, 0.05f)
        assertEquals(372f - 100f, north.y, 0.05f)
    }

    @Test
    fun project_headingRotatesTheWorldSoTheHeadingPointsUp() {
        // Heading east: a point east is straight ahead, a point north is to the left.
        val view = CarProjection(LatLon(48.0, 3.0), 90.0, 1.0, 400f, 600f, CarProjection.CAR_Y_FRACTION)
        val dLat = 100.0 / CarProjection.METERS_PER_DEG_LAT
        val east = view.project(LatLon(48.0, 3.0 + dLat / Math.cos(Math.toRadians(48.0))))
        assertEquals(200f, east.x, 0.05f)
        assertEquals(372f - 100f, east.y, 0.3f)
        val north = view.project(LatLon(48.0 + dLat, 3.0))
        assertEquals(200f - 100f, north.x, 0.3f)
        assertEquals(372f, north.y, 0.05f)
    }

    @Test
    fun metersPerPixelForSpeed_growsWithSpeedAndIsClamped() {
        assertEquals(1.8, CarProjection.metersPerPixelForSpeed(null), 1e-9)
        assertEquals(1.2, CarProjection.metersPerPixelForSpeed(5.0), 1e-9)
        assertEquals(1.5625, CarProjection.metersPerPixelForSpeed(30.0), 1e-9)
        assertEquals(4.0, CarProjection.metersPerPixelForSpeed(120.0), 1e-9)
    }

    @Test
    fun zoomFor_matchesTheWebMercatorScale() {
        val zoom = CarProjection.zoomFor(48.0, 1.8)
        // 78271.5 · cos(48°) / 2^zoom = 1.8  ->  zoom ≈ 14.83
        assertEquals(14.83, zoom, 0.05)
        assertTrue(CarProjection.zoomFor(48.0, 3.6) < zoom)
    }

    @Test
    fun thenWord_followsTheDirectionsLanguage() {
        assertEquals("puis", CarNav.thenWord("fr"))
        assertEquals("puis", CarNav.thenWord("fr-FR"))
        assertEquals("then", CarNav.thenWord("en-US"))
        assertEquals("dann", CarNav.thenWord("de-DE"))
        assertEquals("luego", CarNav.thenWord("es-ES"))
        assertEquals("poi", CarNav.thenWord("it-IT"))
        assertEquals("depois", CarNav.thenWord("pt-PT"))
        assertEquals("dan", CarNav.thenWord("nl-NL"))
        assertEquals("potem", CarNav.thenWord("pl-PL"))
        assertEquals("then", CarNav.thenWord(null))
    }
}
