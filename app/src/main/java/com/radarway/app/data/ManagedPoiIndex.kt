package com.radarway.app.data

import com.radarway.app.core.LatLon
import com.radarway.app.nav.NoPoiIndex
import com.radarway.app.nav.PoiIndex
import com.radarway.app.nav.PoiIndexStatus
import com.radarway.app.nav.Place
import java.io.File

/**
 * [PoiIndex] that follows the database file on disk: it opens [SqlitePoiIndex] lazily and
 * re-opens it when the file changes (download, update or delete by [PoiIndexManager]). While no
 * valid database exists it behaves like [NoPoiIndex] — empty results, `available = false`.
 *
 * The open is guarded by the file's size + modification time, so repeated [status] calls (every
 * search) do not re-read the database.
 */
class ManagedPoiIndex(private val file: File) : PoiIndex {

    @Volatile
    private var opened: SqlitePoiIndex? = null

    @Volatile
    private var openedStamp: String = ""

    @Synchronized
    private fun current(): SqlitePoiIndex? {
        val stamp = stampOf(file)
        val cached = opened
        if (cached != null && stamp == openedStamp) return cached
        runCatching { cached?.close() }
        val fresh = if (stamp.isEmpty()) null else SqlitePoiIndex.open(file)
        opened = fresh
        openedStamp = stamp
        return fresh
    }

    private fun stampOf(f: File): String =
        if (f.isFile) "${f.length()}:${f.lastModified()}" else ""

    override fun status(): PoiIndexStatus = current()?.status() ?: PoiIndexStatus()

    override suspend fun queryCategory(
        categoryIds: List<String>,
        near: LatLon,
        radiusMeters: Double,
        nameFilter: String?,
        limit: Int
    ): List<Place> = current()?.queryCategory(categoryIds, near, radiusMeters, nameFilter, limit) ?: emptyList()

    override suspend fun queryCategoryAlong(
        categoryIds: List<String>,
        corridor: List<LatLon>,
        radiusMeters: Double,
        nameFilter: String?,
        limit: Int
    ): List<Place> = current()?.queryCategoryAlong(categoryIds, corridor, radiusMeters, nameFilter, limit)
        ?: emptyList()

    override suspend fun searchByName(
        text: String,
        near: LatLon,
        radiusMeters: Double,
        limit: Int
    ): List<Place> = current()?.searchByName(text, near, radiusMeters, limit) ?: emptyList()

    override suspend fun openingHoursNear(near: LatLon, radiusMeters: Double): String? =
        current()?.openingHoursNear(near, radiusMeters)

    /** Forgets the cached handle (the next call re-opens the file). */
    @Synchronized
    fun invalidate() {
        runCatching { opened?.close() }
        opened = null
        openedStamp = ""
    }
}

/** Convenience: a [ManagedPoiIndex] over the standard database location under [filesDir]. */
fun managedPoiIndex(filesDir: File): ManagedPoiIndex =
    ManagedPoiIndex(File(filesDir, SqlitePoiIndex.DB_RELATIVE_PATH))
