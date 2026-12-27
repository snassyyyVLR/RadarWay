package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * A latitude/longitude bounding box in degrees. Used as the cheap pre-filter pushed into SQLite
 * (R*Tree or `pois(lat, lon)` index); exact distance filtering happens in Kotlin ([withinRadius],
 * [withinCorridor]).
 */
data class BBox(
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double
) {
    /** True when the two boxes share at least one point (touching edges count). */
    fun intersects(other: BBox): Boolean =
        minLat <= other.maxLat && maxLat >= other.minLat &&
            minLon <= other.maxLon && maxLon >= other.minLon

    /** Smallest box containing both this box and [other]. */
    fun union(other: BBox): BBox = BBox(
        min(minLat, other.minLat),
        max(maxLat, other.maxLat),
        min(minLon, other.minLon),
        max(maxLon, other.maxLon)
    )
}

/**
 * Pure builders and filters shared by the on-device SQLite POI index reader (`SqlitePoiIndex`) and
 * its JVM tests. No Android imports, no I/O:
 * - [bboxAround] / [corridorBoxes] turn a query point or route polyline into bounding boxes;
 * - the `SQL_*` constants and `*Sql(...)` builders produce statements with `?` placeholders only
 *   (never interpolated values); each builder's KDoc lists the bind order;
 * - [withinRadius] / [withinCorridor] apply the exact distance test on the SQL candidates;
 * - [dedupeAndSort] / [dedupeAndSortAlong] collapse duplicates and sort by distance;
 * - [placeFromRow] maps a `pois` row to a [Place] (`PlaceKind.POI`).
 *
 * Approximation: all longitude scaling uses `cos(lat)` (equirectangular), which is accurate at
 * French latitudes and for the radii used by search (15 km around a point, 2 km along a route).
 * Nothing here wraps across the antimeridian (±180°).
 */
object PoiIndexQueries {

    /** Metres per degree of latitude (spherical approximation, matches [Geo.distanceMeters]). */
    const val METERS_PER_DEG_LAT = 111_320.0

    /**
     * Below this `cos(lat)` the longitude span of a radius box would exceed the whole world
     * (above ~87.1° latitude), so [bboxAround] returns the full -180..180 longitude range.
     */
    const val MIN_COS_LAT = 0.05

    /** Default spacing between corridor samples: one sample every ~2.5 km along the polyline. */
    const val CORRIDOR_STEP_METERS = 2_500.0

    /** Upper bound of boxes emitted by [corridorBoxes] (keeps SQL bind counts small, < 999). */
    const val MAX_CORRIDOR_BOXES = 40

    /** Two same-named results closer than this are treated as one POI (duplicate mapping). */
    const val DEDUPE_METERS = 120.0

    /** Coordinate rounding used for the exact duplicate key: 1e-5° ≈ 1.1 m. */
    const val DEDUPE_COORD_DECIMALS = 5

    // ---------------------------------------------------------------------------------------------
    // Bounding boxes
    // ---------------------------------------------------------------------------------------------

    /**
     * Bounding box of the circle of [radiusMeters] around [center], using the equirectangular
     * approximation: `dLat = r / 111_320`, `dLon = r / (111_320 · cos(lat))`.
     *
     * Latitude is clamped to ±90 and longitude to ±180. When `cos(lat)` is below [MIN_COS_LAT]
     * (high-latitude guard, above ~87.1°) the longitude span is widened to the whole world
     * (-180..180) instead of blowing up. A non-finite or non-positive radius yields a zero-size
     * box at [center].
     */
    fun bboxAround(center: LatLon, radiusMeters: Double): BBox {
        val lat0 = center.lat.coerceIn(-90.0, 90.0)
        val lon0 = center.lon.coerceIn(-180.0, 180.0)
        val r = if (radiusMeters.isFinite() && radiusMeters > 0.0) radiusMeters else 0.0
        val dLat = r / METERS_PER_DEG_LAT
        val minLat = (lat0 - dLat).coerceIn(-90.0, 90.0)
        val maxLat = (lat0 + dLat).coerceIn(-90.0, 90.0)
        if (r == 0.0) return BBox(minLat, maxLat, lon0, lon0)

        val cosLat = cos(Math.toRadians(lat0))
        if (!cosLat.isFinite() || cosLat < MIN_COS_LAT) {
            return BBox(minLat, maxLat, -180.0, 180.0)
        }
        val dLon = r / (METERS_PER_DEG_LAT * cosLat)
        if (!dLon.isFinite() || dLon >= 180.0) {
            return BBox(minLat, maxLat, -180.0, 180.0)
        }
        val minLon = (lon0 - dLon).coerceIn(-180.0, 180.0)
        val maxLon = (lon0 + dLon).coerceIn(-180.0, 180.0)
        return BBox(minLat, maxLat, minLon, maxLon)
    }

