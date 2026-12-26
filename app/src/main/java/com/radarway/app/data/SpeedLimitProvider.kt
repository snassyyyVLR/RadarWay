package com.radarway.app.data

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.RoadLine
import com.radarway.app.core.SnapMath
import com.radarway.app.core.VehicleProfile
import com.radarway.app.core.VehicleSpeedLimits
import com.radarway.app.core.VehicleType
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import java.net.URLEncoder
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * One speed limit resolved around a position.
 *
 * @property limitKmh legal maximum speed in km/h.
 * @property source data origin: `"OpenStreetMap"` for an explicit `maxspeed` tag,
 * `"OpenStreetMap (default)"` for a French implicit default of the road class.
 * @property roadName OSM `name` tag of the matched way, e.g. `"D 222"`, or null when absent.
 * @property roadClass OSM `highway` tag of the matched way, e.g. `"secondary"`.
 * @property roadRef OSM `ref` tag of the matched way, or null when absent.
 * @property fetchedAtMs epoch milliseconds when the way data was retrieved on the network
 * (preserved from the cache entry on cached hits, 0 until stamped).
 */
data class SpeedLimit(
    val limitKmh: Int,
    val source: String,
    val roadName: String?,
    val roadClass: String?,
    val roadRef: String? = null,
    val fetchedAtMs: Long = 0L
)

/**
 * Resolves the speed limit at a point from parsed [RoadWay]s by distance to each way's polyline
 * (never by way centre): the closest drivable way within [MATCH_RADIUS_M] wins; near-ties within
 * [TIE_WINDOW_M] prefer an explicit `maxspeed` tag, then the higher road-class priority, then the
 * closer way.
 */
object WaySpeedResolver {
    /** A way is a candidate when its polyline passes within this many metres of the point. */
    const val MATCH_RADIUS_M = 35.0

    /** Ways whose polyline distances differ by at most this are a near-tie. */
    const val TIE_WINDOW_M = 3.0

    const val SOURCE_EXPLICIT = "OpenStreetMap"
    const val SOURCE_DEFAULT = "OpenStreetMap (default)"
    /** Limit read from a vehicle-class tag (`maxspeed:hgv` / `maxspeed:bus`). */
    const val SOURCE_VEHICLE_TAG = "OpenStreetMap (vehicle)"
    /** Limit capped by the vehicle's own statutory ceiling (truck / bus). */
    const val SOURCE_VEHICLE_CAP = "Code de la route (vehicle class)"

    /** Road-class priority used to break near-ties (same order as the legacy centre lookup). */
    fun classPriority(highway: String): Int? = when (highway.trim().lowercase()) {
        "motorway" -> 10
        "trunk" -> 9
        "primary" -> 8
        "secondary" -> 7
        "tertiary" -> 6
        "unclassified" -> 5
        "residential" -> 4
        "living_street" -> 3
        "service" -> 2
        "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link" -> 4
        else -> null
    }

