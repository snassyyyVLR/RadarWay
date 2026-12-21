package com.radarway.app.nav

import com.radarway.app.core.LatLon
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Merges the three search sources and ranks the results:
 * - [PhotonClient]: fast typeahead (towns, streets, addresses, some POIs) — always queried.
 * - [GeocodingClient]: Nominatim — queried only for queries of 3+ characters to stay within its
 *   usage policy (few calls).
 * - [OverpassPoiClient]: OSM POI coverage around [LatLon] — queried when a position is known, or
 *   along [corridor] when a route is active (within [POI_CORRIDOR_RADIUS_M] of the route).
 *
 * Sources run concurrently, each with a hard timeout, and any failure is treated as "no result"
 * from that source. Returns an empty list when everything failed.
 */
class PlaceSearch(
    private val photon: PhotonClient,
    private val geocoding: GeocodingClient,
    private val poi: OverpassPoiClient = OverpassPoiClient(),
) {

    /**
     * Searches addresses, towns and POIs for [query]. When [corridor] is non-empty the Overpass
     * source searches along that route geometry instead of the 15 km circle around [near];
     * Photon and Nominatim are unchanged. Ranking still uses [near] for the distance penalty
     * (no distance bias when [near] is null). A category query without [near] and without a
     * corridor is allowed: Overpass is simply skipped.
     */
    suspend fun search(
        query: String,
        near: LatLon?,
        limit: Int = 12,
        corridor: List<LatLon>? = null
    ): List<Place> {
        val text = query.trim()
        if (text.length < 2 || limit <= 0) return emptyList()
        val nearPoint = near
        val corridorPoints = corridor?.filter {
            it.lat.isFinite() && it.lon.isFinite() && it.lat in -90.0..90.0 && it.lon in -180.0..180.0
        }.orEmpty()
        return coroutineScope {
            val photonResults = async { safeCall { photon.search(text, nearPoint, PHOTON_LIMIT) } }
            val geocodingResults = async {
                if (text.length >= NOMINATIM_MIN_QUERY) {
                    safeCall { geocoding.search(text, NOMINATIM_LIMIT) }
                } else {
                    emptyList()
                }
            }
            val poiResults = async {
                when {
                    corridorPoints.isNotEmpty() ->
                        safeCall { poi.searchAlong(text, corridorPoints, POI_CORRIDOR_RADIUS_M, POI_LIMIT) }
                    nearPoint != null && nearPoint.lat.isFinite() && nearPoint.lon.isFinite() ->
                        safeCall { poi.search(text, nearPoint, POI_RADIUS_M, POI_LIMIT) }
                    else -> emptyList()
                }
            }
            val all = photonResults.await() + geocodingResults.await() + poiResults.await()
            PlaceRanking.rank(text, nearPoint, all, limit)
        }
    }

    private suspend fun safeCall(block: suspend () -> List<Place>): List<Place> = try {
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) { block() } ?: emptyList()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    companion object {
        const val SOURCE_TIMEOUT_MS = 6_000L
        const val NOMINATIM_MIN_QUERY = 3
        const val PHOTON_LIMIT = 15
        const val NOMINATIM_LIMIT = 8
        const val POI_RADIUS_M = 15_000
        const val POI_CORRIDOR_RADIUS_M = 2_000
        const val POI_LIMIT = 30
    }
}