    // ---------------------------------------------------------------------------------------------
    // Corridor sampling and boxes
    // ---------------------------------------------------------------------------------------------

    /**
     * Samples [corridor] roughly every [stepMeters] metres along the polyline: the first point,
     * points at each multiple of the step, and the final point. Vertices are joined linearly
     * (adequate at route-point spacing). Invalid coordinates are ignored; a single valid point is
     * returned as-is; a non-finite/non-positive [stepMeters] keeps just the distinct vertices.
     *
     * Same algorithm the legacy Overpass POI client used for corridor sampling; that client was
     * removed in 0.17 (the offline index is the only corridor consumer now).
     */
    fun corridorSamples(
        corridor: List<LatLon>,
        stepMeters: Double = CORRIDOR_STEP_METERS
    ): List<LatLon> {
        val pts = corridor.filter { it.isValid() }
        if (pts.isEmpty()) return emptyList()
        if (pts.size == 1) return pts
        if (!stepMeters.isFinite() || stepMeters <= 0.0) {
            val out = ArrayList<LatLon>()
            for (p in pts) {
                if (out.isEmpty() || Geo.distanceMeters(out.last(), p) > 0.5) out += p
            }
            return out
        }
        val cumulative = DoubleArray(pts.size)
        for (i in 1 until pts.size) {
            cumulative[i] = cumulative[i - 1] + Geo.distanceMeters(pts[i - 1], pts[i])
        }
        val total = cumulative.last()
        if (!total.isFinite() || total <= 0.0) return listOf(pts.first())

        val out = ArrayList<LatLon>()
        var segment = 1
        fun pointAt(distance: Double): LatLon {
            while (segment < pts.size - 1 && cumulative[segment] < distance) segment++
            val c0 = cumulative[segment - 1]
            val c1 = cumulative[segment]
            val t = if (c1 > c0) (distance - c0) / (c1 - c0) else 0.0
            return Geo.lerp(pts[segment - 1], pts[segment], t)
        }
        var distance = 0.0
        while (distance <= total + 1e-6) {
            out += when {
                distance <= 0.0 -> pts.first()
                distance >= total -> pts.last()
                else -> pointAt(distance)
            }
            distance += stepMeters
        }
        if (out.isEmpty() || Geo.distanceMeters(out.last(), pts.last()) > 1.0) out += pts.last()
        return out
    }

    /**
     * Bounding boxes covering [corridor] within [radiusMeters]: one [bboxAround] box per
     * [corridorSamples] sample. Overlapping (or touching) boxes are merged into their union, and
     * the result is capped at [maxBoxes] (default [MAX_CORRIDOR_BOXES]). If merging still leaves
     * more than [maxBoxes] boxes (very long or winding routes), the corridor is re-sampled with a
     * doubled step until it fits — the same trade-off as the legacy Overpass corridor cap. The
     * returned boxes cover the corridor in order; exact distance filtering is done afterwards by
     * [withinCorridor].
     */
    fun corridorBoxes(
        corridor: List<LatLon>,
        radiusMeters: Double,
        stepMeters: Double = CORRIDOR_STEP_METERS,
        maxBoxes: Int = MAX_CORRIDOR_BOXES
    ): List<BBox> {
        if (corridor.isEmpty() || maxBoxes <= 0) return emptyList()
        val radius = if (radiusMeters.isFinite() && radiusMeters > 0.0) radiusMeters else 0.0
        var step = if (stepMeters.isFinite() && stepMeters > 0.0) stepMeters else CORRIDOR_STEP_METERS
        var boxes = boxesFor(corridor, radius, step)
        var attempts = 0
        while (boxes.size > maxBoxes && attempts < 16) {
            step *= 2.0
            boxes = boxesFor(corridor, radius, step)
            attempts++
        }
        return if (boxes.size > maxBoxes) boxes.take(maxBoxes) else boxes
    }

