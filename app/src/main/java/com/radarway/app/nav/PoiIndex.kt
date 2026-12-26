package com.radarway.app.nav

import com.radarway.app.core.LatLon

/** Availability + provenance of the on-device POI index. */
data class PoiIndexStatus(
    val available: Boolean = false,
    val dataDate: String? = null,
    val poiCount: Int = 0,
    val source: String? = null
)

/**
 * Local spatial index of French POIs (fuel, charging, pharmacy, parking, …) queried by category
 * around a point or along a route corridor. [queryCategory] etc. return [Place] values
 * (PlaceKind.POI) sorted by distance from the query centre.
 *
 * All functions are pure contracts: implementations decide where the data lives (SQLite file on
 * device), callers only see [Place] results. A missing/unusable index is represented by
 * [NoPoiIndex] (empty results, [PoiIndexStatus.available] false) so callers never need null
 * checks.
 */
interface PoiIndex {

    /**
     * Returns POIs belonging to any of [categoryIds] within [radiusMeters] of [near], nearest
     * first, capped at [limit]. When [nameFilter] is non-null only POIs whose folded
     * name/brand/operator/address text contains it are returned (the caller passes already
     * normalized text, see [SearchText.normalize]).
     */
    suspend fun queryCategory(
        categoryIds: List<String>,
        near: LatLon,
        radiusMeters: Double,
        nameFilter: String? = null,
        limit: Int = 400
    ): List<Place>

    /**
     * Returns POIs belonging to any of [categoryIds] within [radiusMeters] of the route polyline
     * [corridor], nearest to the route first, capped at [limit]. [nameFilter] behaves as in
     * [queryCategory].
     */
    suspend fun queryCategoryAlong(
        categoryIds: List<String>,
        corridor: List<LatLon>,
        radiusMeters: Double,
        nameFilter: String? = null,
        limit: Int = 800
    ): List<Place>

    /**
     * Free-text search on folded name/brand/operator/address within [radiusMeters] of [near],
     * nearest first, capped at [limit]. [text] is matched as a substring.
     */
    suspend fun searchByName(
        text: String,
        near: LatLon,
        radiusMeters: Double,
        limit: Int = 50
    ): List<Place>

    /**
     * Raw OSM `opening_hours` of the nearest indexed POI within [radiusMeters] of [near], or
     * null when the index is unavailable, nothing sits that close, or the POI carries no usable
     * tag. The remote geocoders (Photon, Nominatim) do not ship opening hours, so search results
     * and the destination card read them from here.
     */
    suspend fun openingHoursNear(near: LatLon, radiusMeters: Double): String? = null

    /** Current index availability and provenance (never suspends; cheap to call from the UI). */
    fun status(): PoiIndexStatus
}

/** Placeholder used until an index file exists: every query returns empty and status is unavailable. */
object NoPoiIndex : PoiIndex {

    override suspend fun queryCategory(
        categoryIds: List<String>,
        near: LatLon,
        radiusMeters: Double,
        nameFilter: String?,
        limit: Int
    ): List<Place> = emptyList()

    override suspend fun queryCategoryAlong(
        categoryIds: List<String>,
        corridor: List<LatLon>,
        radiusMeters: Double,
        nameFilter: String?,
        limit: Int
    ): List<Place> = emptyList()

    override suspend fun searchByName(
        text: String,
        near: LatLon,
        radiusMeters: Double,
        limit: Int
    ): List<Place> = emptyList()

    override fun status(): PoiIndexStatus = PoiIndexStatus()
}
