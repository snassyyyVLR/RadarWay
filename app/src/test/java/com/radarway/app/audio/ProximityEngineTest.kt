package com.radarway.app.audio

import com.radarway.app.core.AlertSound
import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.SabreAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for [ProximityEngine] and [BeeperPolicy]. No Android classes are touched.
 */
class ProximityEngineTest {

    private val driver = LatLon(48.8566, 2.3522)

    private fun alertAt(
        distanceMeters: Double,
        bearingDeg: Double = 0.0,
        source: String = "waze",
        id: String = "a-$distanceMeters-$bearingDeg",
        type: AlertType = AlertType.POLICE_HIDING,
        origin: SabreAlert.Origin = SabreAlert.Origin.SABRE
    ): SabreAlert {
        val p = Geo.destination(driver, bearingDeg, distanceMeters)
        return SabreAlert(
            source = source,
            id = id,
            type = type,
            rawType = type.code,
            lat = p.lat,
            lon = p.lon,
            headingDeg = null,
            streetName = "",
            reportTs = 0L,
            confirmTs = null,
            origin = origin
        )
    }

    /** Continuous [ProximityState] at a fixed distance for beeper-policy tests. */
    private fun state(
        key: String,
        distance: Double,
        level: ProximityLevel,
        type: AlertType = AlertType.POLICE_HIDING
    ): ProximityState = ProximityState(
        alertKey = key,
        alert = alertAt(distance, id = key, type = type),
        distanceMeters = distance,
        level = level,
        bearingDeg = 0.0
    )

    // ---------------------------------------------------------------------------------------
    // Threshold mapping (AppSettings.levelFor) at exact boundaries
    // ---------------------------------------------------------------------------------------

    @Test
    fun levelMapping_defaultThresholds_exactBoundaries() {
        val s = AppSettings()
        assertEquals(200, s.redDistanceMeters)
        assertEquals(500, s.orangeDistanceMeters)
        assertEquals(1000, s.yellowDistanceMeters)
        assertEquals(2000, s.greenDistanceMeters)

        // "distance <= threshold" belongs to the closer colour.
        assertEquals(ProximityLevel.RED, s.levelFor(0.0))
        assertEquals(ProximityLevel.RED, s.levelFor(200.0))
        assertEquals(ProximityLevel.ORANGE, s.levelFor(200.001))
        assertEquals(ProximityLevel.ORANGE, s.levelFor(500.0))
        assertEquals(ProximityLevel.YELLOW, s.levelFor(500.001))
        assertEquals(ProximityLevel.YELLOW, s.levelFor(1000.0))
        assertEquals(ProximityLevel.GREEN, s.levelFor(1000.001))
        assertEquals(ProximityLevel.GREEN, s.levelFor(2000.0))
        assertEquals(null, s.levelFor(2000.001))
    }

    @Test
    fun levelMapping_customThresholds() {
        val s = AppSettings(
            redDistanceMeters = 50,
            orangeDistanceMeters = 150,
            yellowDistanceMeters = 400,
            greenDistanceMeters = 900
        )
        assertEquals(ProximityLevel.RED, s.levelFor(50.0))
        assertEquals(ProximityLevel.ORANGE, s.levelFor(50.1))
        assertEquals(ProximityLevel.ORANGE, s.levelFor(150.0))
        assertEquals(ProximityLevel.YELLOW, s.levelFor(150.1))
        assertEquals(ProximityLevel.YELLOW, s.levelFor(400.0))
        assertEquals(ProximityLevel.GREEN, s.levelFor(400.1))
        assertEquals(ProximityLevel.GREEN, s.levelFor(900.0))
        assertEquals(null, s.levelFor(900.1))
    }

    @Test
    fun levelRank_ordersGreenToRed() {
        assertTrue(ProximityLevel.GREEN.rank < ProximityLevel.YELLOW.rank)
        assertTrue(ProximityLevel.YELLOW.rank < ProximityLevel.ORANGE.rank)
        assertTrue(ProximityLevel.ORANGE.rank < ProximityLevel.RED.rank)
    }