    private fun boxesFor(corridor: List<LatLon>, radiusMeters: Double, stepMeters: Double): List<BBox> =
        mergeOverlapping(corridorSamples(corridor, stepMeters).map { bboxAround(it, radiusMeters) })

    /** Merges every pair of boxes that intersect (transitively) into a single union box. */
    private fun mergeOverlapping(boxes: List<BBox>): List<BBox> {
        val merged = ArrayList<BBox>(boxes.size)
        for (box in boxes) {
            var current = box
            var i = 0
            while (i < merged.size) {
                val other = merged[i]
                if (current.intersects(other)) {
                    current = current.union(other)
                    merged.removeAt(i)
                    i = 0 // the union may now reach an earlier box
                } else {
                    i++
                }
            }
            merged += current
        }
        return merged
    }

    // ---------------------------------------------------------------------------------------------
    // LIKE pattern
    // ---------------------------------------------------------------------------------------------

    /**
     * `%term%` pattern for `text_norm LIKE ? ESCAPE '\'`. [normalized] must already be folded /
     * normalized (see [SearchText.normalize]); `%`, `_` and `\` are escaped with [SearchText.likeTerm].
     */
    fun likePattern(normalized: String): String = "%${SearchText.likeTerm(normalized)}%"

    // ---------------------------------------------------------------------------------------------
    // Exact distance filters (Kotlin side)
    // ---------------------------------------------------------------------------------------------

    /**
     * Keeps the places within [radiusMeters] (haversine, [Geo.distanceMeters]) of [center],
     * preserving input order. Places with non-finite coordinates are dropped; a negative or
     * non-finite radius yields an empty list. No sorting here — see [dedupeAndSort].
     */
    fun withinRadius(places: List<Place>, center: LatLon, radiusMeters: Double): List<Place> {
        if (places.isEmpty()) return emptyList()
        if (!center.lat.isFinite() || !center.lon.isFinite()) return emptyList()
        if (!radiusMeters.isFinite() || radiusMeters < 0.0) return emptyList()
        return places.filter {
            it.lat.isFinite() && it.lon.isFinite() && Geo.distanceMeters(center, it.latLon) <= radiusMeters
        }
    }

    /**
     * Keeps the places within [radiusMeters] of the polyline [corridor], preserving input order.
     * Distance is measured to the nearest segment (or the single point when the corridor has one
     * valid point); see [corridorDistanceMeters].
     */
    fun withinCorridor(places: List<Place>, corridor: List<LatLon>, radiusMeters: Double): List<Place> {
        if (places.isEmpty()) return emptyList()
        if (!radiusMeters.isFinite() || radiusMeters < 0.0) return emptyList()
        val valid = corridor.filter { it.isValid() }
        if (valid.isEmpty()) return emptyList()
        return places.filter {
            it.lat.isFinite() && it.lon.isFinite() &&
                corridorDistanceMeters(it.latLon, valid) <= radiusMeters
        }
    }

    /**
     * Distance in metres from [point] to the polyline [corridor] (nearest point of any segment).
     * Segments are projected in a local equirectangular plane centred on [point] (`x` scaled by
     * `cos(point.lat)`), which is accurate at French latitudes for route legs of any realistic
     * length. Returns [Double.MAX_VALUE] when [corridor] has no valid point.
     */
    fun corridorDistanceMeters(point: LatLon, corridor: List<LatLon>): Double {
        if (!point.lat.isFinite() || !point.lon.isFinite()) return Double.MAX_VALUE
        val pts = corridor.filter { it.isValid() }
        if (pts.isEmpty()) return Double.MAX_VALUE
        if (pts.size == 1) return Geo.distanceMeters(point, pts[0])
        var best = Double.MAX_VALUE
        for (i in 0 until pts.size - 1) {
            val d = segmentDistanceMeters(point, pts[i], pts[i + 1])
            if (d < best) best = d
        }
        return best
    }

