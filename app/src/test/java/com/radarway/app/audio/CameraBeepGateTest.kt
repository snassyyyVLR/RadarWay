package com.radarway.app.audio

import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.SabreAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Speed cameras only beep while speeding": the camera gate of [BeeperPolicy.onTick] mutes
 * camera-category alerts unless the caller allows them, and forgets them so that going over the
 * limit inside camera range announces the camera immediately.
 */
class CameraBeepGateTest {

    private val driver = LatLon(48.0, 2.0)

    private fun alert(type: AlertType, id: String, at: LatLon): SabreAlert = SabreAlert(
        source = "test",
        id = id,
        type = type,
        rawType = type.code,
        lat = at.lat,
        lon = at.lon,
        headingDeg = null,
        streetName = "",
        reportTs = 0L,
        confirmTs = null
    )

    private fun states(settings: AppSettings): List<ProximityState> {
        val camera = alert(AlertType.FIXED_CAMERA, "cam-1", Geo.destination(driver, 0.0, 300.0))
        val police = alert(AlertType.POLICE_VISIBLE, "pol-1", Geo.destination(driver, 90.0, 300.0))
        return ProximityEngine().evaluate(driver, listOf(camera, police), settings, 0L)
    }

    @Test
    fun cameraIsSilentWhenGateIsClosed_policeStillBeeps() {
        val settings = AppSettings()
        val states = states(settings)
        assertEquals(2, states.size)
        assertTrue(states.all { it.level == ProximityLevel.ORANGE })

        var now = 1_000L
        val policy = BeeperPolicy { now }
        val events = policy.onTick(states, settings, cameraBeepAllowed = false)
        assertEquals(1, events.size)
        assertEquals(AlertType.POLICE_VISIBLE, events.single().type)
    }

    @Test
    fun cameraBeepsAsSoonAsTheGateOpens_evenForAnAlertAlreadyInRange() {
        val settings = AppSettings()
        val states = states(settings)
        var now = 1_000L
        val policy = BeeperPolicy { now }

        // First tick: not speeding -> camera muted, police announced.
        val muted = policy.onTick(states, settings, cameraBeepAllowed = false)
        assertEquals(listOf(AlertType.POLICE_VISIBLE), muted.map { it.type })

        // Same tick time, now speeding -> the camera must announce itself immediately.
        now += 500L
        val allowed = policy.onTick(states, settings, cameraBeepAllowed = true)
        assertEquals(listOf(AlertType.FIXED_CAMERA), allowed.map { it.type })

        // Next tick while still speeding: nothing re-beeps before the repeat interval.
        now += 500L
        assertTrue(policy.onTick(states, settings, cameraBeepAllowed = true).isEmpty())

        // After the repeat interval the camera repeats.
        now += settings.beepRepeatSeconds * 1_000L
        val repeat = policy.onTick(states, settings, cameraBeepAllowed = true)
        assertTrue(repeat.any { it.type == AlertType.FIXED_CAMERA })
    }

    @Test
    fun closingTheGateSilencesTheCameraAgain() {
        val settings = AppSettings()
        val states = states(settings)
        var now = 1_000L
        val policy = BeeperPolicy { now }

        policy.onTick(states, settings, cameraBeepAllowed = true)
        now += settings.beepRepeatSeconds * 1_000L
        val muted = policy.onTick(states, settings, cameraBeepAllowed = false)
        assertTrue(muted.none { it.type == AlertType.FIXED_CAMERA })
    }

    @Test
    fun cameraBeepGateDoesNotAffectOtherCategories() {
        val settings = AppSettings()
        val accident = alert(AlertType.ACCIDENT_MAJOR, "acc-1", Geo.destination(driver, 180.0, 250.0))
        val states = ProximityEngine().evaluate(driver, listOf(accident), settings, 0L)
        val policy = BeeperPolicy { 1_000L }
        val events = policy.onTick(states, settings, cameraBeepAllowed = false)
        assertEquals(listOf(AlertType.ACCIDENT_MAJOR), events.map { it.type })
    }
}
