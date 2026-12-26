package com.radarway.app.core

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.sqrt

/** Kind of control kept in the local hotspot log. */
enum class HotspotKind(val code: String) {
    POLICE("police"),
    CAMERA("camera");

    companion object {
        fun fromCode(raw: String?): HotspotKind? =
            entries.firstOrNull { it.code == raw?.trim()?.lowercase() }
    }
}

/**
 * One control report (SABRE police or camera alert) as kept in the local hotspot log: where, when
 * it was reported, what kind and the road name (reported street, or the road driven when
 * received). Local only — the log never leaves the phone.
 */
data class HotspotEvent(
    /** Dedupe key of the source report (alert `dedupeKey()`), so a report is counted once. */
    val id: String,
    val lat: Double,
    val lon: Double,
    /** Report time, epoch milliseconds (receipt time when the report carried none). */
    val reportTsMs: Long,
    val kind: HotspotKind,
    val road: String?
)

/**
 * A cluster of historical control reports at one spot with its weekday × hour histogram
 * (7 × 24 slots, Monday = 0 … Sunday = 6, local time).
 */
class HotspotCluster(
    val lat: Double,
    val lon: Double,
    /** Road name most often reported for this spot, or null when none carried one. */
    val road: String?,
    val police: Int,
    val cameras: Int,
    private val hourly: IntArray
) {
    val total: Int get() = police + cameras
    val latLon: LatLon get() = LatLon(lat, lon)

    /** Reports in [weekday] (0 = Monday) at [hour]. */
    fun count(weekday: Int, hour: Int): Int = hourly[Hotspots.slot(weekday, hour)]

    /** Reports in [weekday] within ±[window] hours of [hour]. */
    fun countAround(weekday: Int, hour: Int, window: Int = 1): Int {
        var sum = 0
        val from = (hour - window).coerceIn(0, 23)
        val to = (hour + window).coerceIn(0, 23)
        for (h in from..to) sum += count(weekday, h)
        return sum
    }

    /** True when the spot is frequently controlled at [slot] (weekday × hour, slot / 24, slot % 24). */
    fun isFrequentAt(slot: Int): Boolean {
        if (slot !in 0 until Hotspots.SLOTS) return false
        return countAround(slot / 24, slot % 24, 1) >= Hotspots.FREQUENT_MIN
    }

    /** A 3-hour window (`startHour`..`endHour`, inclusive) holding [count] reports. */
    data class Window(val startHour: Int, val endHour: Int, val count: Int)

    /**
     * Busiest 3-hour window for [weekday] near [hour]: the hour within ±[searchHours] with the
     * most reports in its ±1 h neighbourhood, returned as that hour ±1 (clipped to 0..23).
     * Null when no report falls inside the search range.
     */
    fun busyWindow(weekday: Int, hour: Int, searchHours: Int = 3): Window? {
        var bestHour = -1
        var bestCount = 0
        val from = (hour - searchHours).coerceIn(0, 23)
        val to = (hour + searchHours).coerceIn(0, 23)
        for (h in from..to) {
            val c = countAround(weekday, h, 1)
            if (c > bestCount) {
                bestCount = c
                bestHour = h
            }
        }
        if (bestHour < 0) return null
        return Window(
            startHour = (bestHour - 1).coerceIn(0, 23),
            endHour = (bestHour + 1).coerceIn(0, 23),
            count = bestCount
        )
    }

    /** Copy of the 168-slot histogram (read-only view for the heatmap screen). */
    fun histogram(): IntArray = hourly.copyOf()

    /** A 3-hour window on one weekday (`startHour`..`endHour`, inclusive) holding [count] reports. */
    data class WeeklyWindow(val weekday: Int, val startHour: Int, val endHour: Int, val count: Int)

    /** The busiest 3-hour window of the whole week, or null when the cluster is empty. */
    fun weeklyPeak(): WeeklyWindow? {
        var bestDay = -1
        var bestHour = -1
        var bestCount = 0
        for (d in 0 until 7) {
            for (h in 0 until 24) {
                val c = countAround(d, h, 1)
                if (c > bestCount) {
                    bestCount = c
                    bestDay = d
                    bestHour = h
                }
            }
        }
        if (bestDay < 0) return null
        return WeeklyWindow(
            weekday = bestDay,
            startHour = (bestHour - 1).coerceIn(0, 23),
            endHour = (bestHour + 1).coerceIn(0, 23),
            count = bestCount
        )
    }
}