    // ---------------------------------------------------------------------------------------
    // ProximityEngine.evaluate
    // ---------------------------------------------------------------------------------------

    @Test
    fun evaluate_noDriverFix_returnsEmpty() {
        val engine = ProximityEngine()
        val alerts = listOf(alertAt(100.0))
        assertTrue(engine.evaluate(null, alerts, AppSettings(), 1_000L).isEmpty())
    }

    @Test
    fun evaluate_noAlerts_returnsEmpty() {
        val engine = ProximityEngine()
        assertTrue(engine.evaluate(driver, emptyList(), AppSettings(), 1_000L).isEmpty())
    }

    @Test
    fun evaluate_includesOnlyWithinGreen_andSortsByDistanceAscending() {
        val engine = ProximityEngine()
        val settings = AppSettings()
        // Deliberately shuffled: 1500 green, 150 red, 2500 too far, 800 yellow, 400 orange.
        val alerts = listOf(
            alertAt(1500.0, id = "green"),
            alertAt(150.0, id = "red"),
            alertAt(2500.0, id = "far"),
            alertAt(800.0, id = "yellow"),
            alertAt(400.0, id = "orange")
        )

        val states = engine.evaluate(driver, alerts, settings, 1_000L)

        assertEquals(listOf("red", "orange", "yellow", "green"), states.map { it.alert.id })
        assertEquals(
            listOf(
                ProximityLevel.RED,
                ProximityLevel.ORANGE,
                ProximityLevel.YELLOW,
                ProximityLevel.GREEN
            ),
            states.map { it.level }
        )
        val distances = states.map { it.distanceMeters }
        assertEquals(distances.sorted(), distances)
        // Sanity: the computed distances are close to the ones the points were built from.
        assertEquals(150.0, distances[0], 0.5)
        assertEquals(400.0, distances[1], 0.5)
        assertEquals(800.0, distances[2], 0.5)
        assertEquals(1500.0, distances[3], 0.5)
    }

    @Test
    fun evaluate_greenBoundary_includedJustInside_excludedJustOutside() {
        val engine = ProximityEngine()
        val settings = AppSettings(greenDistanceMeters = 2000)
        val inside = alertAt(1999.0, id = "inside")
        val outside = alertAt(2001.0, id = "outside")
        // Guard the fixture itself: the points must actually straddle the boundary.
        assertTrue(Geo.distanceMeters(driver, inside.latLon) < 2000.0)
        assertTrue(Geo.distanceMeters(driver, outside.latLon) > 2000.0)

        val states = engine.evaluate(driver, listOf(inside, outside), settings, 0L)

        assertEquals(listOf("inside"), states.map { it.alert.id })
        assertEquals(ProximityLevel.GREEN, states.single().level)
    }

    @Test
    fun evaluate_redBoundary_exactlyAtRedThresholdIsRed() {
        val engine = ProximityEngine()
        val settings = AppSettings(redDistanceMeters = 200)
        // Geo.destination/distance round-trips with sub-millimetre error, so the "at" point is
        // placed just inside 200 m and the "past" point just beyond: the threshold itself is
        // inclusive ("distance <= 200 m is RED"). The two alerts use different types so the
        // proximity grouping (same type within GROUP_DISTANCE_METERS) does not merge them.
        val atThreshold = alertAt(199.9, id = "at-red", type = AlertType.POLICE_HIDING)
        val justPast = alertAt(200.4, id = "past-red", type = AlertType.POLICE_VISIBLE)
        val dAt = Geo.distanceMeters(driver, atThreshold.latLon)
        val dPast = Geo.distanceMeters(driver, justPast.latLon)
        assertTrue("fixture distance $dAt", dAt <= 200.0)
        assertTrue("fixture distance $dPast", dPast > 200.0)

        val states = engine.evaluate(driver, listOf(atThreshold, justPast), settings, 0L)

        assertEquals(2, states.size)
        val byId = states.associateBy { it.alert.id }
        assertEquals(ProximityLevel.RED, byId.getValue("at-red").level)
        assertEquals(ProximityLevel.ORANGE, byId.getValue("past-red").level)
    }

