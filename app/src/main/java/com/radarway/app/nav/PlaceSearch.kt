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
 * - [OverpassPoiClient]: OSM POI coverage around [LatLon] — queried when a position is known.
 *
 * Sources run concurrently, each with a hard timeout, and any failure is treated as "no result"
 * from that source. Returns an empty list when everything failed.
 */
class PlaceSearch(
    private val photon: PhotonClient,
    private val geocoding: GeocodingClient,
    private val poi: OverpassPoiClient = OverpassPoiClient(),
) {

    suspend fun search(query: String, near: LatLon?, limit: Int = 12): List<Place> {
        val text = query.trim()
        if (text.length < 2 || limit <= 0) return emptyList()
        return coroutineScope {
            val photonResults = async { safeCall { photon.search(text, near, PHOTON_LIMIT) } }
            val geocodingResults = async {
                if (text.length >= NOMINATIM_MIN_QUERY) {
                    safeCall { geocoding.search(text, NOMINATIM_LIMIT) }
                } else {
                    emptyList()
                }
            }
            val poiResults = async {
                if (near != null && near.lat.isFinite() && near.lon.isFinite()) {
                    safeCall { poi.search(text, near, POI_RADIUS_M, POI_LIMIT) }
                } else {
                    emptyList()
                }
            }
            val all = photonResults.await() + geocodingResults.await() + poiResults.await()
            PlaceRanking.rank(text, near, all, limit)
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
        const val POI_LIMIT = 30
    }
}
