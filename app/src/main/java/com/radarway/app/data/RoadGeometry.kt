package com.radarway.app.data

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.RoadLine
import com.radarway.app.core.SnapMath
import org.json.JSONObject

/**
 * One drivable OSM way with both its geometry and its legal speed limit.
 *
 * @property id OSM way id.
 * @property highway normalised OSM `highway` class (lowercase), e.g. `"secondary"`.
 * @property name OSM `name` tag, or null when absent/blank.
 * @property ref OSM `ref` tag, or null when absent/blank.
 * @property maxspeed explicit limit parsed from `maxspeed` / `maxspeed:forward` /
 * `maxspeed:backward`, or null when the way carries no usable maxspeed tag.
 * @property wayLimitKmh effective limit: [maxspeed] when present, otherwise the French implicit
 * default for [highway] (see [RoadGeometry.IMPLICIT_LIMITS_KMH]).
 * @property explicit true when [wayLimitKmh] comes from a `maxspeed*` tag, false when implicit.
 * @property maxspeedHgv explicit limit for heavy goods vehicles (`maxspeed:hgv` and its
 * `:forward` / `:backward` variants), or null when the way carries none.
 * @property maxspeedBus explicit limit for buses (`maxspeed:bus` and its direction variants), or
 * null when the way carries none.
 * @property points polyline geometry in travel order (always at least 2 points).
 */
data class RoadWay(
    val id: String,
    val highway: String,
    val name: String?,
    val ref: String?,
    val maxspeed: Int?,
    val wayLimitKmh: Int,
    val explicit: Boolean,
    val points: List<LatLon>,
    val maxspeedHgv: Int? = null,
    val maxspeedBus: Int? = null
) {
    /** Projects to the geometry-only model used for cursor snapping and alert relevance. */
    fun toRoadLine(): RoadLine = RoadLine(id = id, highway = highway, name = name, points = points)
}

/**
 * Extracts drivable road ways (polyline + speed info) from the two OpenStreetMap responses the
 * speed-limit lookup already downloads, so snapping the cursor to the road costs no extra request:
 *  - Overpass JSON (`out tags center geom;`): `elements[].geometry[] = {lat, lon}`;
 *  - OSM API 0.6 `map` XML: `<node>` coordinates + `<way><nd ref=…>` lists.
 *
 * Ways whose class has neither an explicit `maxspeed*` tag nor a French implicit default are
 * skipped. Pure parsing, unit-testable.
 */
object RoadGeometry {

    /**
     * French implicit speed limits (km/h) applied when a drivable way has no usable `maxspeed`
     * tag: motorway 130, trunk 110, motorway_link 110, trunk_link 90, primary 80, secondary 80,
     * tertiary 80, unclassified 80, residential 50, living_street 20, service 30.
     * Other drivable classes (`*_link` except motorway/trunk) have no implicit default and are
     * only kept when they carry an explicit maxspeed tag.
     */
    val IMPLICIT_LIMITS_KMH: Map<String, Int> = mapOf(
        "motorway" to 130,
        "trunk" to 110,
        "motorway_link" to 110,
        "trunk_link" to 90,
        "primary" to 80,
        "secondary" to 80,
        "tertiary" to 80,
        "unclassified" to 80,
        "residential" to 50,
        "living_street" to 20,
        "service" to 30
    )

    private val MAXSPEED_TAGS = listOf("maxspeed", "maxspeed:forward", "maxspeed:backward")

    private val WAY_BLOCK = Regex("<way\\b([^>]*)>(.*?)</way>", RegexOption.DOT_MATCHES_ALL)
    private val NODE_TAG = Regex("<node\\b([^>]*)>")
    private val ID_ATTR = Regex("\\bid=\"([^\"]+)\"")
    private val REF_ATTR = Regex("<nd\\b[^>]*\\bref=\"([^\"]+)\"")
    private val TAG_ATTR = Regex("<tag\\b[^>]*\\bk=\"([^\"]*)\"[^>]*\\bv=\"([^\"]*)\"")
    private val LAT_ATTR = Regex("\\blat=\"([-0-9.eE+]+)\"")
    private val LON_ATTR = Regex("\\blon=\"([-0-9.eE+]+)\"")

    /**
     * French implicit limit for [highway], or null when the class has none.
     *
     * Inside a built-up area (agglomération, [builtUp] = true) the default is 50 km/h instead of
     * 80 on the roads whose limit is set by the urban/rural location: primary, secondary,
     * tertiary and unclassified. Motorways, trunk roads, residential streets and the rest keep
     * their class default.
     */
    fun implicitLimitKmh(highway: String?, builtUp: Boolean = false): Int? {
        val cls = highway?.trim()?.lowercase() ?: return null
        if (builtUp && cls in BUILT_UP_SENSITIVE_CLASSES) return IMPLICIT_BUILT_UP_KMH
        return IMPLICIT_LIMITS_KMH[cls]
    }

