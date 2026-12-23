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
 * "Beep radars & police only near the speed limit": [BeeperPolicy.onTick] gates CAMERA and POLICE
 * alerts by the driver's speed against the alert's own limit (official radar VMA / SABRE speed
 * limit) or, when unknown, the current road limit — within `overspeedToleranceKmh` of it.
 */
class CameraBeepGateTest {

    private val driver = LatLon(48.0, 2.0)

    private fun alert(type: AlertType, id: String, at: LatLon, limitKmh: Int? = null): SabreAlert =
        SabreAlert(
            source = "test",
            id = id,
            type = type,
            rawType = type.code,
            lat = at.lat,
            lon = at.lon,
            headingDeg = null,
            streetName = "",
            reportTs = 0L,
            confirmTs = null,
            speedLimitKmh = limitKmh
        )

    private fun states(
        settings: AppSettings,
        cameraLimit: Int? = 80,
        policeLimit: Int? = null
    ): List<ProximityState> {
        val camera = alert(AlertType.FIXED_CAMERA, "cam-1", Geo.destination(driver, 0.0, 300.0), cameraLimit)
        val police = alert(AlertType.POLICE_VISIBLE, "pol-1", Geo.destination(driver, 90.0, 300.0), policeLimit)
        return ProximityEngine().evaluate(driver, listOf(camera, police), settings, 0L)
    }

    @Test
    fun silentWellBelowTheLimit_beepsWithinTheTolerance() {
        val settings = AppSettings()
        val states = states(settings, cameraLimit = 80)
        assertEquals(2, states.size)
        assertTrue(states.all { it.level == ProximityLevel.ORANGE })

        var now = 1_000L
        val policy = BeeperPolicy { now }
        // 60 km/h against limit 80 (tolerance 5 → gate opens at 75): nothing beeps.
        assertTrue(policy.onTick(states, settings, speedKmh = 60.0, roadLimitKmh = 80).isEmpty())

        // Just inside the tolerance (76 ≥ 75): radar and police both announce themselves.
        now += 500L
        val events = policy.onTick(states, settings, speedKmh = 76.0, roadLimitKmh = 80)
        assertEquals(setOf(AlertType.FIXED_CAMERA, AlertType.POLICE_VISIBLE), events.map { it.type }.toSet())
    }

    @Test
    fun radarUsesItsOwnLimitBeforeTheRoadLimit() {
        val settings = AppSettings()
        val states = states(settings, cameraLimit = 80)
        var now = 1_000L
        val policy = BeeperPolicy { now }

        // Road limit 50 would open the gate at 45, but the radar's own VMA is 80 → 70 is too slow
        // for the radar (the police report, which has no own limit, still uses the road limit).
        val slow = policy.onTick(states, settings, speedKmh = 70.0, roadLimitKmh = 50)
        assertTrue(slow.none { it.type == AlertType.FIXED_CAMERA })

        // 76 km/h is near the radar's 80 → it beeps.
        now += 500L
        val events = policy.onTick(states, settings, speedKmh = 76.0, roadLimitKmh = 50)
        assertTrue(events.any { it.type == AlertType.FIXED_CAMERA })
    }

    @Test
    fun policeWithoutItsOwnLimitUsesTheRoadLimit() {
        val settings = AppSettings()
        val states = states(settings, cameraLimit = 30, policeLimit = null)
        var now = 1_000L
        val policy = BeeperPolicy { now }

        // Police: road limit 90 → gate at 85; at 70 it stays silent (the radar, VMA 30, beeps).
        val slow = policy.onTick(states, settings, speedKmh = 70.0, roadLimitKmh = 90)
        assertTrue(slow.none { it.type == AlertType.POLICE_VISIBLE })

        now += 500L
        val events = policy.onTick(states, settings, speedKmh = 86.0, roadLimitKmh = 90)
        assertTrue(events.any { it.type == AlertType.POLICE_VISIBLE })
    }

    @Test
    fun unknownSpeedOrLimitNeverSilencesTheAlert() {
        val settings = AppSettings()
        val states = states(settings, cameraLimit = 80)
        var now = 1_000L
        val policy = BeeperPolicy { now }

        // No speed yet: both alerts still beep.
        val noSpeed = policy.onTick(states, settings, speedKmh = null, roadLimitKmh = 80)
        assertEquals(2, noSpeed.size)

        // Limit unknown (no VMA, no road limit): the gate cannot judge → beeps.
        val noLimit = states(settings, cameraLimit = null, policeLimit = null)
        now += 60_000L
        val events = policy.onTick(noLimit, settings, speedKmh = 20.0, roadLimitKmh = null)
        assertEquals(2, events.size)
    }

    @Test
    fun settingOff_disablesTheSpeedGate() {
        val settings = AppSettings(cameraBeepOnlyWhenSpeeding = false)
        val states = states(settings, cameraLimit = 80)
        val policy = BeeperPolicy { 1_000L }
        val events = policy.onTick(states, settings, speedKmh = 60.0, roadLimitKmh = 80)
        assertEquals(2, events.size)
    }

    @Test
    fun otherCategoriesAreNeverSpeedGated() {
        val settings = AppSettings()
        val accident = alert(AlertType.ACCIDENT_MAJOR, "acc-1", Geo.destination(driver, 180.0, 250.0))
        val states = ProximityEngine().evaluate(driver, listOf(accident), settings, 0L)
        val policy = BeeperPolicy { 1_000L }
        val events = policy.onTick(states, settings, speedKmh = 10.0, roadLimitKmh = 80)
        assertEquals(listOf(AlertType.ACCIDENT_MAJOR), events.map { it.type })
    }

    @Test
    fun speedingUpInsideTheBeepZoneAnnouncesImmediately_thenRepeats() {
        val settings = AppSettings()
        val states = states(settings, cameraLimit = 80, policeLimit = Integer.valueOf(80))
        var now = 1_000L
        val policy = BeeperPolicy { now }

        // Below the limit: silent, and the alert is forgotten (not marked as announced).
        assertTrue(policy.onTick(states, settings, speedKmh = 60.0, roadLimitKmh = 80).isEmpty())

        // Speeding up inside the zone: both announce immediately.
        now += 500L
        val first = policy.onTick(states, settings, speedKmh = 82.0, roadLimitKmh = 80)
        assertEquals(2, first.size)

        // Still speeding a moment later: nothing before the repeat interval.
        now += 500L
        assertTrue(policy.onTick(states, settings, speedKmh = 82.0, roadLimitKmh = 80).isEmpty())

        // After the repeat interval the alert repeats.
        now += settings.beepRepeatSeconds * 1_000L + 1_000L
        assertTrue(policy.onTick(states, settings, speedKmh = 82.0, roadLimitKmh = 80).isNotEmpty())
    }

    @Test
    fun slowinDownAgainSilencesTheAlert() {
        val settings = AppSettings()
        val states = states(settings, cameraLimit = 80)
        var now = 1_000L
        val policy = BeeperPolicy { now }

        assertEquals(2, policy.onTick(states, settings, speedKmh = 82.0, roadLimitKmh = 80).size)
        now += settings.beepRepeatSeconds * 1_000L + 1_000L
        // Slowed back to 60: the alert is muted again even though the repeat interval is due.
        assertTrue(policy.onTick(states, settings, speedKmh = 60.0, roadLimitKmh = 80).isEmpty())
    }
}