/**
 * Pure analysis of the local control-report log (full edition only):
 *
 *  - [eventFromAlert] turns received SABRE police / camera alerts into log events;
 *  - [clusters] groups the events into spots (≤ [CLUSTER_RADIUS_M] apart) with a weekday × hour
 *    histogram — "how often is this road controlled on Tuesday at 8 am";
 *  - [isFrequent] / [Cluster.isFrequentAt] decide when a spot counts as "frequently controlled";
 *  - [routeHint] finds the first such spot along a route at the current weekday × hour;
 *  - [aggregate] sums every cluster into one 7 × 24 histogram for the heatmap screen.
 *
 * Weekday numbering is Monday = 0 … Sunday = 6 (local time zone of the device).
 */
object Hotspots {
    /** Weekday × hour slots in one week. */
    const val SLOTS: Int = 168

    /** Reports closer than this to a spot's first report join the same cluster. */
    const val CLUSTER_RADIUS_M: Double = 120.0

    /** A spot is "frequently controlled" at a slot with at least this many reports in ±1 h. */
    const val FREQUENT_MIN: Int = 2

    /** Search radius around a route for the time-of-day hint. */
    const val ROUTE_HINT_CORRIDOR_M: Double = 50.0

    /** Slot index of a weekday (0 = Monday) and hour (0..23). */
    fun slot(weekday: Int, hour: Int): Int = weekday.coerceIn(0, 6) * 24 + hour.coerceIn(0, 23)

    /** Weekday (0 = Monday) × hour slot of [epochMs] in [zone]. */
    fun slotOf(epochMs: Long, zone: TimeZone = TimeZone.getDefault()): Int {
        val cal = Calendar.getInstance(zone)
        cal.timeInMillis = epochMs
        // Calendar.DAY_OF_WEEK: 1 = Sunday … 7 = Saturday → 0 = Monday … 6 = Sunday.
        val weekday = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
        return slot(weekday, cal.get(Calendar.HOUR_OF_DAY))
    }

    /**
     * Log event for a received SABRE alert, or null when the alert is not a police / camera
     * report or has no usable position. The timestamp is the report time when it looks like a
     * plausible epoch-millis instant, otherwise [receivedAtMs].
     */
    fun eventFromAlert(alert: SabreAlert, receivedAtMs: Long = System.currentTimeMillis()): HotspotEvent? {
        val kind = when (alert.category) {
            AlertCategory.POLICE -> HotspotKind.POLICE
            AlertCategory.CAMERA -> HotspotKind.CAMERA
            else -> return null
        }
        if (!alert.lat.isFinite() || !alert.lon.isFinite()) return null
        if (alert.lat !in -90.0..90.0 || alert.lon !in -180.0..180.0) return null
        val ts = if (alert.reportTs in MIN_PLAUSIBLE_MS..(receivedAtMs + DAY_MS)) alert.reportTs else receivedAtMs
        return HotspotEvent(
            id = alert.dedupeKey(),
            lat = alert.lat,
            lon = alert.lon,
            reportTsMs = ts,
            kind = kind,
            road = alert.streetName.trim().takeIf { it.isNotEmpty() }
        )
    }

    /**
     * Greedy leader clustering of [events] (oldest first): a report joins the closest existing
     * cluster whose anchor (its first report's position) is within [CLUSTER_RADIUS_M], otherwise
     * it starts a new cluster. Invalid coordinates are skipped. The result is sorted by total
     * reports (descending), then by latitude for a stable order.
     */
    fun clusters(events: List<HotspotEvent>, zone: TimeZone = TimeZone.getDefault()): List<HotspotCluster> {
        if (events.isEmpty()) return emptyList()
        val valid = events.filter {
            it.lat.isFinite() && it.lon.isFinite() && it.lat in -90.0..90.0 && it.lon in -180.0..180.0
        }
        if (valid.isEmpty()) return emptyList()
        val builders = ArrayList<Builder>()
        for (e in valid.sortedBy { it.reportTsMs }) {
            val slot = slotOf(e.reportTsMs, zone)
            var best: Builder? = null
            var bestDistance = CLUSTER_RADIUS_M
            for (b in builders) {
                val d = approxDistanceMeters(e.lat, e.lon, b.anchorLat, b.anchorLon)
                if (d <= bestDistance) {
                    bestDistance = d
                    best = b
                }
            }
            if (best != null) {
                best.add(e, slot)
            } else {
                val b = Builder(e)
                b.add(e, slot)
                builders += b
            }
        }
        return builders.map { it.build() }
            .sortedWith(compareByDescending<HotspotCluster> { it.total }.thenBy { it.lat }.thenBy { it.lon })
    }

