package com.radarway.app.data

import com.radarway.app.core.FuelPrices
import com.radarway.app.core.FuelStation
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.nav.Http
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Keyless client for the official French fuel-price feed (data.economie.gouv.fr, dataset
 * prix-des-carburants-en-france-flux-instantane-v2, Opendatasoft Explore API v2.1).
 * [fetch] is injectable so unit tests never touch the network; parsing is pure ([FuelPrices.parseStations]).
 */
class FuelPriceClient(
    private val fetch: suspend (url: String) -> String = { url ->
        withContext(Dispatchers.IO) {
            Http.get(url, mapOf("User-Agent" to "RadarWay/0.21 (Android)"), timeoutMs = 10_000, readTimeoutMs = 15_000)
        }
    }
) {

    /**
     * Stations within [radiusKm] of ([lat], [lon]); empty on any failure; rethrows CancellationException.
     *
     * [lat]/[lon] must be finite and in range (-90..90, -180..180), otherwise the call returns an
     * empty list without fetching. [radiusKm] is coerced to 0.5..50 km (NaN → 10 km) and [limit]
     * to 1..100. The response is parsed with [FuelPrices.parseStations], so malformed records and
     * stations without a valid price are dropped and duplicate ids are kept once (first wins).
     */
    suspend fun nearby(lat: Double, lon: Double, radiusKm: Double = 10.0, limit: Int = 100): List<FuelStation> {
        if (!lat.isFinite() || !lon.isFinite()) return emptyList()
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return emptyList()
        val radius = if (radiusKm.isNaN()) DEFAULT_RADIUS_KM else radiusKm.coerceIn(MIN_NEARBY_RADIUS_KM, MAX_RADIUS_KM)
        val max = limit.coerceIn(1, MAX_LIMIT)
        val body = try {
            fetch(recordsUrl(lat, lon, radius, max))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return emptyList()
        }
        return FuelPrices.parseStations(body)
    }

    /**
     * Stations within [corridorMeters] of the route polyline: probes [nearby] at
     * points sampled along the route and merges by station id (first probe wins).
     * Sampling: step = max(stepMeters, length / maxSamples) (at most maxSamples probes, always
     * including the origin and the destination); probe radius = (corridorMeters + step / 2) / 1000
     * km clamped 1..50, limit 100. Probes run with at most 4 in flight (coroutineScope + async);
     * a failed probe counts as empty; empty geometry (< 2 points) → emptyList().
     *
     * [samplePoints] walks the polyline at that step and appends the destination; when the step
     * would need more than [maxSamples] points, exactly [maxSamples] points are spread uniformly
     * over the route instead (even gaps, origin and destination included) so no stretch of the
     * corridor is left unprobed, and the probe radius uses that actual spacing.
     */
    suspend fun alongRoute(
        geometry: List<LatLon>,
        corridorMeters: Double = 3_000.0,
        stepMeters: Double = 25_000.0,
        maxSamples: Int = 14
    ): List<FuelStation> {
        if (geometry.size < 2) return emptyList()
        val samples = samplePoints(geometry, stepMeters, maxSamples)
        if (samples.isEmpty()) return emptyList()
        val length = polylineLengthMeters(geometry)
        val corridor = if (corridorMeters.isFinite()) corridorMeters.coerceAtLeast(0.0) else 0.0
        val step = effectiveStep(length, stepMeters, maxSamples)
        val spacing = if (samples.size > 1) length / (samples.size - 1) else 0.0
        val probeStep = max(step, spacing)
        val radiusKm = ((corridor + probeStep / 2.0) / 1000.0).coerceIn(MIN_RADIUS_KM, MAX_RADIUS_KM)
        val merged = LinkedHashMap<String, FuelStation>()
        coroutineScope {
            val permits = Semaphore(MAX_PARALLEL_PROBES)
            val probes = samples.map { point ->
                async {
                    permits.withPermit {
                        try {
                            nearby(point.lat, point.lon, radiusKm = radiusKm, limit = MAX_LIMIT)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            emptyList()
                        }
                    }
                }
            }.awaitAll()
            for (probe in probes) {
                for (station in probe) merged.putIfAbsent(station.id, station)
            }
        }
        return merged.values.toList()
    }

    /** URL of one probe (records within [radiusKm] of the point, only the fields used). */
    internal fun recordsUrl(lat: Double, lon: Double, radiusKm: Double, limit: Int): String {
        val latText = String.format(Locale.ROOT, "%.6f", lat)
        val lonText = String.format(Locale.ROOT, "%.6f", lon)
        val where = "within_distance(geom, geom'POINT($lonText $latText)', ${formatKm(radiusKm)}km)"
        return BASE_URL +
            "?where=" + encode(where) +
            "&select=" + encode(SELECT_FIELDS) +
            "&limit=" + limit
    }

    companion object {
        /** Opendatasoft Explore API v2.1 records endpoint of the official fuel-price dataset. */
        internal const val BASE_URL =
            "https://data.economie.gouv.fr/api/explore/v2.1/catalog/datasets/" +
                "prix-des-carburants-en-france-flux-instantane-v2/records"

        /** Fields requested from each record: identity, coordinates, address and the six prices. */
        internal const val SELECT_FIELDS =
            "id,geom,latitude,longitude,adresse,ville,cp," +
                "gazole_prix,sp95_prix,sp98_prix,e10_prix,e85_prix,gplc_prix"

        private const val DEFAULT_RADIUS_KM = 10.0
        private const val MIN_NEARBY_RADIUS_KM = 0.5
        private const val MIN_RADIUS_KM = 1.0
        private const val MAX_RADIUS_KM = 50.0
        private const val MAX_LIMIT = 100
        private const val MAX_PARALLEL_PROBES = 4

        /** A walk sample closer than this to the destination is dropped (the destination is always the last probe). */
        private const val WALK_END_EPSILON_M = 1.0

        /** Earth radius used by [Geo.distanceMeters]; 1° of latitude is 111 194.9 m. */
        private const val EARTH_RADIUS_M = 6_371_008.8
        private val METERS_PER_DEG_LAT: Double = EARTH_RADIUS_M * Math.PI / 180.0

        /**
         * Pure probe sampling along a polyline: the origin is the first point and the destination
         * the last; intermediate points are linearly interpolated between vertices at a distance
         * measured along [geometry] (see [polylineLengthMeters]).
         *
         * The effective step is `max(stepMeters, length / maxSamples)`. The polyline is walked at
         * that step and the destination is appended at the end. When that walk would need more
         * than [maxSamples] points, exactly [maxSamples] points are spread uniformly over the
         * route (maxSamples - 1 even gaps) instead, so origin and destination are still included.
         * Never returns more than [maxSamples] points.
         *
         * Fewer than 2 geometry points, [maxSamples] <= 0 → empty list; [maxSamples] == 1 →
         * the origin only; a zero-length polyline → its single origin point.
         */
        internal fun samplePoints(geometry: List<LatLon>, stepMeters: Double, maxSamples: Int): List<LatLon> {
            if (geometry.size < 2 || maxSamples <= 0) return emptyList()
            val origin = geometry.first()
            if (maxSamples == 1) return listOf(origin)
            val cumulative = cumulativeMeters(geometry)
            val length = cumulative[cumulative.size - 1]
            if (!(length > 0.0) || !length.isFinite()) return listOf(origin)
            val step = effectiveStep(length, stepMeters, maxSamples)
            val out = ArrayList<LatLon>(minOf(maxSamples, 32))
            val gaps = ceil(length / step)
            if (gaps > (maxSamples - 1)) {
                val intervals = maxSamples - 1
                for (i in 0 until intervals) {
                    out += pointAt(geometry, cumulative, length, length * i / intervals)
                }
                out += geometry.last()
            } else {
                var walked = 0.0
                // A point closer than [WALK_END_EPSILON_M] to the destination is skipped: the
                // destination is appended anyway, and a floating-point length just above a multiple
                // of the step must not produce a duplicate probe on top of it.
                while (walked < length - WALK_END_EPSILON_M && out.size < maxSamples - 1) {
                    out += pointAt(geometry, cumulative, length, walked)
                    walked += step
                }
                out += geometry.last()
            }
            return out
        }

        /** Length of the [geometry] polyline in metres ([Geo.distanceMeters] per segment); 0 for fewer than 2 points. */
        internal fun polylineLengthMeters(geometry: List<LatLon>): Double {
            if (geometry.size < 2) return 0.0
            val cumulative = cumulativeMeters(geometry)
            return cumulative[cumulative.size - 1]
        }

        /** `max(stepMeters, length / maxSamples)` with non-finite or non-positive inputs treated as 0. */
        private fun effectiveStep(length: Double, stepMeters: Double, maxSamples: Int): Double {
            val raw = if (stepMeters.isFinite() && stepMeters > 0.0) stepMeters else 0.0
            val cap = if (maxSamples > 0 && length.isFinite() && length > 0.0) length / maxSamples else 0.0
            return max(raw, cap)
        }

        /** Distance from the origin at each vertex of [geometry]; the last entry is the polyline length. */
        private fun cumulativeMeters(geometry: List<LatLon>): DoubleArray {
            val cumulative = DoubleArray(geometry.size)
            for (i in 1 until geometry.size) {
                cumulative[i] = cumulative[i - 1] + Geo.distanceMeters(geometry[i - 1], geometry[i])
            }
            return cumulative
        }

        /** Point at [distance] metres from the origin along [geometry], lerped inside its segment. */
        private fun pointAt(geometry: List<LatLon>, cumulative: DoubleArray, total: Double, distance: Double): LatLon {
            if (distance <= 0.0) return geometry.first()
            if (distance >= total) return geometry.last()
            for (i in 0 until geometry.size - 1) {
                val start = cumulative[i]
                val end = cumulative[i + 1]
                if (distance <= end) {
                    val segment = end - start
                    val t = if (segment > 0.0) ((distance - start) / segment).coerceIn(0.0, 1.0) else 0.0
                    return Geo.lerp(geometry[i], geometry[i + 1], t)
                }
            }
            return geometry.last()
        }

        /** Percent-encodes [value] for a query string, spaces as `%20` (not `+`). */
        private fun encode(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        /** Compact kilometre count for the `within_distance` clause: `10`, `15.5`, `0.5` (3 decimals max). */
        private fun formatKm(km: Double): String {
            if (!km.isFinite()) return "0"
            if (km == Math.floor(km)) return km.toLong().toString()
            return String.format(Locale.ROOT, "%.3f", km).trimEnd('0').trimEnd('.')
        }
    }
}
