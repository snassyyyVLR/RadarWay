package com.radarway.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskModelTest {

    private val driver = LatLon(48.0, 2.0)

    private fun radar(id: String, at: LatLon): Radar = Radar(
        number = id,
        kind = RadarKind.ETF,
        rawKind = "ETF",
        commissionedRaw = "",
        vmaKmh = 80,
        lat = at.lat,
        lon = at.lon
    )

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

    private fun north(meters: Double) = Geo.destination(driver, 0.0, meters)

    // ----------------------------------------------------------------------------------------
    // Levels
    // ----------------------------------------------------------------------------------------

    @Test
    fun levelThresholds_areGreenYellowOrangeRed() {
        assertEquals(ProximityLevel.GREEN, RiskModel.levelFor(0))
        assertEquals(ProximityLevel.GREEN, RiskModel.levelFor(24))
        assertEquals(ProximityLevel.YELLOW, RiskModel.levelFor(25))
        assertEquals(ProximityLevel.YELLOW, RiskModel.levelFor(49))
        assertEquals(ProximityLevel.ORANGE, RiskModel.levelFor(50))
        assertEquals(ProximityLevel.ORANGE, RiskModel.levelFor(74))
        assertEquals(ProximityLevel.RED, RiskModel.levelFor(75))
        assertEquals(ProximityLevel.RED, RiskModel.levelFor(100))
    }

    // ----------------------------------------------------------------------------------------
    // nearbyRisk
    // ----------------------------------------------------------------------------------------

    @Test
    fun noDriverOrNoThreats_isZeroGreen() {
        assertEquals(0, RiskModel.nearbyRisk(emptyList(), emptyList(), driver, speeding = false).score)
        val none = RiskModel.nearbyRisk(listOf(radar("r1", north(1000.0))), emptyList(), null, speeding = true)
        assertEquals(0, none.score)
        assertEquals(ProximityLevel.GREEN, none.level)
        assertEquals(0, none.radarsWithin5Km)
    }

    @Test
    fun radarsAddFiveEach_cappedAtForty() {
        val three = (1..3).map { radar("r$it", north(1000.0)) }
        assertEquals(15, RiskModel.nearbyRisk(three, emptyList(), driver, false).score)

        val twenty = (1..20).map { radar("r$it", north(1000.0)) }
        val snapshot = RiskModel.nearbyRisk(twenty, emptyList(), driver, false)
        assertEquals(40, snapshot.score)
        assertEquals(ProximityLevel.YELLOW, snapshot.level)
        assertEquals(20, snapshot.radarsWithin5Km)
    }

    @Test
    fun policeAddTwelveEach_cappedAtThirtySix() {
        val one = RiskModel.nearbyRisk(emptyList(), listOf(alert(AlertType.POLICE_VISIBLE, "p1", north(800.0))), driver, false)
        assertEquals(12, one.score)
        assertEquals(1, one.policeWithin5Km)
        assertEquals(ProximityLevel.GREEN, one.level)

        val many = (1..10).map { alert(AlertType.POLICE_HIDING, "p$it", north(800.0)) }
        val capped = RiskModel.nearbyRisk(emptyList(), many, driver, false)
        assertEquals(36, capped.score)
        assertEquals(10, capped.policeWithin5Km)
    }

    @Test
    fun onlyPoliceCategoryCountsAsPolice() {
        val alerts = listOf(
            alert(AlertType.POLICE_VISIBLE, "p1", north(500.0)),
            alert(AlertType.ACCIDENT_MAJOR, "a1", north(500.0)),
            alert(AlertType.HAZARD_ON_ROAD, "h1", north(500.0)),
            alert(AlertType.FIXED_CAMERA, "c1", north(500.0))
        )
        val snapshot = RiskModel.nearbyRisk(emptyList(), alerts, driver, false)
        assertEquals(1, snapshot.policeWithin5Km)
        assertEquals(12, snapshot.score)
    }

    @Test
    fun encountersAndCameraPasses_addWeightedAndCapped() {
        val base = RiskModel.nearbyRisk(emptyList(), emptyList(), driver, false, policeEncounters = 1)
        assertEquals(6, base.score)
        assertEquals(1, base.policeEncounters)

        val cappedEncounters = RiskModel.nearbyRisk(emptyList(), emptyList(), driver, false, policeEncounters = 10)
        assertEquals(18, cappedEncounters.score)

        val passes = RiskModel.nearbyRisk(emptyList(), emptyList(), driver, false, cameraPasses = 2)
        assertEquals(8, passes.score)
        assertEquals(2, passes.cameraPasses)

        val cappedPasses = RiskModel.nearbyRisk(emptyList(), emptyList(), driver, false, cameraPasses = 10)
        assertEquals(12, cappedPasses.score)
    }

    @Test
    fun speeding_addsFifteenAndClampsAtHundred() {
        val calm = RiskModel.nearbyRisk(emptyList(), emptyList(), driver, speeding = false)
        val fast = RiskModel.nearbyRisk(emptyList(), emptyList(), driver, speeding = true)
        assertEquals(0, calm.score)
        assertEquals(15, fast.score)
        assertTrue(fast.speeding)

        val everything = RiskModel.nearbyRisk(
            radars = (1..20).map { radar("r$it", north(500.0)) },
            alerts = (1..10).map { alert(AlertType.POLICE_VISIBLE, "p$it", north(500.0)) },
            driver = driver,
            speeding = true,
            policeEncounters = 10,
            cameraPasses = 10
        )
        assertEquals(100, everything.score)
        assertEquals(ProximityLevel.RED, everything.level)
    }

    @Test
    fun riskIsDeliberatelyPessimistic_inASurveilledTown() {
        // 2 radars + 1 police report + 1 camera pass + speeding near town → high band, not "low".
        val radars = listOf(radar("r1", north(1000.0)), radar("r2", north(2000.0)))
        val alerts = listOf(alert(AlertType.POLICE_VISIBLE, "p1", north(1500.0)))
        val snapshot = RiskModel.nearbyRisk(radars, alerts, driver, speeding = true, cameraPasses = 1)
        // 2*5 + 12 + 4 + 15 = 41 → YELLOW (moderate), visibly non-zero.
        assertEquals(41, snapshot.score)
        assertEquals(ProximityLevel.YELLOW, snapshot.level)
    }

    @Test
    fun windowBoundary_isInclusiveAtFiveKilometres() {
        val inside = RiskModel.nearbyRisk(listOf(radar("r1", north(4_999.0))), emptyList(), driver, false)
        assertEquals(1, inside.radarsWithin5Km)
        val outside = RiskModel.nearbyRisk(listOf(radar("r1", north(5_001.0))), emptyList(), driver, false)
        assertEquals(0, outside.radarsWithin5Km)
        assertEquals(0, outside.score)

        val closer = RiskModel.nearbyRisk(listOf(radar("r1", north(5_001.0))), emptyList(), driver, false, windowMeters = 6_000.0)
        assertEquals(1, closer.radarsWithin5Km)
    }

    // ----------------------------------------------------------------------------------------
    // routeRiskPer100Km
    // ----------------------------------------------------------------------------------------

    private fun straightRouteKm(km: Double): List<LatLon> {
        val points = ArrayList<LatLon>()
        val steps = 10
        for (i in 0..steps) points += LatLon(48.0 + (km / 111.0) * i / steps, 2.0)
        return points
    }

    @Test
    fun routeRisk_oneRadarNearA10kmRoute_isEight() {
        val geometry = straightRouteKm(10.0)
        val mid = geometry[5]
        val offLine = Geo.destination(mid, 90.0, 50.0)
        val risk = RiskModel.routeRiskPer100Km(geometry, 10_000.0, listOf(radar("r1", offLine)), emptyList())
        // points = 1 * 8 = 8 → 8 * 10 / 10 km = 8.0
        assertEquals(8.0, risk, 1e-6)
    }

    @Test
    fun routeRisk_radarFarFromTheRoute_isIgnored() {
        val geometry = straightRouteKm(10.0)
        val far = Geo.destination(geometry[5], 90.0, 500.0)
        assertEquals(0.0, RiskModel.routeRiskPer100Km(geometry, 10_000.0, listOf(radar("r1", far)), emptyList()), 1e-9)
    }

    @Test
    fun routeRisk_policeNearTheRoute_isFifteenEach() {
        val geometry = straightRouteKm(10.0)
        val onRoute = Geo.destination(geometry[3], 90.0, 200.0)
        val risk = RiskModel.routeRiskPer100Km(
            geometry, 10_000.0, emptyList(), listOf(alert(AlertType.POLICE_VISIBLE, "p1", onRoute))
        )
        assertEquals(15.0, risk, 1e-6)

        val aside = Geo.destination(geometry[3], 90.0, 300.0)
        assertEquals(
            0.0,
            RiskModel.routeRiskPer100Km(geometry, 10_000.0, emptyList(), listOf(alert(AlertType.POLICE_VISIBLE, "p2", aside))),
            1e-9
        )
    }

    @Test
    fun routeRisk_countsEachRadarOnlyOnce() {
        val geometry = straightRouteKm(10.0)
        val mid = Geo.destination(geometry[5], 90.0, 40.0)
        val duplicated = listOf(radar("r1", mid), radar("r1", mid))
        // Out-and-back route sees the same radar twice but counts it once: 8 * 10 / 10 = 8.
        val outAndBack = geometry + geometry.reversed().drop(1)
        assertEquals(8.0, RiskModel.routeRiskPer100Km(outAndBack, 10_000.0, duplicated, emptyList()), 1e-6)
    }

    @Test
    fun routeRisk_shortRouteUsesHalfKilometreFloor() {
        val geometry = straightRouteKm(0.4)
        val onRoute = Geo.destination(geometry[5], 90.0, 30.0)
        // 8 points * 10 / max(0.5, 0.4) = 160
        assertEquals(160.0, RiskModel.routeRiskPer100Km(geometry, 400.0, listOf(radar("r1", onRoute)), emptyList()), 1e-6)
    }

    @Test
    fun routeRisk_degenerateInputs_areZero() {
        assertEquals(0.0, RiskModel.routeRiskPer100Km(emptyList(), 10_000.0, emptyList(), emptyList()), 1e-9)
        assertEquals(0.0, RiskModel.routeRiskPer100Km(straightRouteKm(5.0), 0.0, emptyList(), emptyList()), 1e-9)
        assertEquals(0.0, RiskModel.routeRiskPer100Km(straightRouteKm(5.0), -100.0, emptyList(), emptyList()), 1e-9)
        assertEquals(0.0, RiskModel.routeRiskPer100Km(straightRouteKm(5.0), Double.NaN, emptyList(), emptyList()), 1e-9)
    }

    @Test
    fun categoryHelpers_detectPoliceAndCameras() {
        val police = alert(AlertType.POLICE_VISIBLE, "p", driver)
        val camera = alert(AlertType.FIXED_CAMERA, "c", driver)
        val hazard = alert(AlertType.HAZARD_ON_ROAD, "h", driver)
        assertTrue(RiskModel.isPolice(police))
        assertFalse(RiskModel.isPolice(camera))
        assertTrue(RiskModel.isCamera(camera))
        assertFalse(RiskModel.isCamera(hazard))
    }

    @Test
    fun routeHits_listsTheRadarsAndPoliceTheRoutePasses() {
        val geometry = straightRouteKm(10.0)
        val mid = geometry[5]
        val onRoute = Geo.destination(mid, 90.0, 40.0)
        val far = Geo.destination(mid, 90.0, 500.0)
        val policeOnRoute = Geo.destination(geometry[3], 90.0, 200.0)

        val hits = RiskModel.routeHits(
            geometry, 10_000.0,
            radars = listOf(radar("r1", onRoute), radar("r2", far)),
            alerts = listOf(alert(AlertType.POLICE_VISIBLE, "p1", policeOnRoute))
        )

        assertEquals(listOf("official:r1"), hits.radars.map { it.id })
        assertEquals(listOf("p1"), hits.police.map { it.id })
        assertEquals(RiskModel.RADAR_POINTS + RiskModel.POLICE_POINTS, hits.points)
        assertEquals(2, hits.locations.size)
        assertFalse(hits.isEmpty)
    }

    @Test
    fun routeHits_noHits_isEmpty() {
        val geometry = straightRouteKm(10.0)
        val hits = RiskModel.routeHits(geometry, 10_000.0, emptyList(), emptyList())
        assertTrue(hits.isEmpty)
        assertEquals(0, hits.points)
        assertTrue(hits.locations.isEmpty())
        assertTrue(RiskModel.routeHits(emptyList(), 10_000.0, emptyList(), emptyList()).isEmpty)
    }

    // ----------------------------------------------------------------------------------------
    // Time-aware control hotspots (full edition)
    // ----------------------------------------------------------------------------------------

    /** 2024-01-01T08:00:00Z — a Monday, 8 h. */
    private val monday8hUtc = 1_704_096_000_000L

    private fun hotspotCluster(at: LatLon): HotspotCluster {
        val events = listOf(
            HotspotEvent("h1", at.lat, at.lon, monday8hUtc, HotspotKind.POLICE, "D 606"),
            HotspotEvent("h2", at.lat, at.lon, monday8hUtc + 600_000L, HotspotKind.POLICE, "D 606")
        )
        return Hotspots.clusters(events, java.util.TimeZone.getTimeZone("UTC")).single()
    }

    @Test
    fun routeRiskPer100Km_addsHotspotPointsOnlyAtAFrequentSlot() {
        val geometry = straightRouteKm(1.0)
        val cluster = hotspotCluster(geometry[geometry.size / 2])
        val slotMonday8h = Hotspots.slot(0, 8)
        val slotMonday12h = Hotspots.slot(0, 12)

        val active = RiskModel.routeRiskPer100Km(
            geometry, 1_000.0, emptyList(), emptyList(),
            hotspots = listOf(cluster), slot = slotMonday8h
        )
        assertEquals(RiskModel.HOTSPOT_POINTS * 10.0 / 1.0, active, 1e-9)
        // Not a frequent slot: no extra risk.
        assertEquals(
            0.0,
            RiskModel.routeRiskPer100Km(
                geometry, 1_000.0, emptyList(), emptyList(),
                hotspots = listOf(cluster), slot = slotMonday12h
            ),
            1e-9
        )
        // No slot (legal edition / disabled): unchanged.
        assertEquals(
            0.0,
            RiskModel.routeRiskPer100Km(
                geometry, 1_000.0, emptyList(), emptyList(), hotspots = listOf(cluster), slot = -1
            ),
            1e-9
        )
    }

    @Test
    fun routeHotspotHits_keepsOnlyActiveHotspotsNearTheRoute() {
        val geometry = straightRouteKm(2.0)
        val mid = geometry[geometry.size / 2]
        val onRoute = hotspotCluster(mid)
        val far = hotspotCluster(Geo.destination(mid, 90.0, 1_500.0))
        val slot = Hotspots.slot(0, 8)

        val hits = RiskModel.routeHotspotHits(geometry, 2_000.0, listOf(onRoute, far), slot)
        assertEquals(1, hits.size)
        assertEquals(mid.lat, hits[0].lat, 1e-6)
        assertTrue(RiskModel.routeHotspotHits(geometry, 2_000.0, listOf(onRoute), Hotspots.slot(0, 20)).isEmpty())
        assertTrue(RiskModel.routeHotspotHits(emptyList(), 2_000.0, listOf(onRoute), slot).isEmpty())
        assertTrue(RiskModel.routeHotspotHits(geometry, 2_000.0, emptyList(), slot).isEmpty())
    }
}