    /**
     * Speed limit of the way whose polyline is closest to [point], or null when none matches.
     *
     * @param builtUp true when [point] lies in a built-up area (see
     *   [RoadGeometry.BuiltUpInfo]): an untagged primary/secondary/tertiary/unclassified road is
     *   then 50 km/h instead of the 80 km/h rural default. Explicit `maxspeed` tags always win.
     * @param vehicle the selected vehicle profile: a truck reads `maxspeed:hgv` (a bus
     *   `maxspeed:bus`) when the way carries one and is additionally capped by its class limit
     *   ([VehicleSpeedLimits.capKmh]). Car and van resolve exactly as before.
     */
    fun resolve(
        ways: List<RoadWay>,
        point: LatLon,
        fetchedAtMs: Long = 0L,
        builtUp: Boolean = false,
        vehicle: VehicleProfile = VehicleProfile()
    ): SpeedLimit? {
        if (!point.lat.isFinite() || !point.lon.isFinite()) return null
        var bestWay: RoadWay? = null
        var bestDistance = Double.POSITIVE_INFINITY
        var bestExplicit = false
        var bestPriority = Int.MIN_VALUE

        for (way in ways) {
            if (!SnapMath.isDrivable(way.highway)) continue
            val snap = SnapMath.nearestPointOnPolyline(point, way.points, MATCH_RADIUS_M) ?: continue
            val distance = snap.distanceMeters
            val explicit = way.explicit || vehicleLimitTag(way, vehicle.type) != null
            val priority = classPriority(way.highway) ?: Int.MIN_VALUE
            val better = if (bestWay == null) {
                true
            } else {
                when {
                    distance < bestDistance - TIE_WINDOW_M -> true
                    distance > bestDistance + TIE_WINDOW_M -> false
                    explicit != bestExplicit -> explicit
                    priority != bestPriority -> priority > bestPriority
                    else -> distance < bestDistance
                }
            }
            if (better) {
                bestWay = way
                bestDistance = distance
                bestExplicit = explicit
                bestPriority = priority
            }
        }

        val way = bestWay ?: return null
        val posted = if (way.explicit) {
            way.wayLimitKmh
        } else {
            RoadGeometry.implicitLimitKmh(way.highway, builtUp) ?: way.wayLimitKmh
        }
        val vehicleTag = vehicleLimitTag(way, vehicle.type)
        val base = vehicleTag ?: posted
        val baseSource = when {
            vehicleTag != null -> SOURCE_VEHICLE_TAG
            way.explicit -> SOURCE_EXPLICIT
            else -> SOURCE_DEFAULT
        }
        val cap = VehicleSpeedLimits.capKmh(vehicle, way.highway, builtUp)
        val capped = cap != null && base > cap
        return SpeedLimit(
            limitKmh = if (capped) cap!! else base,
            source = if (capped) SOURCE_VEHICLE_CAP else baseSource,
            roadName = way.name,
            roadClass = way.highway,
            roadRef = way.ref,
            fetchedAtMs = fetchedAtMs
        )
    }

    /** `maxspeed:hgv` / `maxspeed:bus` of [way] for [type]; null for car, van and untagged ways. */
    private fun vehicleLimitTag(way: RoadWay, type: VehicleType): Int? = when (type) {
        VehicleType.TRUCK -> way.maxspeedHgv
        VehicleType.BUS -> way.maxspeedBus
        VehicleType.CAR, VehicleType.VAN -> null
    }
}

/** Pure Overpass query builder and response parser for OpenStreetMap speed limits. */
object OverpassSpeedLimit {
    const val ENDPOINT = "https://overpass-api.de/api/interpreter"

    /** Extra public Overpass instances tried after [ENDPOINT] fails, before the OSM API fallback. */
    val MIRROR_ENDPOINTS: List<String> = listOf(
        "https://overpass.kumi.systems/api/interpreter",
        "https://overpass.private.coffee/api/interpreter"
    )

    /** All Overpass endpoints in try order: primary first, then mirrors. */
    val ALL_ENDPOINTS: List<String> = listOf(ENDPOINT) + MIRROR_ENDPOINTS

    private const val HIGHWAY_REGEX =
        "^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|" +
            "motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"

    /**
     * One query for the drivable ways around the point PLUS the built-up evidence (landuse
     * polygons + `place` nodes, searched a bit wider since nodes are cheap) used to pick the
     * 50 km/h village default for untagged roads:
     * `[out:json][timeout:8];(way(around:R,lat,lon)["highway"~"…"];way(around:R,…)["landuse"~"…"];node(around:600,…)["place"~"…"];);out tags center geom;`
     */
    fun buildQuery(lat: Double, lon: Double, radiusM: Int = 45): String {
        val latText = String.format(Locale.US, "%.6f", lat)
        val lonText = String.format(Locale.US, "%.6f", lon)
        return "[out:json][timeout:8];(" +
            "way(around:$radiusM,$latText,$lonText)[\"highway\"~\"$HIGHWAY_REGEX\"];" +
            "way(around:$radiusM,$latText,$lonText)[\"landuse\"~\"$BUILT_UP_LANDUSE_REGEX\"];" +
            "node(around:$PLACE_NODE_RADIUS_M,$latText,$lonText)[\"place\"~\"$PLACE_REGEX\"];" +
            ");out tags center geom;"
    }