    @Test
    fun evaluate_computesBearingFromDriverToAlert() {
        val engine = ProximityEngine()
        val east = alertAt(300.0, bearingDeg = 90.0, id = "east")
        val north = alertAt(300.0, bearingDeg = 0.0, id = "north")

        val states = engine.evaluate(driver, listOf(east, north), AppSettings(), 0L)

        val byId = states.associateBy { it.alert.id }
        assertEquals(90.0, byId.getValue("east").bearingDeg, 0.5)
        assertEquals(0.0, byId.getValue("north").bearingDeg, 0.5)
    }

    @Test
    fun evaluate_carriesAlertAndStableKey() {
        val engine = ProximityEngine()
        val radar = alertAt(
            300.0,
            source = "official",
            id = "official:42",
            type = AlertType.FIXED_CAMERA,
            origin = SabreAlert.Origin.OFFICIAL_CSV
        )
        val states = engine.evaluate(driver, listOf(radar), AppSettings(), 0L)
        val s = states.single()
        assertEquals(radar, s.alert)
        assertEquals(engine.alertKey(radar), s.alertKey)
        assertEquals("official\u0000official:42", s.alertKey)
    }

    // ---------------------------------------------------------------------------------------
    // ProximityEngine.evaluate — grouping of close same-type alerts
    // ---------------------------------------------------------------------------------------

    @Test
    fun evaluate_sameTypeWithinGroupDistance_mergesIntoNearestRepresentative() {
        val engine = ProximityEngine()
        val near = alertAt(300.0, id = "near")
        val far = alertAt(350.0, id = "far")
        val apart = Geo.distanceMeters(near.latLon, far.latLon)
        assertTrue("fixture gap $apart m", apart in 49.0..51.0)
        assertTrue(apart <= ProximityEngine.GROUP_DISTANCE_METERS)

        // Passed far-first on purpose: the nearer alert must still be the representative.
        val states = engine.evaluate(driver, listOf(far, near), AppSettings(), 0L)

        val s = states.single()
        assertEquals(2, s.groupCount)
        assertEquals(engine.alertKey(near), s.alertKey)
        assertEquals("near", s.alert.id)
        assertEquals(near, s.alert)
        assertEquals(300.0, s.distanceMeters, 0.5)
        assertEquals(
            listOf(engine.alertKey(near), engine.alertKey(far)),
            s.groupKeys
        )
    }

    @Test
    fun evaluate_sameTypeFartherThanGroupDistance_staysSeparate() {
        val engine = ProximityEngine()
        val a = alertAt(300.0, id = "a")
        val b = alertAt(450.0, id = "b")
        val apart = Geo.distanceMeters(a.latLon, b.latLon)
        assertTrue("fixture gap $apart m", apart in 149.0..151.0)
        assertTrue(apart > ProximityEngine.GROUP_DISTANCE_METERS)

        val states = engine.evaluate(driver, listOf(a, b), AppSettings(), 0L)

        assertEquals(listOf("a", "b"), states.map { it.alert.id })
        assertTrue(states.all { it.groupCount == 1 })
        assertTrue(states.all { it.groupKeys == listOf(it.alertKey) })
    }