    /** Implicit limit inside a French built-up area (agglomération) for location-dependent classes. */
    const val IMPLICIT_BUILT_UP_KMH: Int = 50

    private val BUILT_UP_SENSITIVE_CLASSES = setOf("primary", "secondary", "tertiary", "unclassified")

    /**
     * Built-up-area evidence fetched alongside the roads: OSM `landuse` polygons (residential,
     * commercial…) and `place` nodes (village, town…). Used to pick the 50 km/h built-up default
     * for untagged roads instead of the 80 km/h rural one: an untagged `unclassified` street in a
     * village is 50, not 80.
     */
    data class BuiltUpInfo(
        val areas: List<List<LatLon>> = emptyList(),
        val places: List<PlaceMarker> = emptyList()
    ) {
        val isEmpty: Boolean get() = areas.isEmpty() && places.isEmpty()

        /** True when [point] lies inside a built-up landuse polygon or near a place node. */
        fun isBuiltUp(point: LatLon): Boolean {
            if (!point.lat.isFinite() || !point.lon.isFinite()) return false
            for (area in areas) {
                if (containsPoint(area, point)) return true
            }
            for (marker in places) {
                val radius = PLACE_RADIUS_M[marker.place] ?: continue
                if (Geo.distanceMeters(marker.at, point) <= radius) return true
            }
            return false
        }

        companion object {
            /** Built-up radius around a place node (metres); unknown place types are ignored. */
            val PLACE_RADIUS_M: Map<String, Double> = mapOf(
                "city" to 900.0,
                "town" to 650.0,
                "village" to 400.0,
                "hamlet" to 220.0,
                "suburb" to 500.0,
                "quarter" to 450.0,
                "neighbourhood" to 350.0,
                "borough" to 500.0,
                "isolated_dwelling" to 120.0
            )

            private val BUILT_UP_LANDUSE = setOf(
                "residential", "commercial", "retail", "industrial", "construction",
                "village_green", "allotments", "farmyard"
            )

            internal fun isBuiltUpLanduse(value: String): Boolean = value in BUILT_UP_LANDUSE

            /** Even-odd ray casting in lat/lon; polygons here are a few hundred metres across. */
            private fun containsPoint(ring: List<LatLon>, point: LatLon): Boolean {
                if (ring.size < 3) return false
                var inside = false
                var j = ring.size - 1
                for (i in ring.indices) {
                    val a = ring[i]
                    val b = ring[j]
                    if ((a.lat > point.lat) != (b.lat > point.lat)) {
                        val x = (b.lon - a.lon) * (point.lat - a.lat) / (b.lat - a.lat) + a.lon
                        if (point.lon < x) inside = !inside
                    }
                    j = i
                }
                return inside
            }
        }
    }

    /** One `place` node (village, town, hamlet…). */
    data class PlaceMarker(val place: String, val at: LatLon)

    /** Explicit speed limit from the three maxspeed tags, first usable value wins. */
    fun explicitLimitKmh(
        maxspeed: String?,
        maxspeedForward: String? = null,
        maxspeedBackward: String? = null
    ): Int? {
        return listOf(maxspeed, maxspeedForward, maxspeedBackward)
            .asSequence()
            .mapNotNull { OverpassSpeedLimit.parseMaxspeed(it) }
            .firstOrNull()
    }

