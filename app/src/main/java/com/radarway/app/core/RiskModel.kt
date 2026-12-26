package com.radarway.app.core

import kotlin.math.max
import kotlin.math.min

/**
 * Point-in-time risk summary for the area around the driver.
 *
 * @property score 0..100 risk score.
 * @property level colour band derived from [score]: GREEN < 25, YELLOW < 50, ORANGE < 75, RED >= 75.
 * @property radarsWithin5Km official radars inside the risk window.
 * @property policeWithin5Km police alerts inside the risk window.
 * @property policeEncounters session counter of police encounters.
 * @property cameraPasses session counter of camera passes.
 * @property speeding whether the driver is currently above the limit.
 */
data class RiskSnapshot(
    val score: Int,
    val level: ProximityLevel,
    val radarsWithin5Km: Int,
    val policeWithin5Km: Int,
    val policeEncounters: Int,
    val cameraPasses: Int,
    val speeding: Boolean
)

/** Pure, Android-free risk scoring over official radars and SABRE alerts. */
object RiskModel {

    private const val DEFAULT_WINDOW_METERS = 5_000.0
    private const val ROUTE_SAMPLE_METERS = 200.0
    private const val ROUTE_POLICE_METERS = 250.0

    /**
     * Risk of the area around [driver] right now. [radars] = official CSV radars,
     * [alerts] = SABRE alerts (police = [AlertCategory.POLICE]). Window 5 km.
     *
     * Scoring (deliberately pessimistic — the counter is a deterrent, not a guarantee):
     * each radar within the window adds 5 (cap 40); each police alert adds 12 (cap 36);
     * [policeEncounters] * 6 (cap 18); [cameraPasses] * 4 (cap 12); [speeding] adds 15. Total is
     * clamped to 0..100. A null or non-finite [driver] yields score 0 and GREEN with zero nearby
     * counts.
     */
    fun nearbyRisk(
        radars: List<Radar>,
        alerts: List<SabreAlert>,
        driver: LatLon?,
        speeding: Boolean,
        policeEncounters: Int = 0,
        cameraPasses: Int = 0,
        windowMeters: Double = DEFAULT_WINDOW_METERS
    ): RiskSnapshot {
        val encounters = max(0, policeEncounters)
        val passes = max(0, cameraPasses)
        if (driver == null || !driver.lat.isFinite() || !driver.lon.isFinite()) {
            return RiskSnapshot(
                score = 0,
                level = ProximityLevel.GREEN,
                radarsWithin5Km = 0,
                policeWithin5Km = 0,
                policeEncounters = encounters,
                cameraPasses = passes,
                speeding = speeding
            )
        }

        var radarCount = 0
        if (windowMeters > 0.0 && windowMeters.isFinite()) {
            for (radar in radars) {
                if (!radar.lat.isFinite() || !radar.lon.isFinite()) continue
                if (Geo.distanceMeters(driver, radar.latLon) <= windowMeters) radarCount++
            }
        }

        var policeCount = 0
        if (windowMeters > 0.0 && windowMeters.isFinite()) {
            for (alert in alerts) {
                if (!isPolice(alert)) continue
                if (!alert.lat.isFinite() || !alert.lon.isFinite()) continue
                if (Geo.distanceMeters(driver, alert.latLon) <= windowMeters) policeCount++
            }
        }

        val score = (
            min(radarCount * 5, 40) +
                min(policeCount * 12, 36) +
                min(encounters * 6, 18) +
                min(passes * 4, 12) +
                if (speeding) 15 else 0
            ).coerceIn(0, 100)

        return RiskSnapshot(
            score = score,
            level = levelFor(score),
            radarsWithin5Km = radarCount,
            policeWithin5Km = policeCount,
            policeEncounters = encounters,
            cameraPasses = passes,
            speeding = speeding
        )
    }

    /** Risk points of the route's hits: 8 per radar, 15 per police alert (see [routeRiskPer100Km]). */
    const val RADAR_POINTS = 8
    const val POLICE_POINTS = 15

    /** Risk points added at departure time per frequently-controlled historical hotspot on the route. */
    const val HOTSPOT_POINTS = 12

