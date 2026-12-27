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
 * Network clients ([PhotonClient], [GeocodingClient]) swallow their own network/parse failures and
 * return an empty list, so "the source failed" cannot be observed directly. PlaceSearch therefore
 * treats an empty remote result as a soft failure: the source is retried once, and if it is still
 * empty it counts as failed. This keeps callers able to tell a transient outage ("all sources
 * failed") apart from a non-empty result set. The local [PoiIndex] is different: when it answers a
 * category query — even with zero places — a source did succeed.
 *
 * @property places ranked, de-duplicated places (empty when everything failed or nothing matched).
 * @property anySourceSucceeded true when at least one attempted source returned a non-empty list,
 *   or the on-device index answered a category query.
 * @property allSourcesFailed true when at least one remote source was attempted and none returned a
 *   non-empty list after its retry and the local index was not queried (false when the query is
 *   too short and no source ran).
 */
data class SearchOutcome(
    val places: List<Place>,
    val anySourceSucceeded: Boolean,
    val allSourcesFailed: Boolean,
)

/**
 * Routes each query through [IntentRouter] and merges the sources that can answer it
 * (design: docs/search-architecture.md §2.2):
 *
 * - **Category query with the on-device index installed** ([SearchIntent.Category] and
 *   [PoiIndex.status] available): the [PoiIndex] answers it, no network call — except one Photon
 *   lookup when the query carries a location hint ("pharmacie près de Sens").
 * - **Everything else** (named places, addresses, brands, or a category without an index): the
 *   remote path — [PhotonClient] always, [GeocodingClient] (Nominatim) for queries of 3+
 *   characters. Photon adds an `osm_tag` filter itself for category terms, so a category search
 *   without the index still degrades gracefully.
 *
 * Sources run concurrently, each with a hard timeout per attempt. A remote source that returns an
 * empty list or throws/times out is retried once after [retryDelayMs]; a source that returns
 * results on the first attempt is never retried. No live Overpass call is made from the search
 * path (the offline index replaced it).
 */
class PlaceSearch(
    private val photon: PhotonClient,
    private val geocoding: GeocodingClient,
    private val index: PoiIndex = NoPoiIndex,
    private val retryDelayMs: Long = RETRY_DELAY_MS,
) {

    /**
     * Searches addresses, towns and POIs for [query]. When [corridor] is non-empty a category
     * query searches along that route geometry instead of the 15 km circle around [near];
     * Photon and Nominatim are unchanged. Ranking still uses [near] for the distance penalty
     * (no distance bias when [near] is null).
     *
     * Worst-case duration is bounded by `2 × SOURCE_TIMEOUT_MS + retryDelayMs` because remote
     * sources run concurrently.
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
        val nearPoint = near?.takeIf { it.lat.isFinite() && it.lon.isFinite() && it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
        val corridorPoints = corridor?.filter {
            it.lat.isFinite() && it.lon.isFinite() && it.lat in -90.0..90.0 && it.lon in -180.0..180.0
        }.orEmpty()
        val intent = IntentRouter.route(text)
        if (intent is SearchIntent.Category && index.status().available) {
            return searchIndex(text, intent, nearPoint, corridorPoints, limit)
        }
        return searchRemote(text, nearPoint, limit)
    }

    /**
     * Category query answered by the on-device index: distance filter and ordering happen inside
     * the index; [PlaceRanking.rank] keeps the display ordering consistent with the remote path.
     * A residual name filter that matches nothing is dropped once (the category alone still
     * answers). An index call that throws (corrupt database, SQLite build without the R*Tree
     * module, I/O error…) counts as "no places" and the search falls back to Photon instead of
     * surfacing the SQL error. When nothing answers, one Photon call is tried as a last resort.
     */
    private suspend fun searchIndex(
        text: String,
        intent: SearchIntent.Category,
        near: LatLon?,
        corridor: List<LatLon>,
        limit: Int
    ): SearchOutcome = coroutineScope {
        val center = centerFor(intent.locationHint, near)
        val ids = intent.categoryIds
        val cap = if (corridor.isNotEmpty()) POI_INDEX_CORRIDOR_LIMIT else POI_INDEX_LIMIT
        var queried = false
        var places: List<Place> = when {
            corridor.isNotEmpty() -> {
                val answer = indexQuery {
                    index.queryCategoryAlong(ids, corridor, POI_CORRIDOR_RADIUS_M.toDouble(), intent.nameFilter, cap)
                }
                queried = !answer.failed
                answer.places
            }
            center != null -> {
                val answer = indexQuery {
                    index.queryCategory(ids, center, POI_RADIUS_M.toDouble(), intent.nameFilter, cap)
                }
                queried = !answer.failed
                answer.places
            }
            else -> emptyList()
        }
        if (places.isEmpty() && queried && intent.nameFilter != null) {
            places = when {
                corridor.isNotEmpty() -> indexQuery {
                    index.queryCategoryAlong(ids, corridor, POI_CORRIDOR_RADIUS_M.toDouble(), null, cap)
                }.places
                center != null -> indexQuery {
                    index.queryCategory(ids, center, POI_RADIUS_M.toDouble(), null, cap)
                }.places
                else -> emptyList()
            }
        }
        if (places.isNotEmpty()) {
            return@coroutineScope SearchOutcome(
                places = PlaceRanking.rank(text, near, places, limit),
                anySourceSucceeded = true,
                allSourcesFailed = false
            )
        }
        val remote = querySource { photon.search(text, near, PHOTON_LIMIT) }
        SearchOutcome(
            places = PlaceRanking.rank(text, near, remote.places, limit),
            anySourceSucceeded = queried || remote.places.isNotEmpty(),
            allSourcesFailed = !queried && remote.attempted && remote.places.isEmpty()
        )
    }

    /** Outcome of one index call: [failed] true when the index threw instead of answering. */
    private class IndexAnswer(val places: List<Place>, val failed: Boolean)

    /**
     * Runs one on-device index call; an exception (SQLite error, corrupt file…) becomes an
     * empty, failed answer so the remote fallback still runs. Cancellation is rethrown.
     */
    private suspend fun indexQuery(block: suspend () -> List<Place>): IndexAnswer = try {
        IndexAnswer(block(), failed = false)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        IndexAnswer(emptyList(), failed = true)
    }

    /**
     * Centre of a category query: the place named by the query's location hint (one Photon lookup,
     * no retry), else the current position. Null when neither is available — the index cannot do a
     * radius query without a centre.
     */
    private suspend fun centerFor(locationHint: String?, near: LatLon?): LatLon? {
        if (locationHint.isNullOrBlank()) return near
        val hit = attemptSource { photon.search(locationHint, near, 1) }.firstOrNull()
        if (hit != null && hit.lat.isFinite() && hit.lon.isFinite()) return LatLon(hit.lat, hit.lon)
        return near
    }

    /** Named/address path (and category queries without an index): Photon + Nominatim. */
    private suspend fun searchRemote(
        text: String,
        near: LatLon?,
        limit: Int
    ): SearchOutcome = coroutineScope {
        val photonResults = async {
            querySource { photon.search(text, near, PHOTON_LIMIT) }
        }
        val geocodingResults = async {
            if (text.length >= NOMINATIM_MIN_QUERY) {
                querySource { geocoding.search(text, NOMINATIM_LIMIT) }
            } else {
                SourceResult(attempted = false, places = emptyList())
            }
        }
        val outcomes = listOf(photonResults.await(), geocodingResults.await())
        val attempted = outcomes.filter { it.attempted }
        val anySucceeded = attempted.any { it.places.isNotEmpty() }
        val all = outcomes.flatMap { it.places }
        SearchOutcome(
            places = PlaceRanking.rank(text, near, all, limit),
            anySourceSucceeded = anySucceeded,
            allSourcesFailed = attempted.isNotEmpty() && !anySucceeded
        )
    }

    /**
     * Runs one remote source with the retry policy: a non-empty first result is final; an empty,
     * failed or timed-out first attempt is retried once after [retryDelayMs]. A source that is
     * still empty after the retry is returned as attempted-with-no-places (counted as failed).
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

        /** SQL candidate caps pushed into the index query before the exact distance filter. */
        const val POI_INDEX_LIMIT = 400
        const val POI_INDEX_CORRIDOR_LIMIT = 800
    }
}
