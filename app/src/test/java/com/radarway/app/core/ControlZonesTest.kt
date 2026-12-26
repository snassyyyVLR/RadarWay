package com.radarway.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for [ControlZones] (legal edition): generated road-section zones (polyline, no
 * camera-centred disc), parse of the zone asset, SABRE camera-report sections and the distance
 * to a section.
 */
class ControlZonesTest {

    private fun radar(number: String, lat: Double, lon: Double, kind: RadarKind = RadarKind.ETF) =
        Radar(
            number = number,
            kind = kind,
            rawKind = kind.code,
            commissionedRaw = "",
            vmaKmh = null,
            lat = lat,
            lon = lon
        )

    private fun zone(id: String, points: List<LatLon>, half: Double = 1500.0) =
        ControlZone(id = id, points = points, halfLengthMeters = half)

    private fun alert(
        type: AlertType = AlertType.FIXED_CAMERA,
        headingDeg: Double? = 90.0,
        id: String = "a1",
        lat: Double = 48.85,
        lon: Double = 2.35
    ): SabreAlert = SabreAlert(
        source = "test",
        id = id,
        type = type,
        rawType = type.code,
        lat = lat,
        lon = lon,
        headingDeg = headingDeg,
        streetName = "",
        reportTs = 0L,
        confirmTs = null
    )

    // ---------------------------------------------------------------------------------------
    // parseZones (generated asset)
    // -----------------------------------------------------------------------

    @Test
    fun parseZones_readsIdsPointsAndHalfLength() {
        val json = """{"version":1,"zones":[
            {"id":"zone:12001","ids":["zone:12001"],"kind":"fixed","half_m":1500,
             "pts":[[48.85,2.35],[48.86,2.352],[48.87,2.354]]},
            {"id":"zone:12002","half_m":5000,"pts":[[48.90,2.40],[48.95,2.41]]}
        ]}"""
        val zones = ControlZones.parseZones(json)
        assertEquals(2, zones.size)
        assertEquals("zone:12001", zones[0].id)
        assertEquals(3, zones[0].points.size)
        assertEquals(48.85, zones[0].points[0].lat, 1e-9)
        assertEquals(2.354, zones[0].points[2].lon, 1e-9)
        assertEquals(1500.0, zones[0].halfLengthMeters, 1e-9)
        assertEquals(5000.0, zones[1].halfLengthMeters, 1e-9)
        // The midpoint is a plain road point of the section.
        assertEquals(zones[0].points[1], zones[0].midpoint)
    }

    @Test
    fun parseZones_isForgiving() {
        assertTrue(ControlZones.parseZones(null).isEmpty())
        assertTrue(ControlZones.parseZones("").isEmpty())
        assertTrue(ControlZones.parseZones("not json").isEmpty())
        assertTrue(ControlZones.parseZones("{}").isEmpty())
        val json = """{"zones":[
            {"id":"","pts":[[48.85,2.35],[48.86,2.35]]},
            {"id":"zone:a","pts":[[48.85,2.35]]},
            {"id":"zone:b","pts":[[999,2.35],[48.86,2.35]]},
            {"id":"zone:c","pts":"nope"},
            {"id":"zone:d","pts":[[48.85,2.35],[48.86,2.35]]},
            {"id":"zone:d","pts":[[49.0,2.0],[49.1,2.0]]}
        ]}"""
        val zones = ControlZones.parseZones(json)
        assertEquals(1, zones.size)
        assertEquals("zone:d", zones[0].id)
        assertEquals(2, zones[0].points.size)
        // Missing half_m defaults to the fixed half-length.
        assertEquals(ControlZones.FIXED_HALF_M, zones[0].halfLengthMeters, 1e-9)
    }

    @Test
    fun zoneForRadar_looksUpByZoneId() {
        val z = zone("zone:12001", listOf(LatLon(48.85, 2.35), LatLon(48.86, 2.35)))
        val byId = mapOf(z.id to z)
        assertEquals(z, ControlZones.zoneForRadar(radar("12001", 48.85, 2.35), byId))
        assertNull(ControlZones.zoneForRadar(radar("99999", 48.85, 2.35), byId))
    }

    // ---------------------------------------------------------------------------------------
    // fromCameraAlert (SABRE camera reports → straight section along the heading)
    // -----------------------------------------------------------------------

    @Test
    fun fromCameraAlert_buildsASectionAlongTheHeading() {
        val z = ControlZones.fromCameraAlert(alert(type = AlertType.FIXED_CAMERA, headingDeg = 90.0))
        assertNotNull(z)
        z!!
        assertEquals("zone:sabre:a1", z.id)
        assertEquals(3, z.points.size)
        assertEquals(ControlZones.FIXED_HALF_M, z.halfLengthMeters, 1e-9)
        // Heading 90° = due east: the start is west of the report, the end east of it.
        assertTrue(z.points[0].lon < 2.35)
        assertTrue(z.points[2].lon > 2.35)
        assertEquals(48.85, z.points[0].lat, 1e-4)
        assertEquals(Geo.destination(LatLon(48.85, 2.35), 270.0, 1500.0).lon, z.points[0].lon, 1e-4)
        assertEquals(Geo.destination(LatLon(48.85, 2.35), 90.0, 1500.0).lon, z.points[2].lon, 1e-4)
    }

