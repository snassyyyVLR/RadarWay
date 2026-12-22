package com.radarway.app.nav

import com.radarway.app.audio.ProximityState
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertType
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.SabreAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertVoiceTest {

    private fun alert(
        type: AlertType,
        speedLimitKmh: Int? = null,
        id: String = "a1"
    ): SabreAlert = SabreAlert(
        source = "test",
        id = id,
        type = type,
        rawType = type.code,
        lat = 48.85,
        lon = 2.35,
        headingDeg = null,
        streetName = "",
        reportTs = 0L,
        confirmTs = null,
        speedLimitKmh = speedLimitKmh
    )

    private fun state(
        alert: SabreAlert,
        distanceMeters: Double,
        key: String = "alert-1",
        level: ProximityLevel = ProximityLevel.YELLOW,
        groupCount: Int = 1
    ): ProximityState = ProximityState(
        alertKey = key,
        alert = alert,
        distanceMeters = distanceMeters,
        level = level,
        bearingDeg = 0.0,
        groupCount = groupCount
    )

    // ----------------------------------------------------------------------------------------
    // Single announcement at the YELLOW threshold
    // ----------------------------------------------------------------------------------------

    @Test
    fun insideYellow_announcesOnce_thenStaysSilent() {
        val v = AlertVoiceAnnouncer(language = "fr-FR")
        val cam = alert(AlertType.FIXED_CAMERA, speedLimitKmh = 80)

        // Outside the trigger ring (default YELLOW threshold, 1000 m): nothing.
        assertTrue(v.onStates(listOf(state(cam, 1200.0))).isEmpty())

        // Enters the ring at 900 m: one announcement with distance + section limit.
        val cue = v.onStates(listOf(state(cam, 900.0)))
        assertEquals(1, cue.size)
        assertEquals("alert-1", cue[0].key)
        assertEquals("Radar dans 900 mètres. Vitesse limitée à 80 km/h.", cue[0].text)

        // Closer ticks stay silent — there is no second reminder.
        assertTrue(v.onStates(listOf(state(cam, 600.0))).isEmpty())
        assertTrue(v.onStates(listOf(state(cam, 250.0, level = ProximityLevel.ORANGE))).isEmpty())
        assertTrue(v.onStates(listOf(state(cam, 100.0, level = ProximityLevel.RED))).isEmpty())
    }

    @Test
    fun newAlertAlreadyInsideRing_announcesImmediately() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        val cues = v.onStates(listOf(state(cam, 500.0)))
        assertEquals(listOf("alert-1"), cues.map { it.key })
        assertEquals("Radar dans 500 mètres.", cues[0].text)
        assertTrue(v.onStates(listOf(state(cam, 400.0))).isEmpty())
    }

    @Test
    fun triggerDistance_usesTheYellowThresholdPassedByTheCaller() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        // A custom yellow threshold (e.g. 500 m): 800 m is still outside the ring.
        assertTrue(v.onStates(listOf(state(cam, 800.0)), triggerMeters = 500.0).isEmpty())
        val cue = v.onStates(listOf(state(cam, 500.0)), triggerMeters = 500.0).single()
        assertEquals("Radar dans 500 mètres.", cue.text)
        // Same alert is forgotten when it leaves the custom ring.
        assertTrue(v.onStates(listOf(state(cam, 800.0)), triggerMeters = 500.0).isEmpty())
        assertEquals(1, v.onStates(listOf(state(cam, 450.0)), triggerMeters = 500.0).size)
    }

    @Test
    fun cameraWithKnownLimit_includesLimitSentence() {
        val v = AlertVoiceAnnouncer(language = "fr-FR")
        val cam = alert(AlertType.MOBILE_CAMERA, speedLimitKmh = 90)
        val cue = v.onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Radar dans 800 mètres. Vitesse limitée à 90 km/h.", cue.text)
    }

    @Test
    fun cameraWithoutOwnLimit_usesSpeedLimitProvider() {
        val v = AlertVoiceAnnouncer(speedLimitAt = { 70 })
        val cam = alert(AlertType.FIXED_CAMERA, speedLimitKmh = null)
        val cue = v.onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Radar dans 800 mètres. Vitesse limitée à 70 km/h.", cue.text)
    }

    @Test
    fun nonPositiveOwnLimit_isTreatedAsUnknown() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA, speedLimitKmh = 0)
        val cue = v.onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Radar dans 800 mètres.", cue.text)
    }

    @Test
    fun police_announcedOnce() {
        val v = AlertVoiceAnnouncer(language = "fr-FR")
        val police = alert(AlertType.POLICE_VISIBLE)
        val cue = v.onStates(listOf(state(police, 800.0, key = "p1"))).single()
        assertEquals("p1", cue.key)
        assertEquals("Police dans 800 mètres.", cue.text)
        assertTrue(v.onStates(listOf(state(police, 300.0, key = "p1"))).isEmpty())
    }

    @Test
    fun nonCameraNonPoliceTypes_areIgnored() {
        val v = AlertVoiceAnnouncer()
        val states = listOf(
            state(alert(AlertType.ACCIDENT_MAJOR), 200.0, key = "acc"),
            state(alert(AlertType.HAZARD_ON_ROAD), 200.0, key = "haz"),
            state(alert(AlertType.HAZARD_WEATHER_FOG), 200.0, key = "fog"),
            state(alert(AlertType.HARARD_ON_ROAD_CAR_STOPPED), 200.0, key = "jam"),
            state(alert(AlertType.UNKNOWN), 200.0, key = "unk")
        )
        assertTrue(v.onStates(states).isEmpty())
        // Still not tracked: the same key later appearing as a camera announces.
        val late = v.onStates(listOf(state(alert(AlertType.FIXED_CAMERA), 200.0, key = "acc")))
        assertEquals(listOf("acc"), late.map { it.key })
    }

    @Test
    fun disappearingStateReEntering_announcesAgain() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        assertEquals(listOf("alert-1"), v.onStates(listOf(state(cam, 700.0))).map { it.key })
        // State vanishes from the tick (e.g. alert removed / driver moved away).
        assertTrue(v.onStates(emptyList()).isEmpty())
        assertEquals(listOf("alert-1"), v.onStates(listOf(state(cam, 700.0))).map { it.key })
    }

    @Test
    fun reset_forgetsEverything() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        assertEquals(listOf("alert-1"), v.onStates(listOf(state(cam, 700.0))).map { it.key })
        v.reset()
        assertEquals(listOf("alert-1"), v.onStates(listOf(state(cam, 700.0))).map { it.key })
    }

    @Test
    fun leavingTriggerRing_andReEntering_announcesAgain() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        // 1001 m: outside the default trigger (yellow) ring, ignored.
        assertTrue(v.onStates(listOf(state(cam, 1001.0))).isEmpty())
        // Enters the ring at exactly 1000 m -> announced.
        assertEquals(listOf("alert-1"), v.onStates(listOf(state(cam, 1000.0))).map { it.key })
        // Leaves the ring again -> forgotten.
        assertTrue(v.onStates(listOf(state(cam, 1500.0))).isEmpty())
        // Re-enters -> announced again.
        assertEquals(listOf("alert-1"), v.onStates(listOf(state(cam, 990.0))).map { it.key })
    }

    @Test
    fun groupedState_stillProducesSingleCue() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        val cues = v.onStates(listOf(state(cam, 750.0, groupCount = 3)))
        assertEquals(1, cues.size)
        assertEquals("alert-1", cues[0].key)
    }

    @Test
    fun categoryCoverage_constants() {
        assertEquals(AlertCategory.CAMERA, AlertType.FIXED_CAMERA.category)
        assertEquals(AlertCategory.POLICE, AlertType.POLICE_HIDING.category)
    }

    // ----------------------------------------------------------------------------------------
    // Languages
    // ----------------------------------------------------------------------------------------

    @Test
    fun english_producesEnglishSentences() {
        val v = AlertVoiceAnnouncer(language = "en-US")
        val cam = alert(AlertType.FIXED_CAMERA, speedLimitKmh = 80)
        val cue = v.onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Speed camera in 800 meters. Speed limit 80 km/h.", cue.text)

        val police = alert(AlertType.POLICE_HIDING)
        assertEquals(
            "Police in 800 meters.",
            v.onStates(listOf(state(police, 800.0, key = "p"))).single().text
        )
    }

    @Test
    fun unknownLanguage_fallsBackToEnglish() {
        val v = AlertVoiceAnnouncer(language = "xx-YY")
        val cam = alert(AlertType.FIXED_CAMERA)
        assertEquals("Speed camera in 800 meters.", v.onStates(listOf(state(cam, 800.0))).single().text)
    }

    @Test
    fun otherLanguages_produceLocalizedSentences() {
        val cam = alert(AlertType.FIXED_CAMERA, speedLimitKmh = 80)
        val de = AlertVoiceAnnouncer(language = "de-DE").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Blitzer in 800 Metern. Tempolimit 80 km/h.", de.text)
        val es = AlertVoiceAnnouncer(language = "es-ES").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Radar en 800 metros. Límite de velocidad 80 km/h.", es.text)
        val it = AlertVoiceAnnouncer(language = "it-IT").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Autovelox tra 800 metri. Limite di velocità 80 km/h.", it.text)
        val pt = AlertVoiceAnnouncer(language = "pt-PT").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Radar em 800 metros. Limite de velocidade 80 km/h.", pt.text)
        val nl = AlertVoiceAnnouncer(language = "nl-NL").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Snelheidscamera over 800 meter. Snelheidslimiet 80 km/h.", nl.text)
        val pl = AlertVoiceAnnouncer(language = "pl-PL").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Fotoradar za 800 metrów. Ograniczenie prędkości 80 km/h.", pl.text)
    }

    // ----------------------------------------------------------------------------------------
    // Reroute phrases
    // ----------------------------------------------------------------------------------------

    @Test
    fun rerouteHelpers_frenchAndEnglish() {
        assertEquals("Recalcul de l'itinéraire…", reroutingText("fr-FR"))
        assertEquals("Itinéraire recalculé.", recalculatedText("fr-FR"))
        assertEquals("Vous êtes hors itinéraire.", offRouteText("fr-FR"))
        assertEquals("Rerouting…", reroutingText("en-US"))
        assertEquals("Route recalculated.", recalculatedText("en-US"))
        assertEquals("You are off route.", offRouteText("en-US"))
        // Unknown language falls back to English.
        assertEquals("Rerouting…", reroutingText("zz"))
        assertEquals("Route recalculated.", recalculatedText("zz"))
    }
}
