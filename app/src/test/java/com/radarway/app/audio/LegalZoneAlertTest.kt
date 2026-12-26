package com.radarway.app.audio

import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.SabreAlert
import com.radarway.app.nav.AlertVoiceAnnouncer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Legal edition: a ZONE_CONTROL alert is a generic "Zone de contrôle" ROAD SECTION (zonePath
 * polyline, no camera point). The proximity distance is measured to the section (0 on the road
 * corridor, i.e. inside the zone), the beeper chimes ONCE when entering the zone (no approaching
 * beep, no repeat, no ramp), and the voice says the generic zone label with no camera word and
 * no speed limit.
 */
class LegalZoneAlertTest {

    private val center = LatLon(48.85, 2.35)

    /** East-west road section through [center], ~2.9 km long (±0.02° of longitude). */
    private val section = listOf(
        LatLon(48.85, 2.33),
        LatLon(48.85, 2.35),
        LatLon(48.85, 2.37)
    )

    private fun zoneAlert(): SabreAlert = SabreAlert(
        source = "zone_control",
        id = "zone:123",
        type = AlertType.ZONE_CONTROL,
        rawType = "ZONE_CONTROL",
        lat = center.lat,
        lon = center.lon,
        headingDeg = null,
        streetName = "",
        reportTs = 0L,
        confirmTs = null,
        zonePath = section
    )

    /** Point due north of [center] by [meters] (section is east-west at lat 48.85). */
    private fun north(meters: Double): LatLon =
        com.radarway.app.core.Geo.destination(center, 0.0, meters)

    @Test
    fun evaluate_measuresTheDistanceToTheRoadSection_zeroInside() {
        val settings = AppSettings()
        val engine = ProximityEngine()

        // On the road inside the section: distance 0 → RED (no countdown to a camera point).
        val inside = engine.evaluate(center, listOf(zoneAlert()), settings, 0L).single()
        assertEquals(0.0, inside.distanceMeters, 1e-9)
        assertEquals(ProximityLevel.RED, inside.level)

        // 600 m north of the road: 600 − 25 m corridor = 575 m from the zone → YELLOW (≤ 1000).
        val northStates = engine.evaluate(north(600.0), listOf(zoneAlert()), settings, 0L).single()
        assertEquals(575.0, northStates.distanceMeters, 2.0)
        assertEquals(ProximityLevel.YELLOW, northStates.level)

        // 2.5 km north: 2 475 m → beyond the green ring (2 000 m), no state.
        assertTrue(engine.evaluate(north(2_500.0), listOf(zoneAlert()), settings, 0L).isEmpty())

        // A plain point alert keeps the old behaviour (distance to the point, 600 m → YELLOW).
        val point = zoneAlert().copy(type = AlertType.FIXED_CAMERA, zonePath = emptyList())
        val pointStates = engine.evaluate(north(600.0), listOf(point), settings, 0L).single()
        assertEquals(600.0, pointStates.distanceMeters, 2.0)
        assertEquals(ProximityLevel.YELLOW, pointStates.level)
    }

    @Test
    fun beeper_chimesOnceWhenEnteringTheZone_noRepeatAndNothingWhileApproaching() {
        val settings = AppSettings()
        var now = 1_000L
        val policy = BeeperPolicy { now }
        val engine = ProximityEngine()

        // Approaching (600 m north of the section): no chime before the zone.
        val outsideStates = engine.evaluate(north(600.0), listOf(zoneAlert()), settings, 0L)
        assertEquals(1, outsideStates.size)
        assertTrue(policy.onTick(outsideStates, settings).isEmpty())

        // Entering the zone (on the road, inside the section): ONE neutral chime.
        val insideStates = engine.evaluate(center, listOf(zoneAlert()), settings, 0L)
        assertEquals(1, insideStates.size)
        assertEquals(0.0, insideStates.single().distanceMeters, 1e-9)
        assertEquals(1, policy.onTick(insideStates, settings).size)

        // Staying inside for a minute: no repeat, no ramp.
        now += 1_000L
        assertTrue(policy.onTick(insideStates, settings).isEmpty())
        now += 30_000L
        assertTrue(policy.onTick(insideStates, settings).isEmpty())

        // Leaving the zone, then entering again: one chime again.
        assertTrue(policy.onTick(outsideStates, settings).isEmpty())
        now += 1_000L
        assertEquals(1, policy.onTick(insideStates, settings).size)
    }

    @Test
    fun voice_announcesTheGenericZoneLabelWithoutCameraWordOrLimit() {
        val state = ProximityState(
            alertKey = "zone_control\u0000zone:123",
            alert = zoneAlert(),
            distanceMeters = 900.0,
            level = ProximityLevel.YELLOW,
            bearingDeg = 0.0
        )
        val fr = AlertVoiceAnnouncer(language = "fr-FR").onStates(listOf(state)).single()
        assertTrue("cue=${fr.text}", fr.text.contains("Zone de contrôle"))
        assertFalse("cue=${fr.text}", fr.text.contains("Radar", ignoreCase = true))
        assertFalse("cue=${fr.text}", fr.text.contains("km/h"))

        val en = AlertVoiceAnnouncer(language = "en-US").onStates(listOf(state)).single()
        assertTrue("cue=${en.text}", en.text.contains("Speed control zone"))
        assertFalse("cue=${en.text}", en.text.contains("camera", ignoreCase = true))
    }
}