    /** Point-to-segment distance in metres, local equirectangular projection around [p]. */
    private fun segmentDistanceMeters(p: LatLon, a: LatLon, b: LatLon): Double {
        val cosLat = cos(Math.toRadians(p.lat.coerceIn(-89.9, 89.9)))
        val ax = (a.lon - p.lon) * cosLat * METERS_PER_DEG_LAT
        val ay = (a.lat - p.lat) * METERS_PER_DEG_LAT
        val bx = (b.lon - p.lon) * cosLat * METERS_PER_DEG_LAT
        val by = (b.lat - p.lat) * METERS_PER_DEG_LAT
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 <= 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
        val cx = ax + t * dx
        val cy = ay + t * dy
        return sqrt(cx * cx + cy * cy)
    }

    // ---------------------------------------------------------------------------------------------
    // Dedupe + sort
    // ---------------------------------------------------------------------------------------------

    /**
     * Removes duplicates and sorts by distance, keeping at most [max] places.
     *
     * A place is a duplicate when another kept place has the same normalized name and either:
     * - the same rounded coordinates (`lat`/`lon` rounded to [DEDUPE_COORD_DECIMALS] decimals,
     *   ≈ 1.1 m — the same row returned twice from overlapping corridor boxes), or
     * - a haversine distance of at most [DEDUPE_METERS] (same POI mapped twice).
     *
     * When [near] is non-null the input is sorted by distance from [near] first (nearest kept);
     * when [near] is null the input order is preserved, so the caller can pre-sort (e.g. with
     * [dedupeAndSortAlong] for corridor results).
     */
    fun dedupeAndSort(places: List<Place>, max: Int, near: LatLon? = null): List<Place> {
        if (places.isEmpty() || max <= 0) return emptyList()
        val ordered = if (near != null && near.lat.isFinite() && near.lon.isFinite()) {
            places.sortedWith(
                compareBy<Place> { Geo.distanceMeters(near, it.latLon) }
                    .thenBy { it.name }
                    .thenBy { it.lat }
                    .thenBy { it.lon }
            )
        } else {
            places
        }
        return dedupe(ordered, max)
    }

    /**
     * Corridor variant of [dedupeAndSort]: sorts places by distance from the route polyline
     * ([corridorDistanceMeters], nearest first) before de-duplicating and capping at [max]. A
     * place outside the route is judged by its distance to the nearest segment rather than to an
     * arbitrary sample point.
     */
    fun dedupeAndSortAlong(places: List<Place>, corridor: List<LatLon>, max: Int): List<Place> {
        if (places.isEmpty() || max <= 0) return emptyList()
        val valid = corridor.filter { it.isValid() }
        if (valid.isEmpty()) return emptyList()
        val ordered = places.sortedWith(
            compareBy<Place> { corridorDistanceMeters(it.latLon, valid) }
                .thenBy { it.name }
                .thenBy { it.lat }
                .thenBy { it.lon }
        )
        return dedupe(ordered, max)
    }

    private fun dedupe(ordered: List<Place>, max: Int): List<Place> {
        val kept = ArrayList<Place>(minOf(max, ordered.size))
        val keys = HashSet<Triple<String, Long, Long>>()
        for (place in ordered) {
            val name = SearchText.normalize(place.name)
            val key = Triple(name, roundCoord(place.lat), roundCoord(place.lon))
            if (!keys.add(key)) continue
            val nearDuplicate = kept.any { other ->
                SearchText.normalize(other.name) == name &&
                    Geo.distanceMeters(other.latLon, place.latLon) <= DEDUPE_METERS
            }
            if (nearDuplicate) continue
            kept += place
            if (kept.size >= max) break
        }
        return kept
    }

    private fun roundCoord(value: Double): Long =
        if (!value.isFinite()) Long.MIN_VALUE else (value * 1e5).roundToLong()

    // ---------------------------------------------------------------------------------------------
    // Row → Place mapping
    // ---------------------------------------------------------------------------------------------