    @Test
    fun evaluate_closeAlertsOfDifferentType_staySeparate() {
        val engine = ProximityEngine()
        // Same category (police) but different exact AlertType: grouping compares AlertType.
        val hiding = alertAt(300.0, id = "hiding", type = AlertType.POLICE_HIDING)
        val visible = alertAt(340.0, id = "visible", type = AlertType.POLICE_VISIBLE)
        val apart = Geo.distanceMeters(hiding.latLon, visible.latLon)
        assertTrue("fixture gap $apart m", apart in 39.0..41.0)
        assertTrue(apart <= ProximityEngine.GROUP_DISTANCE_METERS)

        val states = engine.evaluate(driver, listOf(hiding, visible), AppSettings(), 0L)

        assertEquals(listOf("hiding", "visible"), states.map { it.alert.id })
        assertTrue(states.all { it.groupCount == 1 })
        assertTrue(states.all { it.groupKeys == listOf(it.alertKey) })
    }

    @Test
    fun evaluate_groupingDoesNotChainTransitively() {
        val engine = ProximityEngine()
        // a=300 m, b=370 m, c=440 m from the driver along the same bearing:
        // a-b = 70 m (<= 75), b-c = 70 m (<= 75), but a-c = 140 m (> 75).
        val a = alertAt(300.0, id = "a")
        val b = alertAt(370.0, id = "b")
        val c = alertAt(440.0, id = "c")
        val ab = Geo.distanceMeters(a.latLon, b.latLon)
        val bc = Geo.distanceMeters(b.latLon, c.latLon)
        val ac = Geo.distanceMeters(a.latLon, c.latLon)
        assertTrue("a-b $ab m", ab <= ProximityEngine.GROUP_DISTANCE_METERS)
        assertTrue("b-c $bc m", bc <= ProximityEngine.GROUP_DISTANCE_METERS)
        assertTrue("a-c $ac m", ac > ProximityEngine.GROUP_DISTANCE_METERS)

        val states = engine.evaluate(driver, listOf(c, b, a), AppSettings(), 0L)

        // Comparison is against the representative only: {a, b} and separate {c}.
        assertEquals(2, states.size)
        assertEquals("a", states[0].alert.id)
        assertEquals(2, states[0].groupCount)
        assertEquals(listOf(engine.alertKey(a), engine.alertKey(b)), states[0].groupKeys)
        assertEquals("c", states[1].alert.id)
        assertEquals(1, states[1].groupCount)
        assertEquals(listOf(engine.alertKey(c)), states[1].groupKeys)
    }

    @Test
    fun evaluate_groupingIsDeterministicRegardlessOfInputOrder() {
        val engine = ProximityEngine()
        val a = alertAt(300.0, id = "a")
        val b = alertAt(340.0, id = "b")
        val c = alertAt(700.0, id = "c")
        val d = alertAt(740.0, id = "d")
        val e = alertAt(1500.0, id = "e")
        val settings = AppSettings()

        val forward = engine.evaluate(driver, listOf(a, b, c, d, e), settings, 0L)
        val reversed = engine.evaluate(driver, listOf(e, d, c, b, a), settings, 0L)
        val shuffled = engine.evaluate(driver, listOf(c, a, e, d, b), settings, 0L)

        assertEquals(forward, reversed)
        assertEquals(forward, shuffled)
        assertEquals(listOf("a", "c", "e"), forward.map { it.alert.id })
        assertEquals(listOf(2, 2, 1), forward.map { it.groupCount })
        assertEquals(listOf(engine.alertKey(a), engine.alertKey(b)), forward[0].groupKeys)
        assertEquals(listOf(engine.alertKey(c), engine.alertKey(d)), forward[1].groupKeys)
        assertEquals(listOf(engine.alertKey(e)), forward[2].groupKeys)
        val distances = forward.map { it.distanceMeters }
        assertEquals(distances.sorted(), distances)
    }

    // ---------------------------------------------------------------------------------------
    // ProximityEngine.detectNewEntries
    // ---------------------------------------------------------------------------------------

