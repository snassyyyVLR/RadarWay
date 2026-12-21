package com.radarway.app.nav

import com.radarway.app.core.LatLon
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Outcome of a merged [PlaceSearch.search] call.
 *
 * [PhotonClient] and [GeocodingClient] swallow their own network/parse failures and return an
 * empty list, so "the source failed" cannot be observed directly. PlaceSearch therefore treats an
 * empty result as a soft failure: the source is retried once, and if it is still empty it counts
 * as failed. This keeps callers able to tell a transient outage ("all sources failed") apart from
 * a non-empty result set.
 *
 * @property places ranked, de-duplicated places (empty when everything failed or nothing matched).
 * @property anySourceSucceeded true when at least one attempted source returned a non-empty list.
 * @property allSourcesFailed true when at least one source was attempted and none returned a
 *   non-empty list after its retry (false when the query is too short and no source ran).
 */
data class SearchOutcome(
    val places: List<Place>,
    val anySourceSucceeded: Boolean,
    val allSourcesFailed: Boolean,
)

/**
 * Merges the three search sources and ranks the results:
 * - [PhotonClient]: fast typeahead (towns, streets, addresses, some POIs) — always queried.
 * - [GeocodingClient]: Nominatim — queried only for queries of 3+ characters to stay within its
 *   usage policy (few calls).
 * - [OverpassPoiClient]: OSM POI coverage around [LatLon] — queried when a position is known, or
 *   along [corridor] when a route is active (within [POI_CORRIDOR_RADIUS_M] of the route).
 *
 * Sources run concurrently, each with a hard timeout per attempt. A source that returns an empty
 * list or throws/times out is retried once after [retryDelayMs]; a source that returns results on
 * the first attempt is never retried. A source that is not applicable to the query (e.g. Nominatim
 * under 3 characters, Overpass without a position or corridor) is skipped and does not count as
 * failed.
 */
class PlaceSearch(
    private val photon: PhotonClient,
    private val geocoding: GeocodingClient,
    private val poi: OverpassPoiClient = OverpassPoiClient(),
    private val retryDelayMs: Long = RETRY_DELAY_MS,
) {

    /**
     * Searches addresses, towns and POIs for [query]. When [corridor] is non-empty the Overpass
     * source searches along that route geometry instead of the 15 km circle around [near];
     * Photon and Nominatim are unchanged. Ranking still uses [near] for the distance penalty
     * (no distance bias when [near] is null). A category query without [near] and without a
     * corridor is allowed: Overpass is simply skipped.
     *
     * Worst-case duration is bounded by `2 × SOURCE_TIMEOUT_MS + retryDelayMs` because sources
     * run concurrently.
     */
    suspend fun search(
        query: String,
        near: LatLon?,
        limit: Int = 12,
        corridor: List<LatLon>? = null
    ): SearchOutcome {
        val text = query.trim()
        if (text.length < 2 || limit <= 0) {
            return SearchOutcome(emptyList(), anySourceSucceeded = false, allSourcesFailed = false)
        }
        val nearPoint = near
        val corridorPoints = corridor?.filter {
            it.lat.isFinite() && it.lon.isFinite() && it.lat in -90.0..90.0 && it.lon in -180.0..180.0
        }.orEmpty()
        return coroutineScope {
            val photonResults = async {
                querySource { photon.search(text, nearPoint, PHOTON_LIMIT) }
            }
            val geocodingResults = async {
                if (text.length >= NOMINATIM_MIN_QUERY) {
                    querySource { geocoding.search(text, NOMINATIM_LIMIT) }
                } else {
                    SourceResult(attempted = false, places = emptyList())
                }
            }
            val poiResults = async {
                when {
                    corridorPoints.isNotEmpty() ->
                        querySource { poi.searchAlong(text, corridorPoints, POI_CORRIDOR_RADIUS_M, POI_LIMIT) }
                    nearPoint != null && nearPoint.lat.isFinite() && nearPoint.lon.isFinite() ->
                        querySource { poi.search(text, nearPoint, POI_RADIUS_M, POI_LIMIT) }
                    else -> SourceResult(attempted = false, places = emptyList())
                }
            }
            val outcomes = listOf(photonResults.await(), geocodingResults.await(), poiResults.await())
            val attempted = outcomes.filter { it.attempted }
            val anySucceeded = attempted.any { it.places.isNotEmpty() }
            val all = outcomes.flatMap { it.places }
            SearchOutcome(
                places = PlaceRanking.rank(text, nearPoint, all, limit),
                anySourceSucceeded = anySucceeded,
                allSourcesFailed = attempted.isNotEmpty() && !anySucceeded
            )
        }
    }

    /**
     * Runs one source with the retry policy: a non-empty first result is final; an empty, failed
     * or timed-out first attempt is retried once after [retryDelayMs]. A source that is still
     * empty after the retry is returned as attempted-with-no-places (counted as failed).
     */
    private suspend fun querySource(block: suspend () -> List<Place>): SourceResult {
        val first = attemptSource(block)
        if (first.isNotEmpty()) return SourceResult(attempted = true, places = first)
        if (retryDelayMs > 0L) delay(retryDelayMs)
        val second = attemptSource(block)
        return SourceResult(attempted = true, places = second)
    }

    /** One bounded attempt; a thrown exception or timeout is reported as an empty list. */
    private suspend fun attemptSource(block: suspend () -> List<Place>): List<Place> = try {
        withTimeoutOrNull(SOURCE_TIMEOUT_MS) { block() } ?: emptyList()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    private data class SourceResult(val attempted: Boolean, val places: List<Place>)

    companion object {
        const val SOURCE_TIMEOUT_MS = 6_000L
        const val RETRY_DELAY_MS = 350L
        const val NOMINATIM_MIN_QUERY = 3
        const val PHOTON_LIMIT = 15
        const val NOMINATIM_LIMIT = 8
        const val POI_RADIUS_M = 15_000
        const val POI_CORRIDOR_RADIUS_M = 2_000
        const val POI_LIMIT = 30
    }
}
