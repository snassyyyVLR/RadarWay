package com.radarway.app.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.radarway.app.core.LatLon
import com.radarway.app.nav.PoiIndex
import com.radarway.app.nav.PoiIndexQueries
import com.radarway.app.nav.PoiIndexStatus
import com.radarway.app.nav.Place
import com.radarway.app.nav.SearchText
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Read-only on-device [PoiIndex] backed by the SQLite file built by
 * `tools/search-index/build_poi_index.py` (schema v1, see docs/search-architecture.md §3).
 *
 * Framework `SQLiteDatabase` only (no Room): the file is opened `OPEN_READONLY`, its
 * `PRAGMA user_version` and `meta.schema_version` must both equal [SCHEMA_VERSION]. Any problem
 * (missing file, wrong schema, unreadable rows) makes [open] return null so callers fall back to
 * [com.radarway.app.nav.NoPoiIndex] and the legacy search path.
 *
 * All SQL text and bind orders come from [PoiIndexQueries] (placeholders only); exact distance
 * filtering, de-duplication and ordering are done in Kotlin on the SQL candidates. One [Mutex]
 * serialises access because the corridor query uses a per-connection TEMP table.
 */
class SqlitePoiIndex private constructor(
    private val db: SQLiteDatabase,
    private val codeToId: Map<String, Int>,
    private val labelOf: Map<String, String>,
    private val statusInfo: PoiIndexStatus,
    private val useRTree: Boolean
) : PoiIndex {

    private val lock = Mutex()

    override fun status(): PoiIndexStatus = statusInfo

    override suspend fun queryCategory(
        categoryIds: List<String>,
        near: LatLon,
        radiusMeters: Double,
        nameFilter: String?,
        limit: Int
    ): List<Place> = withContext(Dispatchers.IO) {
        val ids = rowIds(categoryIds)
        if (ids.isEmpty() || limit <= 0 || !near.lat.isFinite() || !near.lon.isFinite()) {
            return@withContext emptyList()
        }
        val box = PoiIndexQueries.bboxAround(near, radiusMeters)
        val rows = queryCandidates(ids, box, nameFilter, limit)
        val places = rows.map { placeOf(it, labelOf[categoryIds.first()]) }
        PoiIndexQueries.dedupeAndSort(
            PoiIndexQueries.withinRadius(places, near, radiusMeters), limit, near
        )
    }

    override suspend fun queryCategoryAlong(
        categoryIds: List<String>,
        corridor: List<LatLon>,
        radiusMeters: Double,
        nameFilter: String?,
        limit: Int
    ): List<Place> = withContext(Dispatchers.IO) {
        val ids = rowIds(categoryIds)
        val boxes = if (ids.isEmpty()) emptyList() else PoiIndexQueries.corridorBoxes(corridor, radiusMeters)
        if (ids.isEmpty() || boxes.isEmpty() || limit <= 0) return@withContext emptyList()
        val rows = lock.withLock {
            db.beginTransactionNonExclusive()
            try {
                db.execSQL(PoiIndexQueries.SQL_CREATE_TEMP_ROUTE_BOXES)
                db.execSQL(PoiIndexQueries.SQL_CLEAR_TEMP_ROUTE_BOXES)
                for (b in boxes) {
                    db.execSQL(
                        PoiIndexQueries.SQL_INSERT_TEMP_ROUTE_BOX,
                        arrayOf(b.minLat.toString(), b.maxLat.toString(), b.minLon.toString(), b.maxLon.toString())
                    )
                }
                val args = ArrayList<String>()
                for (id in ids) args += id.toString()
                val filter = folder(nameFilter)
                if (filter != null) args += PoiIndexQueries.likePattern(filter)
                args += limit.toString()
                val sql = if (useRTree) {
                    PoiIndexQueries.categoryAlongSql(ids.size, filter != null)
                } else {
                    // SQLite without the R*Tree module cannot even compile a query naming the
                    // pois_rtree virtual table: join the boxes against pois directly.
                    PoiIndexQueries.categoryAlongBboxSql(ids.size, filter != null)
                }
                val out = ArrayList<Row>()
                db.rawQuery(sql, args.toTypedArray())
                    .use { c -> while (c.moveToNext()) out += readRow(c) }
                db.setTransactionSuccessful()
                out
            } finally {
                db.endTransaction()
            }
        }
        val places = rows.map { placeOf(it, labelOf[categoryIds.first()]) }
        PoiIndexQueries.dedupeAndSortAlong(
            PoiIndexQueries.withinCorridor(places, corridor, radiusMeters), corridor, limit
        )
    }

    override suspend fun searchByName(
        text: String,
        near: LatLon,
        radiusMeters: Double,
        limit: Int
    ): List<Place> = withContext(Dispatchers.IO) {
        val needle = folder(text)
        if (needle == null || limit <= 0 || !near.lat.isFinite() || !near.lon.isFinite()) {
            return@withContext emptyList()
        }
        val box = PoiIndexQueries.bboxAround(near, radiusMeters)
        val args = arrayOf(
            box.minLat.toString(), box.maxLat.toString(),
            box.minLon.toString(), box.maxLon.toString(),
            PoiIndexQueries.likePattern(needle), limit.toString()
        )
        val rows = lock.withLock {
            val sql = if (useRTree) {
                PoiIndexQueries.searchByNameSql()
            } else {
                PoiIndexQueries.SQL_SEARCH_BY_NAME_BBOX
            }
            db.rawQuery(sql, args).use { c ->
                val out = ArrayList<Row>()
                while (c.moveToNext()) out += readRow(c)
                out
            }
        }
        val places = rows.map { placeOf(it, null) }
        PoiIndexQueries.dedupeAndSort(
            PoiIndexQueries.withinRadius(places, near, radiusMeters), limit, near
        )
    }

    /** Releases the database; safe to call more than once. */
    fun close() {
        runCatching { db.close() }
    }

    override suspend fun openingHoursNear(near: LatLon, radiusMeters: Double): String? =
        withContext(Dispatchers.IO) {
            if (!near.lat.isFinite() || !near.lon.isFinite() ||
                !radiusMeters.isFinite() || radiusMeters <= 0.0
            ) {
                return@withContext null
            }
            val box = PoiIndexQueries.bboxAround(near, radiusMeters)
            val args = arrayOf(
                box.minLat.toString(), box.maxLat.toString(),
                box.minLon.toString(), box.maxLon.toString(),
                OPENING_HOURS_CANDIDATES.toString()
            )
            val sql = if (useRTree) {
                PoiIndexQueries.SQL_OPENING_HOURS_NEAR_RTREE
            } else {
                PoiIndexQueries.SQL_OPENING_HOURS_NEAR
            }
            val candidates = lock.withLock {
                db.rawQuery(sql, args).use { c ->
                    val out = ArrayList<PoiIndexQueries.OpeningHoursCandidate>()
                    while (c.moveToNext()) {
                        out += PoiIndexQueries.OpeningHoursCandidate(
                            lat = c.getDouble(0),
                            lon = c.getDouble(1),
                            tags = c.getString(2) ?: ""
                        )
                    }
                    out
                }
            }
            PoiIndexQueries.nearestOpeningHours(candidates, near, radiusMeters)
        }

    // -- internals --------------------------------------------------------------------------------

    private data class Row(
        val name: String,
        val brand: String,
        val operator: String,
        val address: String,
        val lat: Double,
        val lon: Double,
        val tags: String
    )

    private fun readRow(c: Cursor): Row = Row(
        name = c.getString(PoiIndexQueries.COL_NAME) ?: "",
        brand = c.getString(PoiIndexQueries.COL_BRAND) ?: "",
        operator = c.getString(PoiIndexQueries.COL_OPERATOR) ?: "",
        address = c.getString(PoiIndexQueries.COL_ADDRESS) ?: "",
        lat = c.getDouble(PoiIndexQueries.COL_LAT),
        lon = c.getDouble(PoiIndexQueries.COL_LON),
        tags = c.getString(PoiIndexQueries.COL_TAGS) ?: ""
    )

    private fun placeOf(row: Row, categoryLabel: String?): Place = PoiIndexQueries.placeFromRow(
        name = row.name,
        brand = row.brand,
        operator = row.operator,
        address = row.address,
        lat = row.lat,
        lon = row.lon,
        categoryLabel = categoryLabel,
        tagsJson = row.tags
    )

    private fun rowIds(categoryIds: List<String>): List<Int> =
        categoryIds.mapNotNull { codeToId[it] }.distinct()

    private fun folder(text: String?): String? =
        text?.let { SearchText.normalize(it) }?.takeIf { it.isNotEmpty() }

    private suspend fun queryCandidates(
        ids: List<Int>,
        box: com.radarway.app.nav.BBox,
        nameFilter: String?,
        limit: Int
    ): List<Row> {
        val filter = folder(nameFilter)
        val args = ArrayList<String>(ids.size + 6)
        for (id in ids) args += id.toString()
        args += box.minLat.toString()
        args += box.maxLat.toString()
        args += box.minLon.toString()
        args += box.maxLon.toString()
        if (filter != null) args += PoiIndexQueries.likePattern(filter)
        args += limit.toString()
        val sql = if (useRTree) {
            PoiIndexQueries.categoryRadiusSql(ids.size, filter != null)
        } else {
            PoiIndexQueries.categoryBboxSql(ids.size, filter != null)
        }
        return lock.withLock {
            db.rawQuery(sql, args.toTypedArray()).use { c ->
                val out = ArrayList<Row>()
                while (c.moveToNext()) out += readRow(c)
                out
            }
        }
    }

    companion object {
        /** Schema version this reader understands (`PRAGMA user_version` and `meta.schema_version`). */
        const val SCHEMA_VERSION = 1

        /** Default location under the app's files dir: `files/poi/poi-index.db`. */
        const val DB_RELATIVE_PATH = "poi/poi-index.db"

        /** Rows kept from [PoiIndexQueries.SQL_OPENING_HOURS_NEAR_RTREE] before the nearest is chosen. */
        const val OPENING_HOURS_CANDIDATES = 24

        /**
         * Opens [file] read-only and validates it: `PRAGMA user_version == SCHEMA_VERSION`,
         * `meta.schema_version == "1"`, a non-empty `categories` table. Returns null (never throws)
         * when the file is missing, unreadable or from another schema, so callers can use
         * [com.radarway.app.nav.NoPoiIndex].
         */
        fun open(file: File): SqlitePoiIndex? {
            if (!file.isFile || file.length() <= 0L) return null
            val db = try {
                SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            } catch (_: Exception) {
                return null
            }
            return try {
                if (db.version != SCHEMA_VERSION) {
                    runCatching { db.close() }
                    return null
                }
                val meta = readMeta(db)
                if (meta["schema_version"] != SCHEMA_VERSION.toString()) {
                    runCatching { db.close() }
                    return null
                }
                val codes = LinkedHashMap<String, Int>()
                val labels = LinkedHashMap<String, String>()
                db.rawQuery("SELECT id, code, label_fr FROM categories ORDER BY id", null).use { c ->
                    while (c.moveToNext()) {
                        val code = c.getString(1) ?: continue
                        codes[code] = c.getInt(0)
                        labels[code] = c.getString(2) ?: code
                    }
                }
                if (codes.isEmpty()) {
                    runCatching { db.close() }
                    return null
                }
                val status = PoiIndexStatus(
                    available = true,
                    dataDate = meta["data_date"],
                    poiCount = meta["poi_count"]?.toIntOrNull() ?: 0,
                    source = meta["source"]
                )
                SqlitePoiIndex(db, codes, labels, status, probeRTree(db))
            } catch (_: Exception) {
                runCatching { db.close() }
                null
            }
        }

        private fun readMeta(db: SQLiteDatabase): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            db.rawQuery("SELECT key, value FROM meta", null).use { c ->
                while (c.moveToNext()) {
                    val k = c.getString(0) ?: continue
                    out[k] = c.getString(1) ?: ""
                }
            }
            return out
        }

        /** R*Tree is compiled into Android's SQLite, but probe instead of assuming (old ROMs). */
        private fun probeRTree(db: SQLiteDatabase): Boolean = try {
            db.rawQuery("SELECT id FROM pois_rtree LIMIT 1", null).use { it.moveToFirst() }
            true
        } catch (_: Exception) {
            false
        }
    }
}