    /**
     * Maps one `pois` row (`p.name, p.brand, p.operator, p.address, p.lat, p.lon[, p.tags]`) to
     * a [Place] with `kind = PlaceKind.POI` and `importance = 0.0`.
     *
     * [Place.name] falls back `name → brand → operator → address → categoryLabel` (unnamed fuel
     * stations, parkings and toilets still get a usable title). [Place.displayName] is a
     * comma-joined subtitle of the address and [categoryLabel] when present (skipping parts equal
     * to the title), otherwise it equals the title. [Place.openingHours] is the raw
     * `opening_hours` of the whitelisted `tags` JSON, or null.
     */
    fun placeFromRow(
        name: String,
        brand: String,
        operator: String,
        address: String,
        lat: Double,
        lon: Double,
        categoryLabel: String? = null,
        tagsJson: String? = null
    ): Place {
        val cleanName = name.trim()
        val cleanBrand = brand.trim()
        val cleanOperator = operator.trim()
        val cleanAddress = address.trim()
        val cleanLabel = categoryLabel?.trim().orEmpty()
        val title = cleanName.ifEmpty { cleanBrand }.ifEmpty { cleanOperator }
            .ifEmpty { cleanAddress }.ifEmpty { cleanLabel }
        val detail = ArrayList<String>(2)
        if (cleanAddress.isNotEmpty() && !cleanAddress.equals(title, ignoreCase = true)) detail += cleanAddress
        if (cleanLabel.isNotEmpty() && !cleanLabel.equals(title, ignoreCase = true)) detail += cleanLabel
        val display = if (detail.isEmpty()) title else detail.joinToString(", ")
        return Place(
            name = title,
            displayName = display,
            lat = lat,
            lon = lon,
            kind = PlaceKind.POI,
            importance = 0.0,
            openingHours = com.radarway.app.core.OpeningHours.fromTags(tagsJson)
        )
    }

    private fun LatLon.isValid(): Boolean =
        lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0

    // ---------------------------------------------------------------------------------------------
    // SQL (placeholders only — bind values, never interpolate them)
    // ---------------------------------------------------------------------------------------------

    /** Column list shared by every query; see the `COL_*` indices for the row layout. */
    const val SELECT_COLUMNS = "p.id, p.name, p.brand, p.operator, p.address, p.lat, p.lon, p.tags"

    const val COL_ID = 0
    const val COL_NAME = 1
    const val COL_BRAND = 2
    const val COL_OPERATOR = 3
    const val COL_ADDRESS = 4
    const val COL_LAT = 5
    const val COL_LON = 6
    const val COL_TAGS = 7

    /** `AND p.text_norm LIKE ? ESCAPE '\'` — appended when a name filter is requested. */
    private const val NAME_FILTER_CLAUSE = " AND p.text_norm LIKE ? ESCAPE '\\'"

    /**
     * Per-connection temp table holding the corridor boxes for [categoryAlongSql]. Create once,
     * clear with [SQL_CLEAR_TEMP_ROUTE_BOXES], fill with [SQL_INSERT_TEMP_ROUTE_BOX], then run the
     * query.
     */
    const val SQL_CREATE_TEMP_ROUTE_BOXES =
        "CREATE TEMP TABLE IF NOT EXISTS route_boxes(" +
            "min_lat REAL NOT NULL, max_lat REAL NOT NULL, min_lon REAL NOT NULL, max_lon REAL NOT NULL)"

    const val SQL_CLEAR_TEMP_ROUTE_BOXES = "DELETE FROM route_boxes"

    /** Binds one [BBox] as `minLat, maxLat, minLon, maxLon`. */
    const val SQL_INSERT_TEMP_ROUTE_BOX =
        "INSERT INTO route_boxes(min_lat, max_lat, min_lon, max_lon) VALUES (?, ?, ?, ?)"

    private const val RANGE_CLAUSE =
        "p.lat >= ? AND p.lat <= ? AND p.lon >= ? AND p.lon <= ?"

    private const val RTREE_RANGE_CLAUSE =
        "r.max_lat >= ? AND r.min_lat <= ? AND r.max_lon >= ? AND r.min_lon <= ?"

    private fun categoryPlaceholders(categoryCount: Int): String {
        require(categoryCount > 0) { "categoryCount must be > 0" }
        return List(categoryCount) { "?" }.joinToString(", ")
    }