    /** Built-up landuse classes (see [RoadGeometry.BuiltUpInfo]); searched within [radiusM]. */
    private const val BUILT_UP_LANDUSE_REGEX =
        "^(residential|commercial|retail|industrial|construction|village_green|allotments|farmyard)$"

    /** `place` node classes marking a built-up area; searched within [PLACE_NODE_RADIUS_M]. */
    private const val PLACE_REGEX = "^(city|town|village|hamlet|suburb|quarter|neighbourhood|borough|isolated_dwelling)$"

    /** Place nodes are tiny: look for them wider than the roads (a village centre can be 400 m away). */
    private const val PLACE_NODE_RADIUS_M = 600

    /** [ENDPOINT] plus the URL-encoded [buildQuery] in the `data` parameter. */
    fun buildUrl(lat: Double, lon: Double, radiusM: Int = 45): String =
        buildUrl(ENDPOINT, lat, lon, radiusM)

    /** [endpoint] (primary or mirror) plus the URL-encoded [buildQuery] in the `data` parameter. */
    fun buildUrl(endpoint: String, lat: Double, lon: Double, radiusM: Int = 45): String {
        val query = buildQuery(lat, lon, radiusM)
        return endpoint + "?data=" + URLEncoder.encode(query, "UTF-8")
    }

    /**
     * Parses an OSM `maxspeed` value to km/h, or null when it carries no usable limit.
     *
     * Supports plain numbers, `km/h` / `kph` suffixes, `mph` values, `walk`, country implicit
     * codes (`FR:urban`, `FR:rural`, `FR:motorway`, `FR:zone30`, ...), and ranges (`50;70`,
     * `30-50`) where the first number wins. Values outside 10..150 km/h yield null.
     */
    fun parseMaxspeed(raw: String?): Int? {
        val text = raw?.trim()?.lowercase().orEmpty()
        if (text.isEmpty()) return null

        // Implicit country / zone codes, e.g. "FR:urban", "FR:zone30", ":living_street".
        if (text.contains(':')) {
            return when (text.substringAfterLast(':').trim()) {
                "urban" -> 50
                "rural" -> 80
                "motorway" -> 130
                "trunk" -> 110
                "zone30" -> 30
                "living_street" -> 20
                "walk" -> 20
                else -> null
            }
        }

        when (text) {
            "walk" -> return 20
            "none", "signals", "variable" -> return null
        }

        if (text.contains("mph")) {
            val mph = firstNumber(text) ?: return null
            val kmh = Math.round(mph * 1.609).toInt()
            return if (kmh in 10..150) kmh else null
        }

        var numeric = text
        for (unit in listOf("km/h", "kph", "kmh")) {
            if (numeric.endsWith(unit)) {
                numeric = numeric.removeSuffix(unit).trim()
                break
            }
        }
        val value = firstNumber(numeric) ?: return null
        val kmh = Math.round(value).toInt()
        return if (kmh in 10..150) kmh else null
    }

    /**
     * Resolves the speed limit at [at] from an Overpass JSON response: each way is parsed with
     * its polyline geometry ([RoadGeometry.parseOverpassWays]) and matched by distance to that
     * polyline via [WaySpeedResolver]. Ways without geometry are ignored. `fetchedAtMs` is 0.
     * Returns null when the payload is unparseable or no drivable way passes within
     * [WaySpeedResolver.MATCH_RADIUS_M].
     */
    fun parseResponse(json: String, at: LatLon, vehicle: VehicleProfile = VehicleProfile()): SpeedLimit? =
        WaySpeedResolver.resolve(RoadGeometry.parseOverpassWays(json), at, 0L, vehicle = vehicle)

    private val NUMBER_REGEX = Regex("""(\d+(?:\.\d+)?)""")

    private fun firstNumber(text: String): Double? =
        NUMBER_REGEX.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
}

/**
 * Fallback source: the OpenStreetMap main API `map` call for a small bounding box around the
 * driver. Slower per byte than Overpass but reliable when the Overpass instances are overloaded
 * (the public ones answer 502/timeout surprisingly often). Its XML is parsed into the same
 * [RoadWay] model as Overpass responses ([RoadGeometry.parseOsmMapWays]).
 */
object OsmMapSpeedLimit {
    const val ENDPOINT = "https://api.openstreetmap.org/api/0.6/map"