    /** Drivable ways with geometry and speed info from an Overpass JSON response. */
    fun parseOverpassWays(json: String): List<RoadWay> {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return emptyList()
        }
        val elements = root.optJSONArray("elements") ?: return emptyList()
        val out = ArrayList<RoadWay>()
        for (i in 0 until elements.length()) {
            val element = elements.optJSONObject(i) ?: continue
            val type = element.optString("type", "way")
            if (type.isNotEmpty() && type != "way") continue
            val tags = element.optJSONObject("tags") ?: continue
            val highway = tags.optString("highway", "").trim().lowercase()
            if (!SnapMath.isDrivable(highway)) continue
            val geometry = element.optJSONArray("geometry") ?: continue
            val points = ArrayList<LatLon>(geometry.length())
            for (j in 0 until geometry.length()) {
                val node = geometry.optJSONObject(j) ?: continue
                val lat = node.optDouble("lat", Double.NaN)
                val lon = node.optDouble("lon", Double.NaN)
                if (lat.isFinite() && lon.isFinite()) points += LatLon(lat, lon)
            }
            if (points.size < 2) continue
            val explicit = explicitLimitKmh(
                maxspeed = optionalTag(tags, "maxspeed"),
                maxspeedForward = optionalTag(tags, "maxspeed:forward"),
                maxspeedBackward = optionalTag(tags, "maxspeed:backward")
            )
            val way = assembleWay(
                id = element.optString("id"),
                highway = highway,
                name = optionalTag(tags, "name"),
                ref = optionalTag(tags, "ref"),
                explicitLimit = explicit,
                points = points,
                maxspeedHgv = explicitLimitKmh(
                    maxspeed = optionalTag(tags, "maxspeed:hgv"),
                    maxspeedForward = optionalTag(tags, "maxspeed:hgv:forward"),
                    maxspeedBackward = optionalTag(tags, "maxspeed:hgv:backward")
                ),
                maxspeedBus = explicitLimitKmh(
                    maxspeed = optionalTag(tags, "maxspeed:bus"),
                    maxspeedForward = optionalTag(tags, "maxspeed:bus:forward"),
                    maxspeedBackward = optionalTag(tags, "maxspeed:bus:backward")
                )
            ) ?: continue
            out += way
        }
        return out
    }

    /** Drivable ways with geometry and speed info from an OSM API 0.6 `map` XML response. */
    fun parseOsmMapWays(xml: String): List<RoadWay> {
        if (!xml.contains("<osm")) return emptyList()
        val nodes = HashMap<String, LatLon>()
        for (match in NODE_TAG.findAll(xml)) {
            val attrs = match.groupValues[1]
            val id = ID_ATTR.find(attrs)?.groupValues?.get(1) ?: continue
            val lat = LAT_ATTR.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val lon = LON_ATTR.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            nodes[id] = LatLon(lat, lon)
        }
        if (nodes.isEmpty()) return emptyList()
        val out = ArrayList<RoadWay>()
        for (match in WAY_BLOCK.findAll(xml)) {
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            val tags = HashMap<String, String>()
            for (tag in TAG_ATTR.findAll(body)) {
                val key = tag.groupValues[1]
                if (key.isNotEmpty()) tags[key] = tag.groupValues[2]
            }
            val highway = tags["highway"]?.trim()?.lowercase() ?: continue
            if (!SnapMath.isDrivable(highway)) continue
            val points = ArrayList<LatLon>()
            for (ref in REF_ATTR.findAll(body)) {
                nodes[ref.groupValues[1]]?.let { points += it }
            }
            if (points.size < 2) continue
            val explicit = explicitLimitKmh(
                maxspeed = tags["maxspeed"],
                maxspeedForward = tags["maxspeed:forward"],
                maxspeedBackward = tags["maxspeed:backward"]
            )
            val way = assembleWay(
                id = ID_ATTR.find(attrs)?.groupValues?.get(1) ?: "",
                highway = highway,
                name = tags["name"]?.trim()?.takeIf { it.isNotEmpty() },
                ref = tags["ref"]?.trim()?.takeIf { it.isNotEmpty() },
                explicitLimit = explicit,
                points = points,
                maxspeedHgv = explicitLimitKmh(
                    maxspeed = tags["maxspeed:hgv"],
                    maxspeedForward = tags["maxspeed:hgv:forward"],
                    maxspeedBackward = tags["maxspeed:hgv:backward"]
                ),
                maxspeedBus = explicitLimitKmh(
                    maxspeed = tags["maxspeed:bus"],
                    maxspeedForward = tags["maxspeed:bus:forward"],
                    maxspeedBackward = tags["maxspeed:bus:backward"]
                )
            ) ?: continue
            out += way
        }
        return out
    }

    private fun assembleWay(
        id: String,
        highway: String,
        name: String?,
        ref: String?,
        explicitLimit: Int?,
        points: List<LatLon>,
        maxspeedHgv: Int? = null,
        maxspeedBus: Int? = null
    ): RoadWay? {
        val limit = explicitLimit ?: implicitLimitKmh(highway) ?: return null
        return RoadWay(
            id = id,
            highway = highway,
            name = name,
            ref = ref,
            maxspeed = explicitLimit,
            wayLimitKmh = limit,
            explicit = explicitLimit != null,
            points = points,
            maxspeedHgv = maxspeedHgv,
            maxspeedBus = maxspeedBus
        )
    }

    private fun optionalTag(tags: JSONObject, key: String): String? {
        if (!tags.has(key) || tags.isNull(key)) return null
        return tags.optString(key, "").trim().takeIf { it.isNotEmpty() }
    }

    /** Drivable road polylines from an Overpass JSON response (ways with a `geometry` array). */
    fun parseOverpassRoads(json: String): List<RoadLine> =
        parseOverpassWays(json).map { it.toRoadLine() }

    /** Drivable road polylines from an OSM API 0.6 `map` XML response. */
    fun parseOsmMapXml(xml: String): List<RoadLine> =
        parseOsmMapWays(xml).map { it.toRoadLine() }

    // --- built-up-area evidence (for the 50 km/h agglomération default) -----------------------

    private val NODE_BLOCK = Regex("<node\\b([^>]*?)(?:/>|>(.*?)</node>)", RegexOption.DOT_MATCHES_ALL)

    /**
     * Built-up evidence from an Overpass JSON response: `landuse` polygons (residential,
     * commercial, retail, industrial, construction, village_green, allotments, farmyard) with
     * their geometry, and `place` nodes (city/town/village/hamlet/suburb/…). Elements of other
     * kinds are ignored; garbage yields an empty [BuiltUpInfo].
     */
    fun parseOverpassBuiltUp(json: String): BuiltUpInfo {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return BuiltUpInfo()
        }
        val elements = root.optJSONArray("elements") ?: return BuiltUpInfo()
        val areas = ArrayList<List<LatLon>>()
        val places = ArrayList<PlaceMarker>()
        for (i in 0 until elements.length()) {
            val element = elements.optJSONObject(i) ?: continue
            val tags = element.optJSONObject("tags") ?: continue
            if (element.optString("type") == "node") {
                val place = tags.optString("place", "").trim().lowercase()
                if (place.isNotEmpty()) {
                    val lat = element.optDouble("lat", Double.NaN)
                    val lon = element.optDouble("lon", Double.NaN)
                    if (lat.isFinite() && lon.isFinite()) places += PlaceMarker(place, LatLon(lat, lon))
                }
                continue
            }
            val landuse = tags.optString("landuse", "").trim().lowercase()
            if (!BuiltUpInfo.isBuiltUpLanduse(landuse)) continue
            val geometry = element.optJSONArray("geometry") ?: continue
            val ring = ArrayList<LatLon>(geometry.length())
            for (j in 0 until geometry.length()) {
                val node = geometry.optJSONObject(j) ?: continue
                val lat = node.optDouble("lat", Double.NaN)
                val lon = node.optDouble("lon", Double.NaN)
                if (lat.isFinite() && lon.isFinite()) ring += LatLon(lat, lon)
            }
            if (ring.size >= 3) areas += ring
        }
        return BuiltUpInfo(areas = areas, places = places)
    }

    /** Built-up evidence from an OSM API 0.6 `map` XML response (same content as [parseOverpassBuiltUp]). */
    fun parseOsmMapBuiltUp(xml: String): BuiltUpInfo {
        if (!xml.contains("<osm")) return BuiltUpInfo()
        val nodes = HashMap<String, LatLon>()
        for (match in NODE_BLOCK.findAll(xml)) {
            val attrs = match.groupValues[1]
            val id = ID_ATTR.find(attrs)?.groupValues?.get(1) ?: continue
            val lat = LAT_ATTR.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val lon = LON_ATTR.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            nodes[id] = LatLon(lat, lon)
        }
        val places = ArrayList<PlaceMarker>()
        for (match in NODE_BLOCK.findAll(xml)) {
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            if (body.isEmpty()) continue
            var place = ""
            for (tag in TAG_ATTR.findAll(body)) {
                if (tag.groupValues[1] == "place") place = tag.groupValues[2].trim().lowercase()
            }
            if (place.isEmpty()) continue
            val lat = LAT_ATTR.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val lon = LON_ATTR.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            places += PlaceMarker(place, LatLon(lat, lon))
        }
        val areas = ArrayList<List<LatLon>>()
        for (match in WAY_BLOCK.findAll(xml)) {
            val body = match.groupValues[2]
            var landuse = ""
            for (tag in TAG_ATTR.findAll(body)) {
                if (tag.groupValues[1] == "landuse") landuse = tag.groupValues[2].trim().lowercase()
            }
            if (!BuiltUpInfo.isBuiltUpLanduse(landuse)) continue
            val ring = ArrayList<LatLon>()
            for (ref in REF_ATTR.findAll(body)) {
                nodes[ref.groupValues[1]]?.let { ring += it }
            }
            if (ring.size >= 3) areas += ring
        }
        return BuiltUpInfo(areas = areas, places = places)
    }
}