    @Test
    fun detectNewEntries_newKeyAndUpgradeOnly() {
        val engine = ProximityEngine()
        val current = listOf(
            state("new", 900.0, ProximityLevel.YELLOW),
            state("upgraded", 150.0, ProximityLevel.RED),
            state("same", 900.0, ProximityLevel.YELLOW),
            state("downgraded", 900.0, ProximityLevel.YELLOW)
        )
        val previous = mapOf(
            "upgraded" to ProximityLevel.ORANGE,
            "same" to ProximityLevel.YELLOW,
            "downgraded" to ProximityLevel.RED
        )

        val fresh = engine.detectNewEntries(previous, current)

        assertEquals(listOf("new", "upgraded"), fresh.map { it.alertKey })
    }

    @Test
    fun detectNewEntries_emptyPrevious_allAreNew() {
        val engine = ProximityEngine()
        val current = listOf(
            state("a", 100.0, ProximityLevel.RED),
            state("b", 900.0, ProximityLevel.YELLOW)
        )
        assertEquals(listOf("a", "b"), engine.detectNewEntries(emptyMap(), current).map { it.alertKey })
    }

    // ---------------------------------------------------------------------------------------
    // BeeperPolicy
    // ---------------------------------------------------------------------------------------

    private class FakeClock(var now: Long = 1_000_000L) {
        fun advance(ms: Long) {
            now += ms
        }
    }

    @Test
    fun beeper_firstEntryBeepsOnce_andNoDuplicateOnSameLevel() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings()
        // 500 m = the edge of the 500 m beep zone, where the repeat interval is the full 10 s.
        val states = listOf(state("k1", 500.0, ProximityLevel.ORANGE))

        val first = policy.onTick(states, s)
        assertEquals(1, first.size)
        val e = first.single()
        assertEquals("k1", e.alertKey)
        assertEquals(AlertType.POLICE_HIDING, e.type)
        assertEquals(AlertSound.CLASSIC_BEEP, e.sound) // default sound for a type
        assertEquals(ProximityLevel.ORANGE, e.level)
        assertEquals(500.0, e.distanceMeters, 0.0)

