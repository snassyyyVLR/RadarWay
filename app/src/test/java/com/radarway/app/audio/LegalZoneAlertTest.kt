package com.radarway.app.audio

import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.SabreAlert
import com.radarway.app.nav.AlertVoiceAnnouncer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Legal edition: a ZONE_CONTROL alert is a generic "Zone de contrôle" area (radius around its
 * centre). The proximity distance is measured to the zone boundary (0 inside), the beeper repeats
 * calmly while inside instead of the urgent 200 ms ramp, and the voice says the generic zone
 * label with no camera word and no speed limit.
 */
class LegalZoneAlertTest {

    private val center = LatLon(48.85, 2.35)

    private fun zoneAlert(radius: Double = 400.0): SabreAlert = SabreAlert(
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
        zoneRadiusMeters = radius
    )

    @Test
    fun evaluate_measuresTheDistanceToTheZoneBoundary_zeroInside() {
        val settings = AppSettings()
        val engine = ProximityEngine()

        // 850 m from the centre of a 400 m zone → 450 m to the boundary → ORANGE (≤ 500).
        val outside = Geo.destination(center, 0.0, 850.0)
        val s1 = engine.evaluate(outside, listOf(zoneAlert()), settings, 0L).single()
        assertEquals(450.0, s1.distanceMeters, 1.5)
        assertEquals(ProximityLevel.ORANGE, s1.level)

        // Inside the zone (300 m from the centre): distance 0 → RED, no countdown to the centre.
        val inside = Geo.destination(center, 90.0, 300.0)
        val s2 = engine.evaluate(inside, listOf(zoneAlert()), settings, 0L).single()
        assertEquals(0.0, s2.distanceMeters, 1e-9)
        assertEquals(ProximityLevel.RED, s2.level)

        // A plain point alert keeps the old behaviour (distance to the point).
        val point = zoneAlert(radius = 0.0).copy(type = AlertType.FIXED_CAMERA)
        val s3 = engine.evaluate(outside, listOf(point), settings, 0L).single()
        assertEquals(850.0, s3.distanceMeters, 1.5)
        assertEquals(ProximityLevel.YELLOW, s3.level)

        // 2.8 km from the centre → 2.4 km from the boundary: beyond the green ring, no state.
        val far = Geo.destination(center, 180.0, 2_800.0)
        assertTrue(engine.evaluate(far, listOf(zoneAlert()), settings, 0L).isEmpty())
    }

    @Test
    fun beeper_insideTheZoneRepeatsCalmly_notUrgently() {
        val settings = AppSettings() // beepRepeatSeconds 10, beepDistanceMeters 500
        var now = 1_000L
        val policy = BeeperPolicy { now }
        val inside = Geo.destination(center, 0.0, 100.0)
        val states = ProximityEngine().evaluate(inside, listOf(zoneAlert()), settings, 0L)
        assertEquals(1, states.size)

        // Entry: one beep.
        assertEquals(1, policy.onTick(states, settings).size)
        // 1 s later: a point alert at distance 0 would re-beep every 200 ms; the zone waits the
        // calm beepRepeatSeconds interval.
        now += 1_000L
        assertTrue(policy.onTick(states, settings).isEmpty())
        now += 9_000L
        assertEquals(1, policy.onTick(states, settings).size)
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