    /** Half-size of the queried box in degrees of latitude (~78 m); longitude is cos-scaled. */
    const val HALF_BOX_DEG = 0.0007

    fun buildUrl(lat: Double, lon: Double, halfBoxDeg: Double = HALF_BOX_DEG): String {
        val dLat = halfBoxDeg.coerceIn(0.0002, 0.01)
        val dLon = dLat / max(0.2, cos(Math.toRadians(lat)))
        val left = lon - dLon
        val right = lon + dLon
        val bottom = lat - dLat
        val top = lat + dLat
        return ENDPOINT + "?bbox=" + String.format(Locale.ROOT, "%.6f,%.6f,%.6f,%.6f", left, bottom, right, top)
    }

    private val NODE_TAG = Regex("<node\\b([^>]*)>")
    private val WAY_BLOCK = Regex("<way\\b([^>]*)>(.*?)</way>", RegexOption.DOT_MATCHES_ALL)
    private val ID_ATTR = Regex("\\bid=\"(\\d+)\"")
    private val REF_ATTR = Regex("<nd\\b[^>]*\\bref=\"(\\d+)\"")
    private val TAG_ATTR = Regex("<tag\\b[^>]*\\bk=\"([^\"]*)\"[^>]*\\bv=\"([^\"]*)\"")
    private val LAT_ATTR = Regex("\\blat=\"([-0-9.eE+]+)\"")
    private val LON_ATTR = Regex("\\blon=\"([-0-9.eE+]+)\"")

    /**
     * Converts an OSM API 0.6 `map` XML document into `{"elements":[{type,id,center,tags}]}` (the
     * legacy Overpass `out tags center` shape). Kept for compatibility; speed resolution now uses
     * way geometry via [parseResponse]. Returns null when [xml] does not look like an OSM document.
     */
    fun toOverpassJson(xml: String): String? {
        if (!xml.contains("<osm")) return null
        val nodes = HashMap<String, DoubleArray>()
        for (match in NODE_TAG.findAll(xml)) {
            val attrs = match.groupValues[1]
            val id = ID_ATTR.find(attrs)?.groupValues?.get(1) ?: continue
            val lat = LAT_ATTR.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val lon = LON_ATTR.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            nodes[id] = doubleArrayOf(lat, lon)
        }
        val elements = JSONArray()
        for (match in WAY_BLOCK.findAll(xml)) {
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            val tags = JSONObject()
            for (tag in TAG_ATTR.findAll(body)) {
                val key = tag.groupValues[1]
                val value = tag.groupValues[2]
                if (key.isNotEmpty()) tags.put(key, value)
            }
            if (!tags.has("highway")) continue
            var sumLat = 0.0
            var sumLon = 0.0
            var count = 0
            for (ref in REF_ATTR.findAll(body)) {
                val node = nodes[ref.groupValues[1]] ?: continue
                sumLat += node[0]
                sumLon += node[1]
                count++
            }
            val element = JSONObject().put("type", "way").put("tags", tags)
            ID_ATTR.find(attrs)?.groupValues?.get(1)?.let { element.put("id", it) }
            if (count > 0) {
                element.put("center", JSONObject().put("lat", sumLat / count).put("lon", sumLon / count))
            }
            elements.put(element)
        }
        return JSONObject().put("elements", elements).toString()
    }

    /** Speed limit resolved around [at] from an OSM API `map` XML response, or null. */
    fun parseResponse(xml: String, at: LatLon, vehicle: VehicleProfile = VehicleProfile()): SpeedLimit? =
        WaySpeedResolver.resolve(RoadGeometry.parseOsmMapWays(xml), at, 0L, vehicle = vehicle)
}

/**
 * Position-cached lookup of OpenStreetMap speed limits.
 *
 * Sources are tried in order: the Overpass primary endpoint, its mirrors ([OverpassSpeedLimit.ALL_ENDPOINTS]),
 * then the main OSM API `map` call for a box covering the cell's fresh window (see [OsmMapSpeedLimit]).
 * Each source is just a URL passed to [fetch]; a failure falls through to the next.
 *
 * Responses are parsed into [RoadWay]s (geometry + speed) and cached per ~[cellMeters] cell in an
 * LRU-bounded map. A cache entry is reused without network while it is younger than [ttlMs] AND
 * the requested point lies within 0.75 × [cellMeters] of the entry's fetch point; the way's speed
 * is then resolved at the current point by polyline distance, so the limit follows the driver
 * along the cached roads. A *failed* fetch is never cached. [lookup] and [prefetch] never throw.
 */