    /** Radars and police alerts a route passes (each counted at most once). */
    data class RouteHits(
        val radars: List<Radar> = emptyList(),
        val police: List<SabreAlert> = emptyList()
    ) {
        val points: Int get() = radars.size * RADAR_POINTS + police.size * POLICE_POINTS
        val isEmpty: Boolean get() = radars.isEmpty() && police.isEmpty()

        /** Hit positions — the points to hand to a router as `exclude_locations`. */
        val locations: List<LatLon> get() = radars.map { it.latLon } + police.map { it.latLon }
    }

    /**
     * Estimated risk per 100 km of a route geometry: radars within [corridorMeters] of any
     * sampled point (every ~200 m) and police alerts within 250 m. Each radar (by [Radar.id])
     * and each alert (by source/id) is counted at most once for the whole route. Risk points
     * = `radarHits * 8 + policeHits * 15`; result = `points * 10 / max(0.5, lengthKm)`.
     * 0.0 when the geometry is empty or the length is not positive.
     *
     * Time-aware (full edition): with [slot] >= 0 and the local control hotspots in [hotspots],
     * every hotspot within 250 m of the route that is frequently controlled at that weekday ×
     * hour adds [HOTSPOT_POINTS], so the lowest-risk option prefers roads that are not under
     * control right now. Empty [hotspots] / slot < 0 leave the score unchanged.
     */
    fun routeRiskPer100Km(
        geometry: List<LatLon>,
        lengthMeters: Double,
        radars: List<Radar>,
        alerts: List<SabreAlert>,
        corridorMeters: Double = 150.0,
        hotspots: List<HotspotCluster> = emptyList(),
        slot: Int = -1
    ): Double {
        val hits = routeHits(geometry, lengthMeters, radars, alerts, corridorMeters)
        val hotspotHits = routeHotspotHits(geometry, lengthMeters, hotspots, slot, corridorMeters)
        val points = hits.points + hotspotHits.size * HOTSPOT_POINTS
        if (points == 0) return 0.0
        return points * 10.0 / max(0.5, lengthMeters / 1000.0)
    }

    /**
     * Local control hotspots a route passes at the departure weekday × hour: clusters within
     * [corridorMeters] of a route sample that are frequent at [slot] (see [Hotspots]). Empty
     * when [slot] < 0, the hotspot list is empty, or the geometry / length is unusable.
     */
    fun routeHotspotHits(
        geometry: List<LatLon>,
        lengthMeters: Double,
        hotspots: List<HotspotCluster>,
        slot: Int,
        corridorMeters: Double = 250.0
    ): List<HotspotCluster> {
        if (slot < 0 || hotspots.isEmpty() || geometry.isEmpty()) return emptyList()
        if (!lengthMeters.isFinite() || lengthMeters <= 0.0) return emptyList()
        val corridor = if (corridorMeters > 0.0 && corridorMeters.isFinite()) corridorMeters else 0.0
        if (corridor <= 0.0) return emptyList()
        val grid = SampleGrid(sampleGeometry(geometry), corridor)
        return hotspots.filter { it.isFrequentAt(slot) && grid.within(it.latLon, corridor) }
    }

    /**
     * The radars and SABRE police alerts a route geometry actually passes: the same 200 m
     * samples / 150 m radar corridor / 250 m police corridor the risk score uses. Empty when the
     * geometry is empty or the length is not positive.
     */
    fun routeHits(
        geometry: List<LatLon>,
        lengthMeters: Double,
        radars: List<Radar>,
        alerts: List<SabreAlert>,
        corridorMeters: Double = 150.0
    ): RouteHits {
        if (geometry.isEmpty()) return RouteHits()
        if (!lengthMeters.isFinite() || lengthMeters <= 0.0) return RouteHits()

        val samples = sampleGeometry(geometry)
        val corridor = if (corridorMeters > 0.0 && corridorMeters.isFinite()) corridorMeters else 0.0
        // Spatial index of the samples: a long route has thousands of samples and France has
        // thousands of radars — checking every pair on the UI thread froze long-route planning.
        val radarGrid = if (corridor > 0.0) SampleGrid(samples, corridor) else null
        val policeGrid = SampleGrid(samples, ROUTE_POLICE_METERS)

        val radarIds = HashSet<String>()
        val radarHits = ArrayList<Radar>()
        if (radarGrid != null) {
            for (radar in radars) {
                if (radar.id in radarIds) continue
                if (!radar.lat.isFinite() || !radar.lon.isFinite()) continue
                if (radarGrid.within(radar.latLon, corridor)) {
                    radarIds.add(radar.id)
                    radarHits.add(radar)
                }
            }
        }

        val policeKeys = HashSet<String>()
        val policeHits = ArrayList<SabreAlert>()
        for (alert in alerts) {
            if (!isPolice(alert)) continue
            if (!alert.lat.isFinite() || !alert.lon.isFinite()) continue
            val key = alert.dedupeKey()
            if (key in policeKeys) continue
            if (policeGrid.within(alert.latLon, ROUTE_POLICE_METERS)) {
                policeKeys.add(key)
                policeHits.add(alert)
            }
        }
        return RouteHits(radarHits, policeHits)
    }