    /**
     * Category query inside one bounding box through `pois_rtree` (fast path).
     *
     * Statement: `SELECT DISTINCT p.id, p.name, p.brand, p.operator, p.address, p.lat, p.lon FROM
     * pois_rtree r JOIN pois p ON p.id = r.id JOIN poi_categories c ON c.poi_id = p.id WHERE
     * c.category_id IN (?, …) AND r.max_lat >= ? AND r.min_lat <= ? AND r.max_lon >= ? AND
     * r.min_lon <= ? [AND p.text_norm LIKE ? ESCAPE '\'] LIMIT ?`.
     *
     * Bind order: `categoryCount` category ids, `minLat`, `maxLat`, `minLon`, `maxLon`,
     * (if [withNameFilter]) the [likePattern] value, then `limit`.
     */
    fun categoryRadiusSql(categoryCount: Int, withNameFilter: Boolean): String {
        val ids = categoryPlaceholders(categoryCount)
        val name = if (withNameFilter) NAME_FILTER_CLAUSE else ""
        return "SELECT DISTINCT $SELECT_COLUMNS " +
            "FROM pois_rtree r " +
            "JOIN pois p ON p.id = r.id " +
            "JOIN poi_categories c ON c.poi_id = p.id " +
            "WHERE c.category_id IN ($ids) " +
            "AND $RTREE_RANGE_CLAUSE$name " +
            "LIMIT ?"
    }

    /**
     * Fallback for devices/builds without R*Tree support: same result set as [categoryRadiusSql]
     * using the `pois(lat, lon)` index.
     *
     * Bind order: `categoryCount` category ids, `minLat`, `maxLat`, `minLon`, `maxLon`,
     * (if [withNameFilter]) the [likePattern] value, then `limit`.
     */
    fun categoryBboxSql(categoryCount: Int, withNameFilter: Boolean): String {
        val ids = categoryPlaceholders(categoryCount)
        val name = if (withNameFilter) NAME_FILTER_CLAUSE else ""
        return "SELECT DISTINCT $SELECT_COLUMNS " +
            "FROM pois p " +
            "JOIN poi_categories c ON c.poi_id = p.id " +
            "WHERE c.category_id IN ($ids) " +
            "AND $RANGE_CLAUSE$name " +
            "LIMIT ?"
    }

    /**
     * Corridor variant: joins `pois_rtree` against the `route_boxes` temp table populated from
     * [corridorBoxes]. One row per POI (`SELECT DISTINCT`).
     *
     * Bind order: `categoryCount` category ids, (if [withNameFilter]) the [likePattern] value,
     * then `limit`.
     */
    fun categoryAlongSql(categoryCount: Int, withNameFilter: Boolean): String {
        val ids = categoryPlaceholders(categoryCount)
        val name = if (withNameFilter) NAME_FILTER_CLAUSE else ""
        return "SELECT DISTINCT $SELECT_COLUMNS " +
            "FROM route_boxes b " +
            "JOIN pois_rtree r ON r.max_lat >= b.min_lat AND r.min_lat <= b.max_lat " +
            "AND r.max_lon >= b.min_lon AND r.min_lon <= b.max_lon " +
            "JOIN pois p ON p.id = r.id " +
            "JOIN poi_categories c ON c.poi_id = p.id " +
            "WHERE c.category_id IN ($ids)$name " +
            "LIMIT ?"
    }

    /**
     * Fallback of [categoryAlongSql] for SQLite builds without the R*Tree module (the app probe
     * in `SqlitePoiIndex` sees `no such module: rtree` there): same result set, matching the
     * `route_boxes` temp table straight against the `pois(lat, lon)` index instead. The box
     * comparison sits in the JOIN so the `?` placeholders stay in the same textual order as
     * [categoryAlongSql] (the bind order must be identical).
     *
     * Bind order: `categoryCount` category ids, (if [withNameFilter]) the [likePattern] value,
     * then `limit`.
     */
    fun categoryAlongBboxSql(categoryCount: Int, withNameFilter: Boolean): String {
        val ids = categoryPlaceholders(categoryCount)
        val name = if (withNameFilter) NAME_FILTER_CLAUSE else ""
        return "SELECT DISTINCT $SELECT_COLUMNS " +
            "FROM pois p " +
            "JOIN route_boxes b ON p.lat >= b.min_lat AND p.lat <= b.max_lat " +
            "AND p.lon >= b.min_lon AND p.lon <= b.max_lon " +
            "JOIN poi_categories c ON c.poi_id = p.id " +
            "WHERE c.category_id IN ($ids)$name " +
            "LIMIT ?"
    }

