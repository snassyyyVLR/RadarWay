package com.radarway.app.core

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Local control-hotspot log analysis (full edition): event extraction from SABRE alerts,
 * weekday × hour slots, clustering, "frequently controlled" windows, route hints and the
 * aggregate heatmap.
 */
class HotspotsTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    /** 2024-01-01T00:00:00Z — a Monday. */
    private val monday0h = 1_704_067_200_000L
    private fun at(dayOffset: Int, hour: Int, minute: Int = 0): Long =
        monday0h + dayOffset * 86_400_000L + hour * 3_600_000L + minute * 60_000L

    private fun alert(
        type: AlertType,
        id: String,
        at: LatLon,
        street: String = "",
        reportTs: Long = 0L
    ): SabreAlert = SabreAlert(
        source = "test",
        id = id,
        type = type,
        rawType = type.code,
        lat = at.lat,
        lon = at.lon,
        headingDeg = null,
        streetName = street,
        reportTs = reportTs,
        confirmTs = null
    )

    private fun event(
        id: String,
        spot: LatLon,
        ts: Long,
        kind: HotspotKind = HotspotKind.POLICE,
        road: String? = null
    ): HotspotEvent = HotspotEvent(id = id, lat = spot.lat, lon = spot.lon, reportTsMs = ts, kind = kind, road = road)

    private val spotA = LatLon(48.85, 2.35)

    @Test
    fun slotOf_isMondayZeroInUtc() {
        assertEquals(0, Hotspots.slotOf(monday0h, utc))
        assertEquals(8, Hotspots.slotOf(at(0, 8, 30), utc))
        // Saturday 07:00 → weekday 5 (Monday = 0), hour 7.
        assertEquals(5 * 24 + 7, Hotspots.slotOf(at(5, 7), utc))
        // Sunday 23:59 → weekday 6, hour 23.
        assertEquals(6 * 24 + 23, Hotspots.slotOf(at(6, 23, 59), utc))
        assertEquals(168, Hotspots.SLOTS)
    }

    @Test
    fun eventFromAlert_keepsPoliceAndCameraReportsOnly() {
        val received = at(2, 10)
        val police = Hotspots.eventFromAlert(
            alert(AlertType.POLICE_VISIBLE, "p1", spotA, street = " D 606 ", reportTs = at(2, 9, 50)),
            received
        )!!
        assertEquals(HotspotKind.POLICE, police.kind)
        assertEquals("D 606", police.road)
        assertEquals(at(2, 9, 50), police.reportTsMs)
        assertEquals("test\u0000p1", police.id)

        val camera = Hotspots.eventFromAlert(alert(AlertType.MOBILE_CAMERA, "c1", spotA), received)!!
        assertEquals(HotspotKind.CAMERA, camera.kind)
        assertNull(camera.road)
        // No report time on the alert → receipt time is used.
        assertEquals(received, camera.reportTsMs)

        assertNull(Hotspots.eventFromAlert(alert(AlertType.ACCIDENT_MAJOR, "a1", spotA), received))
        assertNull(Hotspots.eventFromAlert(alert(AlertType.POLICE_VISIBLE, "bad", LatLon(Double.NaN, 2.35)), received))
        assertNull(Hotspots.eventFromAlert(alert(AlertType.POLICE_VISIBLE, "bad2", LatLon(95.0, 2.35)), received))
    }

    @Test
    fun clusters_groupNearbyReportsAndHistogramWeekdayTimesHour() {
        val far = LatLon(48.86, 2.35) // ~1.1 km north
        val events = listOf(
            event("e1", spotA, at(0, 8, 10), road = "D 606"),
            event("e2", Geo.destination(spotA, 90.0, 40.0), at(0, 8, 40), road = "D 606"),
            event("e3", Geo.destination(spotA, 0.0, 60.0), at(4, 17, 5), kind = HotspotKind.CAMERA, road = "Rue X"),
            event("e4", far, at(1, 9, 0), road = "N 7")
        )
        val clusters = Hotspots.clusters(events, utc)
        assertEquals(2, clusters.size)
        val big = clusters[0]
        assertEquals(3, big.total)
        assertEquals(2, big.police)
        assertEquals(1, big.cameras)
        assertEquals("D 606", big.road)
        assertEquals("Monday 8h", 2, big.count(0, 8))
        assertEquals("Friday 17h", 1, big.count(4, 17))
        assertEquals(0, big.count(2, 8))
        assertTrue(big.isFrequentAt(Hotspots.slot(0, 8)))
        assertFalse(big.isFrequentAt(Hotspots.slot(0, 12)))
        assertFalse(big.isFrequentAt(Hotspots.slot(3, 8)))
        val small = clusters[1]
        assertEquals(1, small.total)
        assertEquals("N 7", small.road)
        // Aggregate = sum over clusters.
        val agg = Hotspots.aggregate(clusters)
        assertEquals(2, agg[Hotspots.slot(0, 8)])
        assertEquals(1, agg[Hotspots.slot(1, 9)])
        assertEquals(1, agg[Hotspots.slot(4,17)])
    }

    @Test
    fun clusters_skipInvalidEventsAndTolerateEmptyInput() {
        assertTrue(Hotspots.clusters(emptyList(), utc).isEmpty())
        val invalid = listOf(
            HotspotEvent("x", Double.NaN, 2.0, at(0, 8), HotspotKind.POLICE, null),
            HotspotEvent("y", 48.85, 200.0, at(0, 8), HotspotKind.POLICE, null)
        )
        assertTrue(Hotspots.clusters(invalid, utc).isEmpty())
    }

    @Test
    fun busyWindowAndWeeklyPeak_findTheBusiestHours() {
        val events = listOf(
            event("e1", spotA, at(0, 7, 10)),
            event("e2", spotA, at(0, 7, 50)),
            event("e3", spotA, at(0, 8, 5)),
            event("e4", spotA, at(2, 18, 0))
        )
        val cluster = Hotspots.clusters(events, utc).single()
        // ...built from 4 reports: Mon 7h ×2, Mon 8h ×1, Wed 18h ×1.
        val window = cluster.busyWindow(weekday = 0, hour = 7, searchHours = 1)!!
        assertTrue(window.startHour <= 7 && window.endHour >= 7)
        assertEquals(3, window.count)
        val peak = cluster.weeklyPeak()!!
        assertEquals(0, peak.weekday)
        assertTrue(peak.startHour <= 7 && peak.endHour >= 7)
        assertEquals(3, peak.count)
        assertNull(Hotspots.clusters(emptyList(), utc).firstOrNull()?.weeklyPeak())
    }

    @Test
    fun routeHint_findsFrequentSpotOnRouteAtTheCurrentSlotOnly() {
        val route = listOf(LatLon(48.85, 2.30), LatLon(48.85, 2.40)) // east-west through spotA
        val events = listOf(
            event("e1", spotA, at(0, 8, 10)),
            event("e2", spotA, at(0, 8, 25))
        )
        val cluster = Hotspots.clusters(events, utc).single()

        val hint = Hotspots.routeHint(listOf(cluster), route, Hotspots.slot(0, 8))
        assertNotNull(hint)
        assertEquals(spotA.lat, hint!!.cluster.lat, 1e-9)
        // spotA is 0.05 deg of longitude east of the route start at lat 48.85 (~3.65 km).
        assertTrue("along=${hint.alongRouteM}", hint.alongRouteM in 3_400.0..3_900.0)
        assertTrue(hint.offRouteM < 5.0)
        assertTrue(hint.window.startHour <= 8 && hint.window.endHour >= 8)

        // Wrong weekday/hour: not frequent → no hint.
        assertNull(Hotspots.routeHint(listOf(cluster), route, Hotspots.slot(3, 8)))
        // Route a kilometre north: outside the corridor.
        val northRoute = listOf(LatLon(48.86, 2.30), LatLon(48.86, 2.40))
        assertNull(Hotspots.routeHint(listOf(cluster), northRoute, Hotspots.slot(0, 8)))
        // Degenerate inputs.
        assertNull(Hotspots.routeHint(emptyList(), route, Hotspots.slot(0, 8)))
        assertNull(Hotspots.routeHint(listOf(cluster), emptyList(), Hotspots.slot(0, 8)))
        assertNull(Hotspots.routeHint(listOf(cluster), route, -1))
    }

    @Test
    fun routeHint_prefersTheFirstSpotAlongTheRoute() {
        val near = spotA
        val farther = LatLon(48.85, 2.33) // before spotA along the eastward route? (2.33 is west of 2.35)
        val route = listOf(LatLon(48.85, 2.30), LatLon(48.85, 2.40))
        val events = listOf(
            event("a1", near, at(0, 8, 0)),
            event("a2", near, at(0, 8, 20)),
            event("b1", farther, at(0, 8, 0)),
            event("b2", farther, at(0, 8, 20))
        )
        val clusters = Hotspots.clusters(events, utc)
        assertEquals(2, clusters.size)
        val hint = Hotspots.routeHint(clusters, route, Hotspots.slot(0, 8))!!
        // 2.33 is ~2.2 km from the start, 2.35 is ~3.65 km: the hint is the closer one.
        assertTrue("along=${hint.alongRouteM}", hint.alongRouteM < 2_600.0)
        assertEquals(2.33, hint.cluster.lon, 0.0005)
    }
}