    /** True for alert categories that count as "police presence" for risk (POLICE only). */
    fun isPolice(alert: SabreAlert): Boolean = alert.category == AlertCategory.POLICE

    /** True for speed-camera alerts (AlertCategory.CAMERA). */
    fun isCamera(alert: SabreAlert): Boolean = alert.category == AlertCategory.CAMERA

    /** GREEN < 25, YELLOW < 50, ORANGE < 75, RED >= 75. */
    fun levelFor(score: Int): ProximityLevel = when {
        score < 25 -> ProximityLevel.GREEN
        score < 50 -> ProximityLevel.YELLOW
        score < 75 -> ProximityLevel.ORANGE
        else -> ProximityLevel.RED
    }

    /**
     * Uniform grid over the route samples (cell size = search radius). A point is "within [radius]"
     * when any sample in its own or one of the 8 neighbouring cells is within [radius]; cells are at
     * least as large as the radius so the 3×3 neighbourhood is complete.
     */
    private class SampleGrid(samples: List<LatLon>, cellMeters: Double) {
        private val cellSize = max(10.0, cellMeters)
        private val dLat = cellSize / 111_320.0

        // Use the smallest cos(lat) along the route (its highest latitude) so every longitude cell
        // is at least [cellSize] metres wide everywhere on the route — that keeps the 3×3
        // neighbourhood complete for the whole geometry.
        private val dLon = run {
            val minCos = samples.minOfOrNull { sample ->
                kotlin.math.cos(Math.toRadians(sample.lat.coerceIn(-85.0, 85.0)))
            } ?: 0.7
            dLat / max(0.2, minCos)
        }
        private val cells = HashMap<Long, ArrayList<LatLon>>()

        init {
            for (sample in samples) {
                val idxLat = kotlin.math.floor(sample.lat / dLat).toInt()
                val idxLon = kotlin.math.floor(sample.lon / dLon).toInt()
                cells.getOrPut(key(idxLat, idxLon)) { ArrayList(4) }.add(sample)
            }
        }

        fun within(point: LatLon, radius: Double): Boolean {
            val idxLat = kotlin.math.floor(point.lat / dLat).toInt()
            val idxLon = kotlin.math.floor(point.lon / dLon).toInt()
            for (a in -1..1) {
                for (b in -1..1) {
                    val bucket = cells[key(idxLat + a, idxLon + b)] ?: continue
                    for (sample in bucket) {
                        if (Geo.distanceMeters(point, sample) <= radius) return true
                    }
                }
            }
            return false
        }

        private fun key(latIdx: Int, lonIdx: Int): Long =
            (latIdx.toLong() shl 32) xor (lonIdx.toLong() and 0xFFFFFFFFL)
    }

    /** Samples the polyline every ~200 m, including the first and last vertices. */
    private fun sampleGeometry(geometry: List<LatLon>): List<LatLon> {
        val samples = ArrayList<LatLon>()
        samples.add(geometry.first())
        var accumulated = 0.0
        var nextSampleAt = ROUTE_SAMPLE_METERS
        for (i in 1 until geometry.size) {
            val from = geometry[i - 1]
            val to = geometry[i]
            val segment = Geo.distanceMeters(from, to)
            if (!segment.isFinite() || segment <= 0.0) continue
            while (nextSampleAt <= accumulated + segment) {
                val t = (nextSampleAt - accumulated) / segment
                samples.add(Geo.lerp(from, to, t))
                nextSampleAt += ROUTE_SAMPLE_METERS
            }
            accumulated += segment
        }
        val last = geometry.last()
        if (samples.last() != last) samples.add(last)
        return samples
    }
}