    @Test
    fun fromCameraAlert_sectionControlGetsTheLongSection() {
        val z = ControlZones.fromCameraAlert(alert(type = AlertType.SECTION_CONTROL, headingDeg = 0.0))
        assertNotNull(z)
        assertEquals(ControlZones.SECTION_HALF_M, z!!.halfLengthMeters, 1e-9)
    }

    @Test
    fun fromCameraAlert_ignoresUnknownHeadingAndNonCameraAlerts() {
        assertNull(ControlZones.fromCameraAlert(alert(headingDeg = null)))
        assertNull(ControlZones.fromCameraAlert(alert(type = AlertType.POLICE_VISIBLE, headingDeg = 90.0)))
        assertNull(ControlZones.fromCameraAlert(alert(headingDeg = Double.NaN)))
    }

    // ---------------------------------------------------------------------------------------
    // distanceToPath / distanceTo / contains
    // -----------------------------------------------------------------------

    private val eastWestSection = listOf(LatLon(48.85, 2.30), LatLon(48.85, 2.40))

    @Test
    fun distanceToPath_isTheDistanceToThePolyline() {
        // On the line at its middle.
        assertEquals(0.0, ControlZones.distanceToPath(LatLon(48.85, 2.35), eastWestSection), 0.5)
        // 200 m north of the line → 200 m.
        val north = Geo.destination(LatLon(48.85, 2.35), 0.0, 200.0)
        assertEquals(200.0, ControlZones.distanceToPath(north, eastWestSection), 1.0)
        // Beyond the eastern end: distance to the end point.
        val beyond = Geo.destination(LatLon(48.85, 2.40), 90.0, 300.0)
        assertEquals(300.0, ControlZones.distanceToPath(beyond, eastWestSection), 1.5)
        // Degenerate inputs.
        assertEquals(Double.POSITIVE_INFINITY, ControlZones.distanceToPath(LatLon(48.85, 2.35), listOf(LatLon(48.85, 2.35))), 0.0)
        assertEquals(Double.POSITIVE_INFINITY, ControlZones.distanceToPath(LatLon(Double.NaN, 2.35), eastWestSection), 0.0)
    }

    @Test
    fun distanceTo_isZeroOnTheRoadCorridor() {
        val z = zone("zone:1", eastWestSection)
        // On the section → 0 (inside).
        assertEquals(0.0, ControlZones.distanceTo(LatLon(48.85, 2.35), z), 0.0)
        assertTrue(ControlZones.contains(LatLon(48.85, 2.35), z))
        // 10 m north: still inside the 25 m corridor.
        val near = Geo.destination(LatLon(48.85, 2.35), 0.0, 10.0)
        assertEquals(0.0, ControlZones.distanceTo(near, z), 1e-9)
        assertTrue(ControlZones.contains(near, z))
        // 200 m north: 175 m from the corridor edge.
        val far = Geo.destination(LatLon(48.85, 2.35), 0.0, 200.0)
        assertEquals(175.0, ControlZones.distanceTo(far, z), 1.5)
        assertFalse(ControlZones.contains(far, z))
        // Empty zone → infinite distance, never inside.
        assertEquals(Double.POSITIVE_INFINITY, ControlZones.distanceTo(LatLon(48.85, 2.35), zone("z", listOf(LatLon(48.85, 2.35)))), 0.0)
    }

    // ---------------------------------------------------------------------------------------
    // toAlert
    // -----------------------------------------------------------------------

    @Test
    fun toAlert_buildsTheGenericZoneAlertFromTheSection() {
        val pts = listOf(LatLon(48.85, 2.35), LatLon(48.86, 2.36), LatLon(48.87, 2.37))
        val a = ControlZones.toAlert(zone("zone:12001", pts))
        assertEquals(AlertType.ZONE_CONTROL, a.type)
        assertEquals("ZONE_CONTROL", a.rawType)
        assertEquals(ControlZones.ZONE_ALERT_SOURCE, a.source)
        assertEquals("zone:12001", a.id)
        assertEquals(SabreAlert.Origin.OFFICIAL_CSV, a.origin)
        assertNull(a.speedLimitKmh)
        assertNull(a.headingDeg)
        assertFalse(a.hidden)
        assertEquals(0.0, a.zoneRadiusMeters, 1e-9)
        // The alert position is the plain midpoint of the road section (not a camera point).
        assertEquals(pts[1], a.latLon)
        assertEquals(pts, a.zonePath)
        assertTrue(a.dedupeKey().startsWith("zone_control\u0000zone:12001"))
    }
}
