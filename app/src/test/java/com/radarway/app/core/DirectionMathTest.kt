package com.radarway.app.core

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectionMathTest {

    // Driver south of Paris; heading 0° = north. Alerts are placed with Geo.destination so the
    // driver -> alert bearing is exactly the requested bearing.
    private val driver = LatLon(48.3417, 3.2613)

    private fun alert(
        id: String,
        lat: Double = driver.lat,
        lon: Double = driver.lon,
        headingDeg: Double? = null,
        type: AlertType = AlertType.UNKNOWN
    ) = SabreAlert(
        source = "test",
        id = id,
        type = type,
        rawType = type.code,
        lat = lat,
        lon = lon,
        headingDeg = headingDeg,
        streetName = "",
        reportTs = 0L,
        confirmTs = null,
        origin = SabreAlert.Origin.SABRE
    )

    /** Alert [meters] away from the driver at [bearingDeg] (clockwise from north). */
    private fun alertAt(
        id: String,
        bearingDeg: Double,
        meters: Double = 300.0,
        headingDeg: Double? = null
    ): SabreAlert {
        val p = Geo.destination(driver, bearingDeg, meters)
        return alert(id, p.lat, p.lon, headingDeg)
    }

    private fun ids(alerts: List<SabreAlert>): List<String> = alerts.map { it.id }

    // ----------------------------------------------------------------------------------------
    // Unknown driver heading: never filter
    // ----------------------------------------------------------------------------------------

    @Test
    fun unknownDriverHeading_neverFilters() {
        val behind = alertAt("behind", 180.0)
        val oppositeHeading = alertAt("opp", 0.0, headingDeg = 180.0)
        assertFalse(DirectionMath.isOppositeDirection(driver, null, 20f, behind))
        assertFalse(DirectionMath.isOppositeDirection(driver, Double.NaN, 20f, behind))
        assertFalse(DirectionMath.isOppositeDirection(driver, Double.POSITIVE_INFINITY, 20f, behind))
        assertFalse(DirectionMath.isOppositeDirection(driver, null, 20f, oppositeHeading))
        assertEquals(2, DirectionMath.filterRelevant(driver, null, 20f, listOf(behind, oppositeHeading)).size)
    }

    // ----------------------------------------------------------------------------------------
    // Geometry rule (no alert heading): speed gate + behind angle
    // ----------------------------------------------------------------------------------------

    @Test
    fun stationaryOrSlowWithoutAlertHeading_keepsEvenBehind() {
        val behind = alertAt("behind", 180.0)
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, 0f, behind))
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, 4.9f, behind))
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, null, behind))
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, Float.NaN, behind))
        // Exactly at the speed threshold is "moving".
        assertTrue(DirectionMath.isOppositeDirection(driver, 0.0, DirectionMath.MIN_SPEED_MPS.toFloat(), behind))
    }

    @Test
    fun moving_alertBehindAt170Degrees_isFiltered() {
        val behind = alertAt("behind", 170.0)
        assertTrue(DirectionMath.isOppositeDirection(driver, 0.0, 20f, behind))
        assertTrue(DirectionMath.filterRelevant(driver, 0.0, 20f, listOf(behind)).isEmpty())
    }

    @Test
    fun moving_alertAheadAt30Degrees_isKept() {
        val ahead = alertAt("ahead", 30.0)
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, 20f, ahead))
        assertEquals(listOf("ahead"), ids(DirectionMath.filterRelevant(driver, 0.0, 20f, listOf(ahead))))
    }

    @Test
    fun moving_headingWrapAroundNorth_isHandled() {
        // Heading 350°, alert at bearing 20° -> 30° off -> kept.
        val ahead = alertAt("ahead", 20.0)
        assertFalse(DirectionMath.isOppositeDirection(driver, 350.0, 20f, ahead))
        // Heading 350°, alert at bearing 180° -> 170° off -> filtered.
        val behind = alertAt("behind", 180.0)
        assertTrue(DirectionMath.isOppositeDirection(driver, 350.0, 20f, behind))
    }

    @Test
    fun boundary_behindAngle_isStrictlyGreaterThan100() {
        // Construct positions whose actual bearing is just inside / just outside 100°.
        val justInside = alertAt("in", 100.0 - 1e-3)
        val justOutside = alertAt("out", 100.0 + 1e-3)
        val inBearing = Geo.bearingDeg(driver, justInside.latLon)
        val outBearing = Geo.bearingDeg(driver, justOutside.latLon)
        assertTrue(abs(Geo.angleDeltaDeg(0.0, inBearing)) < 100.0)
        assertTrue(abs(Geo.angleDeltaDeg(0.0, outBearing)) > 100.0)
        assertFalse("<= 100° must be kept", DirectionMath.isOppositeDirection(driver, 0.0, 20f, justInside))
        assertTrue("> 100° must be filtered", DirectionMath.isOppositeDirection(driver, 0.0, 20f, justOutside))
    }

    @Test
    fun alertAtDriverPosition_withoutHeading_isKept() {
        val sameSpot = alert("same", driver.lat, driver.lon)
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, 20f, sameSpot))
    }

    // ----------------------------------------------------------------------------------------
    // Declared alert heading: applies at any speed
    // ----------------------------------------------------------------------------------------

    @Test
    fun alertHeadingOpposite_isFilteredEvenWhenStationary() {
        val opposite = alertAt("opp", 0.0, headingDeg = 180.0)
        assertTrue(DirectionMath.isOppositeDirection(driver, 0.0, 0f, opposite))
        assertTrue(DirectionMath.isOppositeDirection(driver, 0.0, null, opposite))
        // Also filtered when the alert itself is right beside the driver.
        val nearOpposite = alert("near", driver.lat, driver.lon, headingDeg = 180.0)
        assertTrue(DirectionMath.isOppositeDirection(driver, 0.0, 0f, nearOpposite))
    }

    @Test
    fun alertHeading80DegreesOff_isKept() {
        val off80 = alertAt("off80", 180.0, headingDeg = 80.0)
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, 0f, off80))
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, 20f, off80))
    }

    @Test
    fun alertHeadingBoundary_exactly90Degrees_isKept_andBeyondFiltered() {
        val off90 = alertAt("off90", 0.0, headingDeg = 90.0)
        assertFalse("exactly 90° must be kept", DirectionMath.isOppositeDirection(driver, 0.0, 20f, off90))
        val off90_1 = alertAt("off90.1", 0.0, headingDeg = 90.1)
        assertTrue("> 90° must be filtered", DirectionMath.isOppositeDirection(driver, 0.0, 20f, off90_1))
        // Wrap-around: driver 350°, alert heading 80° -> 90° off -> kept.
        val wrap90 = alertAt("wrap90", 0.0, headingDeg = 80.0)
        assertFalse(DirectionMath.isOppositeDirection(driver, 350.0, 20f, wrap90))
    }

    @Test
    fun alertHeadingNonFinite_isTreatedAsUnknown() {
        val behind = alertAt("behind", 180.0, headingDeg = Double.NaN)
        // No usable alert heading -> falls back to the geometry rule: moving & behind -> filtered.
        assertTrue(DirectionMath.isOppositeDirection(driver, 0.0, 20f, behind))
        // Stationary -> kept.
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, 0f, behind))
    }

    // ----------------------------------------------------------------------------------------
    // Non-finite coordinates: fail safe
    // ----------------------------------------------------------------------------------------

    @Test
    fun nonFiniteCoordinates_alwaysKept() {
        val behind = alertAt("behind", 180.0, headingDeg = 180.0)
        val nanDriver = LatLon(Double.NaN, 3.2613)
        val infDriver = LatLon(48.3417, Double.POSITIVE_INFINITY)
        val nanAlert = alert("nan", Double.NaN, 3.2613, headingDeg = 180.0)
        val infAlert = alert("inf", 48.3417, Double.NEGATIVE_INFINITY, headingDeg = 180.0)

        assertFalse(DirectionMath.isOppositeDirection(nanDriver, 0.0, 20f, behind))
        assertFalse(DirectionMath.isOppositeDirection(infDriver, 0.0, 20f, behind))
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, 20f, nanAlert))
        assertFalse(DirectionMath.isOppositeDirection(driver, 0.0, 20f, infAlert))
        assertEquals(
            listOf("nan", "inf"),
            ids(DirectionMath.filterRelevant(driver, 0.0, 20f, listOf(nanAlert, infAlert)))
        )
    }

    // ----------------------------------------------------------------------------------------
    // filterRelevant: ordering + identity behaviour
    // ----------------------------------------------------------------------------------------

    @Test
    fun filterRelevant_preservesOrderAndDropsOnlyOpposite() {
        val a = alertAt("a", 0.0, headingDeg = 0.0)      // same direction -> kept
        val b = alertAt("b", 0.0, headingDeg = 180.0)    // opposite -> dropped
        val c = alertAt("c", 30.0)                        // ahead -> kept
        val d = alertAt("d", 180.0)                       // behind, moving -> dropped
        val e = alertAt("e", 95.0)                        // 95° off, moving -> kept
        val result = DirectionMath.filterRelevant(driver, 0.0, 20f, listOf(a, b, c, d, e))
        assertEquals(listOf("a", "c", "e"), ids(result))
    }

    @Test
    fun filterRelevant_emptyInput_returnsSameListInstance() {
        val empty = emptyList<SabreAlert>()
        assertSame(empty, DirectionMath.filterRelevant(driver, 0.0, 20f, empty))
    }

    @Test
    fun filterRelevant_nothingFiltered_returnsSameListInstance() {
        val alerts = listOf(alertAt("a", 0.0), alertAt("b", 30.0))
        assertSame(alerts, DirectionMath.filterRelevant(driver, 0.0, 20f, alerts))
    }
}