    /**
     * Free-text search on folded name/brand/operator/address (`p.text_norm`) within one bounding
     * box, through `pois_rtree`.
     *
     * Bind order: `minLat`, `maxLat`, `minLon`, `maxLon`, the [likePattern] value, then `limit`
     * (6 placeholders).
     */
    const val SQL_SEARCH_BY_NAME: String =
        "SELECT $SELECT_COLUMNS " +
            "FROM pois_rtree r " +
            "JOIN pois p ON p.id = r.id " +
            "WHERE $RTREE_RANGE_CLAUSE " +
            "AND p.text_norm LIKE ? ESCAPE '\\' " +
            "LIMIT ?"

    /** See [SQL_SEARCH_BY_NAME]; always includes the LIKE clause and never a category join. */
    fun searchByNameSql(): String = SQL_SEARCH_BY_NAME

    /**
     * Fallback of [SQL_SEARCH_BY_NAME] for SQLite builds without the R*Tree module: same result
     * set, scanning the `pois(lat, lon)` index for the bounding box. Same bind order (6
     * placeholders: `minLat`, `maxLat`, `minLon`, `maxLon`, the LIKE pattern, `limit`).
     */
    const val SQL_SEARCH_BY_NAME_BBOX: String =
        "SELECT $SELECT_COLUMNS " +
            "FROM pois p " +
            "WHERE $RANGE_CLAUSE " +
            "AND p.text_norm LIKE ? ESCAPE '\\' " +
            "LIMIT ?"

    /**
     * Candidates for [openingHoursNear]: POIs inside one bounding box whose whitelisted `tags`
     * JSON mentions `opening_hours`. Returns `p.lat, p.lon, p.tags` (columns 0, 1, 2).
     *
     * Bind order: `minLat`, `maxLat`, `minLon`, `maxLon`, then `limit`.
     */
    const val SQL_OPENING_HOURS_NEAR_RTREE: String =
        "SELECT p.lat, p.lon, p.tags " +
            "FROM pois_rtree r " +
            "JOIN pois p ON p.id = r.id " +
            "WHERE $RTREE_RANGE_CLAUSE " +
            "AND p.tags LIKE '%opening_hours%' " +
            "LIMIT ?"

    /** Fallback of [SQL_OPENING_HOURS_NEAR_RTREE] without R*Tree (same columns and bind order). */
    const val SQL_OPENING_HOURS_NEAR: String =
        "SELECT p.lat, p.lon, p.tags " +
            "FROM pois p " +
            "WHERE $RANGE_CLAUSE " +
            "AND p.tags LIKE '%opening_hours%' " +
            "LIMIT ?"

    /** One candidate row of [SQL_OPENING_HOURS_NEAR_RTREE]: coordinates + tags JSON. */
    data class OpeningHoursCandidate(val lat: Double, val lon: Double, val tags: String)

    /**
     * Opening hours of the candidate closest to [near], kept only when it lies within
     * [radiusMeters]; null when none is that close or none carries a usable `opening_hours`.
     */
    fun nearestOpeningHours(
        candidates: List<OpeningHoursCandidate>,
        near: LatLon,
        radiusMeters: Double
    ): String? {
        if (!near.lat.isFinite() || !near.lon.isFinite() || !radiusMeters.isFinite() || radiusMeters <= 0.0) {
            return null
        }
        var best: String? = null
        var bestDistance = Double.POSITIVE_INFINITY
        for (c in candidates) {
            if (!c.lat.isFinite() || !c.lon.isFinite()) continue
            val hours = com.radarway.app.core.OpeningHours.fromTags(c.tags) ?: continue
            val d = Geo.distanceMeters(near, LatLon(c.lat, c.lon))
            if (d <= radiusMeters && d < bestDistance) {
                bestDistance = d
                best = hours
            }
        }
        return best
    }
}