class SpeedLimitProvider(
    private val fetch: suspend (url: String) -> String = { url ->
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.radarway.app.nav.Http.get(url, mapOf("User-Agent" to "RadarWay/0.1 (Android prototype)"))
        }
    },
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val cellMeters: Double = 200.0,
    private val ttlMs: Long = 180_000L
) {
    private data class CellKey(val lat: Long, val lon: Long)

    private data class CellEntry(
        val fetchPoint: LatLon,
        val ways: List<RoadWay>,
        val roads: List<RoadLine>,
        val builtUp: RoadGeometry.BuiltUpInfo,
        val fetchedAtMs: Long
    )

    private data class FetchResult(
        val answered: Boolean,
        val ways: List<RoadWay>,
        val builtUp: RoadGeometry.BuiltUpInfo = RoadGeometry.BuiltUpInfo()
    )

    private val cache = object : LinkedHashMap<CellKey, CellEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CellKey, CellEntry>?): Boolean =
            size > MAX_CACHED_CELLS
    }

    private var lastGood: SpeedLimit? = null

    /** Last successfully retrieved limit (any position), or null. */
    val lastKnown: SpeedLimit? get() = lastGood

    /**
     * Drivable road polylines of the cell used by the latest [lookup], used to snap the cursor to
     * the road while driving and to filter alerts. Empty until the first successful lookup.
     */
    var roads: List<RoadLine> = emptyList()
        private set

    private val effectiveCellMeters: Double
        get() = if (cellMeters > 0.0 && cellMeters.isFinite()) cellMeters else 200.0

    /** A cached entry serves points within 0.75 × cell size of its fetch point. */
    private val freshRadiusMeters: Double
        get() = FRESH_RADIUS_FACTOR * effectiveCellMeters

    /**
     * Radius queried around the fetch point so the fetched ways cover the whole fresh window
     * (fresh radius + match radius): 185 m for the default 200 m cell.
     */
    private val fetchRadiusMeters: Int
        get() = ceil(freshRadiusMeters + WaySpeedResolver.MATCH_RADIUS_M).toInt()

    /**
     * Resolves the speed limit at [point]. Uses the cached cell (no network) when its entry is
     * fresher than [ttlMs] and [point] is within 0.75 × [cellMeters] of the entry's fetch point;
     * otherwise fetches the missing cell, caches the parsed ways, updates [roads] and resolves.
     * [lastKnown] is updated from every resolved limit. Never throws (except cancellation).
     *
     * [vehicle] is applied at resolution time (the cached cell keeps every way's plain and
     * vehicle-class tags), so changing the vehicle in Settings takes effect on the next call.
     */
    suspend fun lookup(point: LatLon, vehicle: VehicleProfile = VehicleProfile()): SpeedLimit? {
        if (!point.lat.isFinite() || !point.lon.isFinite()) return null
        val now = nowMs()
        val cached = freshEntry(point, now)
        if (cached != null) {
            roads = cached.roads
            val limit = WaySpeedResolver.resolve(
                cached.ways, point, cached.fetchedAtMs, cached.builtUp.isBuiltUp(point), vehicle
            )
            if (limit != null) lastGood = limit
            return limit
        }

        val result = fetchCell(point)
        if (!result.answered) return null

        val entry = CellEntry(
            fetchPoint = point,
            ways = result.ways,
            roads = result.ways.map { it.toRoadLine() },
            builtUp = result.builtUp,
            fetchedAtMs = now
        )
        putEntry(cellKey(point), entry)
        roads = entry.roads
        val limit = WaySpeedResolver.resolve(
            result.ways, point, now, result.builtUp.isBuiltUp(point), vehicle
        )
        if (limit != null) lastGood = limit
        return limit
    }

    /**
     * Warms the cache for upcoming [points] so a following [lookup] is instant: points whose cell
     * is already cached and fresh (same rule as [lookup]) are skipped, the missing cells are
     * fetched sequentially, and at most [MAX_PREFETCH_CELLS] cells are attempted per call (one
     * fetch sequence per cell; failed attempts count toward the budget and are not cached).
     *
     * [prefetch] does **not** change [lastKnown] or [roads]: those keep describing the driver's
     * current position until the next [lookup]. Never throws (except cancellation).
     *
     * @return number of cells successfully fetched and cached.
     */
    suspend fun prefetch(points: List<LatLon>): Int {
        var cachedCount = 0
        var attempted = 0
        val seen = HashSet<CellKey>()
        for (point in points) {
            if (attempted >= MAX_PREFETCH_CELLS) break
            if (!point.lat.isFinite() || !point.lon.isFinite()) continue
            val key = cellKey(point)
            if (!seen.add(key)) continue
            val now = nowMs()
            if (freshEntry(point, now) != null) continue
            attempted++
            val result = try {
                fetchCell(point)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FetchResult(false, emptyList())
            }
            if (!result.answered) continue
            putEntry(
                key,
                CellEntry(
                    fetchPoint = point,
                    ways = result.ways,
                    roads = result.ways.map { it.toRoadLine() },
                    builtUp = result.builtUp,
                    fetchedAtMs = now
                )
            )
            cachedCount++
        }
        return cachedCount
    }

    /** Drops the cached cells so the next [lookup] fetches again; [lastKnown] and [roads] are kept. */
    fun invalidate() {
        synchronized(cache) { cache.clear() }
    }

    private fun freshEntry(point: LatLon, now: Long): CellEntry? {
        val key = cellKey(point)
        val entry = synchronized(cache) { cache[key] } ?: return null
        if (now - entry.fetchedAtMs >= ttlMs) return null
        if (Geo.distanceMeters(point, entry.fetchPoint) > freshRadiusMeters) return null
        return entry
    }

    private fun putEntry(key: CellKey, entry: CellEntry) {
        synchronized(cache) { cache[key] = entry }
    }

    /** Tries every Overpass endpoint (primary then mirrors), then the OSM API `map` fallback. */
    private suspend fun fetchCell(point: LatLon): FetchResult {
        val radiusM = fetchRadiusMeters

        // 1. Overpass (light JSON with way geometry) — fast when healthy, often overloaded.
        for (endpoint in OverpassSpeedLimit.ALL_ENDPOINTS) {
            try {
                val json = fetch(OverpassSpeedLimit.buildUrl(endpoint, point.lat, point.lon, radiusM))
                if (json.contains("\"elements\"")) {
                    return FetchResult(
                        answered = true,
                        ways = RoadGeometry.parseOverpassWays(json),
                        builtUp = RoadGeometry.parseOverpassBuiltUp(json)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Try the next source.
            }
        }

        // 2. Main OSM API `map` call for the same coverage box (XML with node coordinates).
        try {
            val halfBoxDeg = radiusM / 111_320.0
            val xml = fetch(OsmMapSpeedLimit.buildUrl(point.lat, point.lon, halfBoxDeg))
            if (xml.contains("<osm")) {
                return FetchResult(
                    answered = true,
                    ways = RoadGeometry.parseOsmMapWays(xml),
                    builtUp = RoadGeometry.parseOsmMapBuiltUp(xml)
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Total failure: reported as unanswered, never cached.
        }

        return FetchResult(false, emptyList())
    }

    private fun cellKey(point: LatLon): CellKey {
        val meters = effectiveCellMeters
        val dLat = meters / 111_320.0
        val dLon = dLat / max(0.2, cos(Math.toRadians(point.lat)))
        return CellKey(
            Math.round(point.lat / dLat),
            Math.round(point.lon / dLon)
        )
    }

    companion object {
        /** Maximum cached cells kept in the LRU map. */
        const val MAX_CACHED_CELLS = 64

        /** Maximum cells prefetched (network fetch sequences) in one [prefetch] call. */
        const val MAX_PREFETCH_CELLS = 6

        /** A cached entry serves points within this fraction of [cellMeters] of its fetch point. */
        const val FRESH_RADIUS_FACTOR = 0.75
    }
}
