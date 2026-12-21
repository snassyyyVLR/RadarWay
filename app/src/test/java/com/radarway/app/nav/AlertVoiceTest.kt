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
        level: ProximityLevel = ProximityLevel.GREEN,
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
    // Tier sequencing
    // ----------------------------------------------------------------------------------------

    @Test
    fun farThenNear_eachSpokenOnceAsDistanceShrinks() {
        val v = AlertVoiceAnnouncer(language = "fr-FR")
        val cam = alert(AlertType.FIXED_CAMERA, speedLimitKmh = 80)

        assertTrue(v.onStates(listOf(state(cam, 900.0))).isEmpty())

        val far = v.onStates(listOf(state(cam, 750.0)))
        assertEquals(1, far.size)
        assertEquals("alert-1:far", far[0].key)
        assertEquals("Radar de vitesse. Vitesse limitée à 80 km/h. Dans 750 mètres.", far[0].text)

        // Repeated ticks between thresholds produce nothing.
        assertTrue(v.onStates(listOf(state(cam, 500.0))).isEmpty())

        val near = v.onStates(listOf(state(cam, 280.0)))
        assertEquals(1, near.size)
        assertEquals("alert-1:near", near[0].key)
        assertEquals("Vitesse limitée à 80 km/h. Radar dans 300 mètres.", near[0].text)

        // Everything said; closer ticks stay silent.
        assertTrue(v.onStates(listOf(state(cam, 100.0, level = ProximityLevel.RED))).isEmpty())
    }

    @Test
    fun newAlertAt500m_speaksFarOnly() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        val cues = v.onStates(listOf(state(cam, 500.0)))
        assertEquals(listOf("alert-1:far"), cues.map { it.key })
        assertEquals("Radar de vitesse. Dans 500 mètres.", cues[0].text)
    }

    @Test
    fun newAlertAt200m_speaksNearOnly() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        val cues = v.onStates(listOf(state(cam, 200.0)))
        assertEquals(listOf("alert-1:near"), cues.map { it.key })
        assertEquals("Radar dans 200 mètres.", cues[0].text)
        // And no late far cue afterwards.
        assertTrue(v.onStates(listOf(state(cam, 150.0))).isEmpty())
    }

    @Test
    fun cameraWithKnownLimit_includesLimitSentence() {
        val v = AlertVoiceAnnouncer(language = "fr-FR")
        val cam = alert(AlertType.MOBILE_CAMERA, speedLimitKmh = 90)
        val far = v.onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Radar de vitesse. Vitesse limitée à 90 km/h. Dans 800 mètres.", far.text)
        val near = v.onStates(listOf(state(cam, 300.0))).single()
        assertEquals("Vitesse limitée à 90 km/h. Radar dans 300 mètres.", near.text)
    }

    @Test
    fun cameraWithoutOwnLimit_usesSpeedLimitProvider() {
        val v = AlertVoiceAnnouncer(speedLimitAt = { 70 })
        val cam = alert(AlertType.FIXED_CAMERA, speedLimitKmh = null)
        val far = v.onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Radar de vitesse. Vitesse limitée à 70 km/h. Dans 800 mètres.", far.text)
    }

    @Test
    fun nonPositiveOwnLimit_isTreatedAsUnknown() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA, speedLimitKmh = 0)
        val far = v.onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Radar de vitesse. Dans 800 mètres.", far.text)
    }

    @Test
    fun policeFarAndNear() {
        val v = AlertVoiceAnnouncer(language = "fr-FR")
        val police = alert(AlertType.POLICE_VISIBLE)
        val far = v.onStates(listOf(state(police, 800.0, key = "p1"))).single()
        assertEquals("p1:far", far.key)
        assertEquals("Police signalée. Dans 800 mètres.", far.text)
        val near = v.onStates(listOf(state(police, 300.0, key = "p1"))).single()
        assertEquals("p1:near", near.key)
        assertEquals("Police dans 300 mètres.", near.text)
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
        // Still ignored when the same keys later appear as cameras (they were never tracked).
        val late = v.onStates(listOf(state(alert(AlertType.FIXED_CAMERA), 200.0, key = "acc")))
        assertEquals(listOf("acc:near"), late.map { it.key })
    }

    @Test
    fun disappearingStateReEntering_announcesAgain() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        assertEquals(listOf("alert-1:far"), v.onStates(listOf(state(cam, 700.0))).map { it.key })
        // State vanishes from the tick (e.g. alert removed / driver moved away).
        assertTrue(v.onStates(emptyList()).isEmpty())
        // Re-entering the far ring speaks again.
        assertEquals(listOf("alert-1:far"), v.onStates(listOf(state(cam, 700.0))).map { it.key })
        assertEquals(listOf("alert-1:near"), v.onStates(listOf(state(cam, 250.0))).map { it.key })
    }

    @Test
    fun reset_forgetsEverything() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        assertEquals(listOf("alert-1:far"), v.onStates(listOf(state(cam, 700.0))).map { it.key })
        v.reset()
        assertEquals(listOf("alert-1:far"), v.onStates(listOf(state(cam, 700.0))).map { it.key })
        v.reset()
        assertEquals(listOf("alert-1:near"), v.onStates(listOf(state(cam, 250.0))).map { it.key })
    }

    @Test
    fun distanceBeyondFar_isIgnoredAndForgottenForReEntry() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        // 801 m: ignored.
        assertTrue(v.onStates(listOf(state(cam, 801.0))).isEmpty())
        // Enters the far ring -> far cue.
        assertEquals(listOf("alert-1:far"), v.onStates(listOf(state(cam, 800.0))).map { it.key })
        // Leaves the far ring again -> keys forgotten.
        assertTrue(v.onStates(listOf(state(cam, 1200.0))).isEmpty())
        // Re-enters -> far announced again.
        assertEquals(listOf("alert-1:far"), v.onStates(listOf(state(cam, 790.0))).map { it.key })
    }

    @Test
    fun groupedState_stillProducesSingleCue() {
        val v = AlertVoiceAnnouncer()
        val cam = alert(AlertType.FIXED_CAMERA)
        val cues = v.onStates(listOf(state(cam, 750.0, groupCount = 3)))
        assertEquals(1, cues.size)
        assertEquals("alert-1:far", cues[0].key)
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
        val far = v.onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Speed camera. Speed limit 80 km/h. In 800 meters.", far.text)
        val near = v.onStates(listOf(state(cam, 300.0))).single()
        assertEquals("Speed limit 80 km/h. Speed camera in 300 meters.", near.text)

        val police = alert(AlertType.POLICE_HIDING)
        assertEquals(
            "Police reported. In 800 meters.",
            v.onStates(listOf(state(police, 800.0, key = "p"))).single().text
        )
        assertEquals(
            "Police in 300 meters.",
            v.onStates(listOf(state(police, 300.0, key = "p"))).single().text
        )
    }

    @Test
    fun unknownLanguage_fallsBackToEnglish() {
        val v = AlertVoiceAnnouncer(language = "xx-YY")
        val cam = alert(AlertType.FIXED_CAMERA)
        assertEquals("Speed camera. In 800 meters.", v.onStates(listOf(state(cam, 800.0))).single().text)
    }

    @Test
    fun otherLanguages_produceLocalizedSentences() {
        val cam = alert(AlertType.FIXED_CAMERA, speedLimitKmh = 80)
        val de = AlertVoiceAnnouncer(language = "de-DE").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Blitzer. Tempolimit 80 km/h. In 800 Metern.", de.text)
        val es = AlertVoiceAnnouncer(language = "es-ES").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Radar de velocidad. Límite de velocidad 80 km/h. En 800 metros.", es.text)
        val it = AlertVoiceAnnouncer(language = "it-IT").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Autovelox. Limite di velocità 80 km/h. Tra 800 metri.", it.text)
        val pt = AlertVoiceAnnouncer(language = "pt-PT").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Radar de velocidade. Limite de velocidade 80 km/h. Em 800 metros.", pt.text)
        val nl = AlertVoiceAnnouncer(language = "nl-NL").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Snelheidscamera. Snelheidslimiet 80 km/h. Over 800 meter.", nl.text)
        val pl = AlertVoiceAnnouncer(language = "pl-PL").onStates(listOf(state(cam, 800.0))).single()
        assertEquals("Fotoradar. Ograniczenie prędkości 80 km/h. Za 800 metrów.", pl.text)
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
