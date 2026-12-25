package com.radarway.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlZonesTest {

    private val base = LatLon(48.0, 2.0)

    private fun radar(
        number: String,
        at: LatLon = base,
        kind: RadarKind = RadarKind.ETF,
        rawKind: String = kind.code
    ) = Radar(
        number = number, kind = kind, rawKind = rawKind, commissionedRaw = "",
        vmaKmh = 80, lat = at.lat, lon = at.lon
    )

    private fun alert(
        type: AlertType,
        id: String,
        at: LatLon = base,
        hidden: Boolean = false
    ) = SabreAlert(
        source = "waze", id = id, type = type, rawType = type.code,
        lat = at.lat, lon = at.lon, headingDeg = null, streetName = "",
        reportTs = 0L, confirmTs = null, hidden = hidden
    )

    private fun at(bearingDeg: Double, meters: Double): LatLon =
        Geo.destination(base, bearingDeg, meters)

    // ---- radiusFor ----

    @Test
    fun fixedRadarKindsUseTheFixedRadius() {
        for (kind in listOf(RadarKind.ETF, RadarKind.ETT, RadarKind.ETFR, RadarKind.ETD, RadarKind.ETU, RadarKind.ETPN)) {
            assertEquals(400.0, ControlZones.radiusFor(radar("1", kind = kind)), 0.0)
        }
    }

    @Test
    fun averageSpeedRadarUsesTheSectionRadius() {
        assertEquals(2000.0, ControlZones.radiusFor(radar("1", kind = RadarKind.ETVM, rawKind = "ETVM")), 0.0)
    }

    @Test
    fun rawKindMentioningSectionUsesTheSectionRadius() {
        assertEquals(2000.0, ControlZones.radiusFor(radar("1", kind = RadarKind.OTHER, rawKind = "RADAR SECTION")), 0.0)
        assertEquals(2000.0, ControlZones.radiusFor(radar("2", kind = RadarKind.OTHER, rawKind = "etvm")), 0.0)
    }

    @Test
    fun alertTypesMapToFixedOrSectionRadius() {
        assertEquals(400.0, ControlZones.radiusFor(AlertType.FIXED_CAMERA), 0.0)
        assertEquals(400.0, ControlZones.radiusFor(AlertType.MOBILE_CAMERA), 0.0)
        assertEquals(2000.0, ControlZones.radiusFor(AlertType.SECTION_CONTROL), 0.0)
    }

    // ---- fromRadars ----

    @Test
    fun fromRadarsBuildsOneZonePerRadarWithPrefixedIdsAndKindRadii() {
        val radars = listOf(
            radar("12001", at = at(0.0, 5000.0), kind = RadarKind.ETF),
            radar("12002", at = at(120.0, 5000.0), kind = RadarKind.ETVM, rawKind = "ETVM"),
            radar("12003", at = at(240.0, 5000.0), kind = RadarKind.ETFR)
        )
        val zones = ControlZones.fromRadars(radars)

        assertEquals(listOf("zone:12001", "zone:12002", "zone:12003"), zones.map { it.id })
        assertEquals(listOf(400.0, 2000.0, 400.0), zones.map { it.radiusMeters })
        assertEquals(radars.map { it.latLon }, zones.map { it.center })
    }

    @Test
    fun fromRadarsSkipsARadarWithinTheMergeDistanceOfAnEarlierZone() {
        val zones = ControlZones.fromRadars(
            listOf(
                radar("first", at = base),
                radar("second", at = at(90.0, 300.0))
            )
        )
        assertEquals(listOf("zone:first"), zones.map { it.id })
    }

    @Test
    fun fromRadarsKeepsRadarsFurtherApartThanTheMergeDistance() {
        val zones = ControlZones.fromRadars(
            listOf(
                radar("first", at = base),
                radar("second", at = at(90.0, 900.0))
            )
        )
        assertEquals(listOf("zone:first", "zone:second"), zones.map { it.id })
    }

    @Test
    fun fromRadarsOfEmptyInputIsEmpty() {
        assertTrue(ControlZones.fromRadars(emptyList()).isEmpty())
    }

    @Test
    fun fromRadarsSkipsNonFiniteCoordinates() {
        val zones = ControlZones.fromRadars(
            listOf(
                radar("nan-lat", at = LatLon(Double.NaN, 2.0)),
                radar("inf-lon", at = LatLon(48.0, Double.POSITIVE_INFINITY)),
                radar("ok", at = base)
            )
        )
        assertEquals(listOf("zone:ok"), zones.map { it.id })
    }

    // ---- fromCameraAlerts ----

    @Test
    fun fromCameraAlertsIgnoresNonCameraAlerts() {
        val zones = ControlZones.fromCameraAlerts(
            listOf(
                alert(AlertType.POLICE_VISIBLE, "police", at(0.0, 5000.0)),
                alert(AlertType.POLICE_HIDING, "hiding", at(30.0, 5000.0)),
                alert(AlertType.HAZARD_ON_ROAD, "hazard", at(60.0, 5000.0)),
                alert(AlertType.FIXED_CAMERA, "cam", at(90.0, 5000.0))
            )
        )
        assertEquals(listOf("zone:sabre:cam"), zones.map { it.id })
    }

    @Test
    fun fromCameraAlertsIgnoresHiddenAlerts() {
        val zones = ControlZones.fromCameraAlerts(
            listOf(
                alert(AlertType.FIXED_CAMERA, "hidden-cam", at(0.0, 5000.0), hidden = true),
                alert(AlertType.MOBILE_CAMERA, "visible-cam", at(120.0, 5000.0))
            )
        )
        assertEquals(listOf("zone:sabre:visible-cam"), zones.map { it.id })
    }

    @Test
    fun fromCameraAlertsUsesTheSectionRadiusForSectionControlAndFixedRadiusOtherwise() {
        val zones = ControlZones.fromCameraAlerts(
            listOf(
                alert(AlertType.SECTION_CONTROL, "section", at(0.0, 5000.0)),
                alert(AlertType.FIXED_CAMERA, "fixed", at(120.0, 5000.0)),
                alert(AlertType.MOBILE_CAMERA, "mobile", at(240.0, 5000.0))
            )
        )
        assertEquals(listOf("zone:sabre:section", "zone:sabre:fixed", "zone:sabre:mobile"), zones.map { it.id })
        assertEquals(listOf(2000.0, 400.0, 400.0), zones.map { it.radiusMeters })
    }

    @Test
    fun fromCameraAlertsSkipsAnAlertOverlappingAnExistingZone() {
        val existing = listOf(ControlZone("zone:12001", base, 400.0))
        val zones = ControlZones.fromCameraAlerts(
            listOf(alert(AlertType.FIXED_CAMERA, "near", at(90.0, 300.0))),
            existing
        )
        assertTrue(zones.isEmpty())
    }

    @Test
    fun fromCameraAlertsSkipsAnAlertOverlappingAnEarlierNewZone() {
        val zones = ControlZones.fromCameraAlerts(
            listOf(
                alert(AlertType.FIXED_CAMERA, "first", at = base),
                alert(AlertType.FIXED_CAMERA, "second", at = at(90.0, 300.0)),
                alert(AlertType.FIXED_CAMERA, "third", at = at(90.0, 900.0))
            )
        )
        assertEquals(listOf("zone:sabre:first", "zone:sabre:third"), zones.map { it.id })
    }

    @Test
    fun fromCameraAlertsSkipsNonFiniteCoordinates() {
        val zones = ControlZones.fromCameraAlerts(
            listOf(
                alert(AlertType.FIXED_CAMERA, "nan", at = LatLon(Double.NaN, Double.NaN)),
                alert(AlertType.FIXED_CAMERA, "ok", at = base)
            )
        )
        assertEquals(listOf("zone:sabre:ok"), zones.map { it.id })
    }

    // ---- distanceTo / contains ----

    @Test
    fun distanceToCentreIsZeroAndInside() {
        val zone = ControlZone("zone:1", base, 400.0)
        assertEquals(0.0, ControlZones.distanceTo(base, zone), 0.0)
        assertTrue(ControlZones.contains(base, zone))
    }

    @Test
    fun pointInsideTheZoneHasZeroDistance() {
        val zone = ControlZone("zone:1", base, 400.0)
        val driver = at(45.0, 300.0)
        assertEquals(0.0, ControlZones.distanceTo(driver, zone), 0.0)
        assertTrue(ControlZones.contains(driver, zone))
    }

    @Test
    fun pointOutsideTheZoneHasDistanceToTheBoundary() {
        val zone = ControlZone("zone:1", base, 400.0)
        val driver = at(45.0, 550.0)
        assertEquals(150.0, ControlZones.distanceTo(driver, zone), 0.5)
        assertFalse(ControlZones.contains(driver, zone))
    }

    @Test
    fun nonFiniteInputsAreNeverInsideAndHaveInfiniteDistance() {
        val zone = ControlZone("zone:1", base, 400.0)
        val badDriver = LatLon(Double.NaN, 2.0)
        val badZone = ControlZone("zone:2", base, Double.NaN)
        val infZone = ControlZone("zone:3", base, Double.POSITIVE_INFINITY)
        val badCenter = ControlZone("zone:4", LatLon(Double.POSITIVE_INFINITY, 2.0), 400.0)

        assertTrue(ControlZones.distanceTo(badDriver, zone) == Double.POSITIVE_INFINITY)
        assertTrue(ControlZones.distanceTo(base, badZone) == Double.POSITIVE_INFINITY)
        assertTrue(ControlZones.distanceTo(base, infZone) == Double.POSITIVE_INFINITY)
        assertTrue(ControlZones.distanceTo(base, badCenter) == Double.POSITIVE_INFINITY)

        assertFalse(ControlZones.contains(badDriver, zone))
        assertFalse(ControlZones.contains(base, badZone))
        assertFalse(ControlZones.contains(base, infZone))
        assertFalse(ControlZones.contains(base, badCenter))
    }

    // ---- toAlert ----

    @Test
    fun toAlertBuildsTheGenericZoneAlert() {
        val zone = ControlZone("zone:12001", base, 400.0)
        val alert = ControlZones.toAlert(zone)

        assertEquals(AlertType.ZONE_CONTROL, alert.type)
        assertEquals("ZONE_CONTROL", alert.rawType)
        assertEquals("Zone de contrôle", alert.type.label)
        assertEquals(400.0, alert.zoneRadiusMeters, 0.0)
        assertNull(alert.speedLimitKmh)
        assertEquals(base.lat, alert.lat, 0.0)
        assertEquals(base.lon, alert.lon, 0.0)
        assertEquals("zone_control", alert.source)
        assertEquals(zone.id, alert.id)
        assertEquals(SabreAlert.Origin.OFFICIAL_CSV, alert.origin)
        assertNull(alert.headingDeg)
        assertNull(alert.confirmTs)
        assertEquals("", alert.streetName)
        assertEquals(0L, alert.reportTs)
        assertFalse(alert.hidden)
        assertTrue(alert.dedupeKey().startsWith("zone_control\u0000zone:"))
        assertEquals("zone_control\u0000zone:12001", alert.dedupeKey())
    }

    @Test
    fun toAlertKeepsTheZoneRadiusForSectionZonesAndSabreIds() {
        val zone = ControlZone("zone:sabre:abc", at(90.0, 5000.0), 2000.0)
        val alert = ControlZones.toAlert(zone)
        assertEquals(2000.0, alert.zoneRadiusMeters, 0.0)
        assertEquals("zone_control\u0000zone:sabre:abc", alert.dedupeKey())
        assertEquals(AlertType.ZONE_CONTROL, alert.type)
    }
}
