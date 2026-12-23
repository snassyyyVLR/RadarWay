package com.radarway.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertShadowingTest {

    private val radarAt = LatLon(48.0, 2.0)
    private val radar = Radar(
        number = "12001", kind = RadarKind.ETF, rawKind = "ETF", commissionedRaw = "",
        vmaKmh = 80, lat = radarAt.lat, lon = radarAt.lon
    )

    private fun alert(
        type: AlertType,
        id: String,
        at: LatLon,
        origin: SabreAlert.Origin = SabreAlert.Origin.SABRE,
        hidden: Boolean = false
    ) = SabreAlert(
        source = "waze", id = id, type = type, rawType = type.code,
        lat = at.lat, lon = at.lon, headingDeg = null, streetName = "",
        reportTs = 0L, confirmTs = null, origin = origin, hidden = hidden
    )

    @Test
    fun sabrePoliceReportNearAnOfficialRadarIsADuplicate() {
        val near = Geo.destination(radarAt, 45.0, 60.0)
        assertTrue(AlertShadowing.isDuplicate(alert(AlertType.POLICE_VISIBLE, "p1", near), listOf(radar)))
        assertTrue(AlertShadowing.isDuplicate(alert(AlertType.POLICE_HIDING, "p2", near), listOf(radar)))
    }

    @Test
    fun sabreCameraReportNearAnOfficialRadarIsADuplicate() {
        val near = Geo.destination(radarAt, 180.0, 100.0)
        assertTrue(AlertShadowing.isDuplicate(alert(AlertType.FIXED_CAMERA, "c1", near), listOf(radar)))
    }

    @Test
    fun reportsFurtherThanTheRadiusAreNotDuplicates() {
        val far = Geo.destination(radarAt, 90.0, AlertShadowing.DUPLICATE_RADIUS_METERS + 60.0)
        assertFalse(AlertShadowing.isDuplicate(alert(AlertType.POLICE_VISIBLE, "p1", far), listOf(radar)))
    }

    @Test
    fun otherCategoriesAndOfficialRadarsAreNeverHidden() {
        val near = Geo.destination(radarAt, 0.0, 40.0)
        assertFalse(AlertShadowing.isDuplicate(alert(AlertType.HAZARD_ON_ROAD, "h1", near), listOf(radar)))
        assertFalse(AlertShadowing.isDuplicate(alert(AlertType.ACCIDENT_MINOR, "a1", near), listOf(radar)))
        assertFalse(
            AlertShadowing.isDuplicate(
                alert(AlertType.FIXED_CAMERA, "official:1", near, origin = SabreAlert.Origin.OFFICIAL_CSV),
                listOf(radar)
            )
        )
    }

    @Test
    fun withoutRadarsNothingIsHidden() {
        val near = Geo.destination(radarAt, 0.0, 20.0)
        assertFalse(AlertShadowing.isDuplicate(alert(AlertType.POLICE_VISIBLE, "p1", near), emptyList()))
    }

    @Test
    fun markHiddenFlagsDuplicatesAndLeavesTheRestUntouched() {
        val near = Geo.destination(radarAt, 0.0, 50.0)
        val far = Geo.destination(radarAt, 0.0, 600.0)
        val alerts = listOf(
            alert(AlertType.POLICE_VISIBLE, "near-police", near),
            alert(AlertType.POLICE_VISIBLE, "far-police", far),
            alert(AlertType.HAZARD_ON_ROAD, "near-hazard", near)
        )

        val marked = AlertShadowing.markHidden(listOf(radar), alerts)

        assertEquals(listOf(true, false, false), marked.map { it.hidden })
        assertEquals(listOf("near-police", "far-police", "near-hazard"), marked.map { it.id })
    }

    @Test
    fun markHiddenClearsTheFlagWhenTheRadarGoesAway() {
        val near = Geo.destination(radarAt, 0.0, 50.0)
        val already = alert(AlertType.POLICE_VISIBLE, "p1", near, hidden = true)
        assertFalse(AlertShadowing.markHidden(emptyList(), listOf(already)).single().hidden)
        assertEquals(1, AlertShadowing.markHidden(listOf(radar), listOf(already)).count { it.hidden })
    }
}