    /** Sum of every cluster's histogram (the 7 × 24 density grid of the whole log). */
    fun aggregate(clusters: List<HotspotCluster>): IntArray {
        val out = IntArray(SLOTS)
        for (c in clusters) {
            val h = c.histogram()
            for (i in 0 until SLOTS) out[i] += h[i]
        }
        return out
    }

    /** A frequently-controlled spot on a route at the current weekday × hour. */
    data class RouteHint(
        val cluster: HotspotCluster,
        /** Distance along the route geometry to the spot, metres. */
        val alongRouteM: Double,
        /** How far the spot sits from the route, metres. */
        val offRouteM: Double,
        /** Its busiest window near the current hour (same weekday). */
        val window: HotspotCluster.Window
    )

    /**
     * First spot along [route] (within [corridorMeters] of the geometry) that is frequently
     * controlled at [slot]. Null when the route passes none (or the log is empty).
     */
    fun routeHint(
        clusters: List<HotspotCluster>,
        route: List<LatLon>,
        slot: Int,
        corridorMeters: Double = ROUTE_HINT_CORRIDOR_M
    ): RouteHint? {
        if (clusters.isEmpty() || route.size < 2 || slot !in 0 until SLOTS) return null
        if (!corridorMeters.isFinite() || corridorMeters <= 0.0) return null
        val weekday = slot / 24
        val hour = slot % 24
        val cum = DoubleArray(route.size)
        for (i in 1 until route.size) cum[i] = cum[i - 1] + Geo.distanceMeters(route[i - 1], route[i])
        var best: RouteHint? = null
        for (c in clusters) {
            if (!c.isFrequentAt(slot)) continue
            var foundAlong = -1.0
            var foundOff = Double.POSITIVE_INFINITY
            for (i in 1 until route.size) {
                val seg = SnapMath.nearestPointOnSegment(c.latLon, route[i - 1], route[i])
                if (seg.distanceMeters <= corridorMeters && seg.distanceMeters < foundOff) {
                    foundOff = seg.distanceMeters
                    foundAlong = cum[i - 1] + Geo.distanceMeters(route[i - 1], seg.snapped)
                }
            }
            if (foundAlong < 0.0) continue
            if (best == null || foundAlong < best.alongRouteM) {
                val window = c.busyWindow(weekday, hour) ?: continue
                best = RouteHint(cluster = c, alongRouteM = foundAlong, offRouteM = foundOff, window = window)
            }
        }
        return best
    }

    private const val MIN_PLAUSIBLE_MS = 1_000_000_000_000L
    private const val DAY_MS = 86_400_000L

    private fun approxDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = (lat2 - lat1) * 111_320.0
        val dLon = (lon2 - lon1) * 111_320.0 * maxOf(0.1, cos(Math.toRadians((lat1 + lat2) / 2.0)))
        return sqrt(dLat * dLat + dLon * dLon)
    }

    private class Builder(first: HotspotEvent) {
        val anchorLat: Double = first.lat
        val anchorLon: Double = first.lon
        private val lats = ArrayList<Double>()
        private val lons = ArrayList<Double>()
        private val hourly = IntArray(SLOTS)
        private val roads = HashMap<String, Int>()
        private var police = 0
        private var cameras = 0

        fun add(e: HotspotEvent, slot: Int) {
            lats += e.lat
            lons += e.lon
            hourly[slot]++
            if (e.kind == HotspotKind.POLICE) police++ else cameras++
            val road = e.road?.trim()?.takeIf { it.isNotEmpty() }
            if (road != null) roads[road] = (roads[road] ?: 0) + 1
        }

        fun build(): HotspotCluster = HotspotCluster(
            lat = lats.average(),
            lon = lons.average(),
            road = roads.maxByOrNull { it.value }?.key,
            police = police,
            cameras = cameras,
            hourly = hourly
        )
    }
}