        // Same level a moment later: no beep.
        clock.advance(500)
        assertTrue(policy.onTick(states, s).isEmpty())
        clock.advance(2_000)
        assertTrue(policy.onTick(states, s).isEmpty())
    }

    @Test
    fun beeper_beepsOnLevelUpgrade() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(beepDistanceMeters = 2000)

        assertEquals(1, policy.onTick(listOf(state("k", 900.0, ProximityLevel.YELLOW)), s).size)
        clock.advance(100)
        // Downgrade (moving away): no beep.
        assertTrue(policy.onTick(listOf(state("k", 1200.0, ProximityLevel.GREEN)), s).isEmpty())
        clock.advance(100)
        // Upgrade yellow -> orange: beep immediately (well before the repeat interval).
        val up1 = policy.onTick(listOf(state("k", 400.0, ProximityLevel.ORANGE)), s)
        assertEquals(1, up1.size)
        assertEquals(ProximityLevel.ORANGE, up1.single().level)
        assertEquals(400.0, up1.single().distanceMeters, 0.0)
        clock.advance(100)
        // Upgrade orange -> red: beep again.
        val up2 = policy.onTick(listOf(state("k", 100.0, ProximityLevel.RED)), s)
        assertEquals(1, up2.size)
        assertEquals(ProximityLevel.RED, up2.single().level)
        // Same level again: nothing.
        clock.advance(100)
        assertTrue(policy.onTick(listOf(state("k", 90.0, ProximityLevel.RED)), s).isEmpty())
    }

    @Test
    fun beeper_repeatsAfterBeepRepeatSeconds() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(beepRepeatSeconds = 10)
        // At the edge of the beep zone the interval is the configured 10 s.
        val states = listOf(state("k", 500.0, ProximityLevel.ORANGE))

        assertEquals(1, policy.onTick(states, s).size)

        clock.advance(9_999)
        assertTrue("must not repeat before 10 s", policy.onTick(states, s).isEmpty())

        clock.advance(1) // exactly 10 000 ms since the last beep
        assertEquals(1, policy.onTick(states, s).size)

        // The repeat timer restarted at the repeat.
        clock.advance(5_000)
        assertTrue(policy.onTick(states, s).isEmpty())
        clock.advance(5_000)
        assertEquals(1, policy.onTick(states, s).size)
    }

    @Test
    fun beeper_repeatTimerRestartsOnUpgrade() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(beepRepeatSeconds = 10, beepDistanceMeters = 2000)

        assertEquals(1, policy.onTick(listOf(state("k", 900.0, ProximityLevel.YELLOW)), s).size)
        clock.advance(8_000)
        assertEquals(1, policy.onTick(listOf(state("k", 400.0, ProximityLevel.ORANGE)), s).size)
        // The repeat timer restarted at the upgrade beep and runs at the *400 m* interval
        // (0.2 + 9.8 * ((400-150)/(2000-150))² ≈ 0.38 s), not the 900 m one (~1.8 s).
        clock.advance(100)
        assertTrue(policy.onTick(listOf(state("k", 400.0, ProximityLevel.ORANGE)), s).isEmpty())
        clock.advance(300)
        assertEquals(1, policy.onTick(listOf(state("k", 400.0, ProximityLevel.ORANGE)), s).size)
    }

    @Test
    fun repeatInterval_acceleratesWithProximity() {
        val s = AppSettings(beepDistanceMeters = 500, beepRepeatSeconds = 10)
        // Urgent zone: a rapid 200 ms blast inside 150 m.
        assertEquals(200L, BeeperPolicy.repeatIntervalMs(0.0, s))
        assertEquals(200L, BeeperPolicy.repeatIntervalMs(150.0, s))
        // Quadratic ramp up to the configured repeat at the edge of the beep zone.
        assertEquals(200L + 9_800L * 0.5102, BeeperPolicy.repeatIntervalMs(400.0, s).toDouble(), 5.0)
        assertEquals(2_000.0, BeeperPolicy.repeatIntervalMs(300.0, s).toDouble(), 25.0)
        assertEquals(10_000L, BeeperPolicy.repeatIntervalMs(500.0, s))
        // Beyond the beep zone the interval never exceeds the configured repeat.
        assertEquals(10_000L, BeeperPolicy.repeatIntervalMs(5_000.0, s))
        // Monotonic: closer never means slower.
        var previous = Long.MAX_VALUE
        for (d in listOf(500.0, 450.0, 400.0, 300.0, 200.0, 150.0, 50.0)) {
            val interval = BeeperPolicy.repeatIntervalMs(d, s)
            assertTrue("interval must not grow as the alert gets closer (d=$d)", interval <= previous)
            previous = interval
        }
        // A configured repeat of 0 keeps the "every tick" behaviour.
        assertEquals(0L, BeeperPolicy.repeatIntervalMs(300.0, AppSettings(beepRepeatSeconds = 0)))
    }

    @Test
    fun beeper_blastsBeepsWhenTheAlertIsRightThere() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(beepDistanceMeters = 500, beepRepeatSeconds = 10)
        val close = listOf(state("k", 120.0, ProximityLevel.RED))

        assertEquals(1, policy.onTick(close, s).size)
        clock.advance(199)
        assertTrue("no repeat before the 200 ms urgent interval", policy.onTick(close, s).isEmpty())
        clock.advance(1)
        assertEquals(1, policy.onTick(close, s).size)
        clock.advance(200)
        assertEquals(1, policy.onTick(close, s).size)
    }

    @Test
    fun beeper_masterSwitchOff_noBeep() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val off = AppSettings(beepEnabled = false)
        val states = listOf(state("k", 100.0, ProximityLevel.RED))

        assertTrue(policy.onTick(states, off).isEmpty())
        clock.advance(20_000)
        assertTrue(policy.onTick(states, off).isEmpty())

        // Turning the master switch back on announces the still-present alert again.
        val on = AppSettings(beepEnabled = true)
        assertEquals(1, policy.onTick(states, on).size)
    }

    @Test
    fun beeper_perAlertToggleOff_noBeep() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(perAlertBeep = mapOf(AlertType.POLICE_HIDING.code to false))
        val muted = state("k", 100.0, ProximityLevel.RED, AlertType.POLICE_HIDING)
        val audible = state("k2", 100.0, ProximityLevel.RED, AlertType.ACCIDENT_MAJOR)

        val events = policy.onTick(listOf(muted, audible), s)

        assertEquals(listOf("k2"), events.map { it.alertKey })
    }

    @Test
    fun beeper_silentSound_noBeep() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(perAlertSound = mapOf(AlertType.POLICE_HIDING.code to AlertSound.SILENT))
        val silent = state("k", 100.0, ProximityLevel.RED, AlertType.POLICE_HIDING)

        assertTrue(policy.onTick(listOf(silent), s).isEmpty())
        clock.advance(60_000)
        assertTrue(policy.onTick(listOf(silent), s).isEmpty())
    }

    @Test
    fun beeper_beyondBeepDistance_noBeep_untilItComesCloser() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(beepDistanceMeters = 500)
        // 700 m is inside the green ring (2000 m) but outside the beep distance.
        assertTrue(policy.onTick(listOf(state("k", 700.0, ProximityLevel.YELLOW)), s).isEmpty())
        clock.advance(1_000)
        assertTrue(policy.onTick(listOf(state("k", 600.0, ProximityLevel.YELLOW)), s).isEmpty())

        // Crossing 500 m: first time inside the beep distance → beep.
        val events = policy.onTick(listOf(state("k", 450.0, ProximityLevel.ORANGE)), s)
        assertEquals(1, events.size)
        assertEquals(450.0, events.single().distanceMeters, 0.0)
    }

    @Test
    fun beeper_beepDistanceBoundary_isInclusive() {
        val policy = BeeperPolicy { 0L }
        val s = AppSettings(beepDistanceMeters = 500)
        assertEquals(1, policy.onTick(listOf(state("k", 500.0, ProximityLevel.ORANGE)), s).size)

        val policy2 = BeeperPolicy { 0L }
        assertTrue(policy2.onTick(listOf(state("k", 500.1, ProximityLevel.ORANGE)), s).isEmpty())
    }

    @Test
    fun beeper_leavingAndReenteringBeepDistance_beepsAgain() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(beepDistanceMeters = 500, beepRepeatSeconds = 10)

        assertEquals(1, policy.onTick(listOf(state("k", 300.0, ProximityLevel.ORANGE)), s).size)
        clock.advance(500)
        // Moves outside the beep distance → forgotten.
        assertTrue(policy.onTick(listOf(state("k", 800.0, ProximityLevel.YELLOW)), s).isEmpty())
        assertEquals(0, policy.trackedCount())
        clock.advance(500)
        // Back inside, same level as before: counts as a first entry again.
        assertEquals(1, policy.onTick(listOf(state("k", 480.0, ProximityLevel.ORANGE)), s).size)
    }

    @Test
    fun beeper_keyRemovalResetsState() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(beepRepeatSeconds = 10)
        val states = listOf(state("k", 300.0, ProximityLevel.ORANGE))

        assertEquals(1, policy.onTick(states, s).size)
        clock.advance(500)
        // Alert disappears from the tick (discarded, no longer in range...).
        assertTrue(policy.onTick(emptyList(), s).isEmpty())
        assertEquals(0, policy.trackedCount())
        clock.advance(500)
        // It is back (same key, same level, even the same clock window): treated as new → beep.
        assertEquals(1, policy.onTick(states, s).size)
    }

    @Test
    fun beeper_unknownKeysForgottenWhileOthersKeepTheirState() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(beepRepeatSeconds = 10)

        assertEquals(
            setOf("keep", "drop"),
            policy.onTick(
                // 500 m = edge of the 500 m beep zone, where the repeat interval is the full 10 s.
                listOf(state("keep", 500.0, ProximityLevel.ORANGE), state("drop", 500.0, ProximityLevel.ORANGE)),
                s
            ).map { it.alertKey }.toSet()
        )
        clock.advance(5_000)
        assertTrue(policy.onTick(listOf(state("keep", 500.0, ProximityLevel.ORANGE)), s).isEmpty())
        assertEquals(1, policy.trackedCount())
        clock.advance(5_000)
        // "keep" repeats after 10 s; "drop" was forgotten and is absent.
        val events = policy.onTick(listOf(state("keep", 500.0, ProximityLevel.ORANGE)), s)
        assertEquals(listOf("keep"), events.map { it.alertKey })
    }

    @Test
    fun beeper_differentAlertTypesUseTheirConfiguredSounds() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings(
            beepDistanceMeters = 1000,
            perAlertSound = mapOf(
                AlertType.POLICE_HIDING.code to AlertSound.HIGH_PITCH,
                AlertType.ACCIDENT_MAJOR.code to AlertSound.SIREN,
                AlertType.FIXED_CAMERA.code to AlertSound.ALARM
            )
        )
        val states = listOf(
            state("police", 300.0, ProximityLevel.ORANGE, AlertType.POLICE_HIDING),
            state("accident", 200.0, ProximityLevel.ORANGE, AlertType.ACCIDENT_MAJOR),
            state("camera", 600.0, ProximityLevel.YELLOW, AlertType.FIXED_CAMERA),
            state("hazard", 700.0, ProximityLevel.YELLOW, AlertType.HAZARD_ON_ROAD)
        )

        val events = policy.onTick(states, s).associateBy { it.alertKey }

        assertEquals(AlertSound.HIGH_PITCH, events.getValue("police").sound)
        assertEquals(AlertSound.SIREN, events.getValue("accident").sound)
        assertEquals(AlertSound.ALARM, events.getValue("camera").sound)
        // No mapping configured → default sound.
        assertEquals(AlertSound.CLASSIC_BEEP, events.getValue("hazard").sound)
        assertEquals(AlertType.HAZARD_ON_ROAD, events.getValue("hazard").type)

        // After a repeat interval the same mapping is used again.
        clock.advance(s.beepRepeatSeconds * 1_000L)
        val repeated = policy.onTick(states, s).associateBy { it.alertKey }
        assertEquals(AlertSound.HIGH_PITCH, repeated.getValue("police").sound)
        assertEquals(AlertSound.SIREN, repeated.getValue("accident").sound)
        assertEquals(AlertSound.ALARM, repeated.getValue("camera").sound)
        assertEquals(AlertSound.CLASSIC_BEEP, repeated.getValue("hazard").sound)
    }

    @Test
    fun beeper_eventsFollowStateOrder() {
        val policy = BeeperPolicy { 0L }
        val states = listOf(
            state("near", 100.0, ProximityLevel.RED),
            state("mid", 300.0, ProximityLevel.ORANGE),
            state("far", 800.0, ProximityLevel.YELLOW)
        )
        val events = policy.onTick(states, AppSettings(beepDistanceMeters = 1000))
        assertEquals(listOf("near", "mid", "far"), events.map { it.alertKey })
    }

    @Test
    fun beeper_resetForgetsEverything() {
        val clock = FakeClock()
        val policy = BeeperPolicy { clock.now }
        val s = AppSettings()
        val states = listOf(state("k", 300.0, ProximityLevel.ORANGE))

        assertEquals(1, policy.onTick(states, s).size)
        policy.reset()
        assertEquals(0, policy.trackedCount())
        clock.advance(100)
        assertEquals(1, policy.onTick(states, s).size)
    }

    @Test
    fun beeper_defaultClockConstructorWorks() {
        val policy = BeeperPolicy()
        val events = policy.onTick(listOf(state("k", 300.0, ProximityLevel.ORANGE)), AppSettings())
        assertEquals(1, events.size)
        assertFalse(events.single().alertKey.isEmpty())
    }
}
