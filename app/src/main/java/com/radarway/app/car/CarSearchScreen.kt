package com.radarway.app.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.radarway.app.core.LatLon
import com.radarway.app.data.RecentPlacesStore
import com.radarway.app.drive.DriveEngine
import com.radarway.app.nav.Place
import com.radarway.app.nav.PlaceSearch
import com.radarway.app.ui.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * In-car destination search ([SearchTemplate]). Typing (parked) or voice goes through the same
 * [PlaceSearch] as the phone — offline POI index for category terms, Photon/Nominatim for names
 * and addresses — biased to the current position.
 *
 * With fewer than 2 characters the list shows quick destinations (Home, Work, recents). Picking a
 * row calls [onPick] and pops back to the navigation screen, which routes and starts navigation.
 */
class CarSearchScreen(
    carContext: CarContext,
    private val engine: DriveEngine,
    private val onPick: (Place) -> Unit
) : Screen(carContext) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val placeSearch = PlaceSearch(engine.photon, engine.geocoding, engine.poiIndex)

    private var query: String = ""
    private var results: List<Place> = emptyList()
    private var quick: List<Place> = emptyList()
    private var searching = false
    private var job: Job? = null

    private val callback = object : SearchTemplate.SearchCallback {
        override fun onSearchTextChanged(searchText: String) {
            onQuery(searchText, debounceMs = DEBOUNCE_MS)
        }

        override fun onSearchSubmitted(searchText: String) {
            onQuery(searchText, debounceMs = 0L)
        }
    }

    init {
        val store = RecentPlacesStore(carContext.applicationContext)
        scope.launch {
            combine(store.recents, store.home, store.work) { recents, home, work ->
                listOfNotNull(home, work) + recents
            }.collect { places ->
                quick = places
                    .filter { it.lat.isFinite() && it.lon.isFinite() }
                    .distinctBy { "${it.name}|${it.lat}|${it.lon}" }
                    .take(MAX_QUICK)
                invalidate()
            }
        }
        lifecycle.addObserver(object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_DESTROY) {
                    job?.cancel()
                    scope.cancel()
                }
            }
        })
    }

    private fun onQuery(raw: String, debounceMs: Long) {
        query = raw
        job?.cancel()
        val text = raw.trim()
        if (text.length < 2) {
            results = emptyList()
            searching = false
            invalidate()
            return
        }
        job = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            if (query.trim() != text) return@launch
            searching = true
            invalidate()
            val near = engine.location.value?.let { LatLon(it.lat, it.lon) }
            val outcome = try {
                placeSearch.search(text, near, SEARCH_LIMIT)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (query.trim() != text) return@launch
            results = outcome?.places.orEmpty()
            searching = false
            invalidate()
        }
    }

    override fun onGetTemplate(): Template = try {
        buildTemplate()
    } catch (t: Throwable) {
        // Same safety net as the root screen: never hand the host a failure response.
        android.util.Log.e(TAG, "search template failed", t)
        MessageTemplate.Builder(UiText.t("Search unavailable", "Recherche indisponible"))
            .setHeader(Header.Builder().setTitle(UiText.t("Search", "Rechercher")).build())
            .addAction(Action.BACK)
            .build()
    }

    private fun buildTemplate(): Template {
        val trimmed = query.trim()
        val items = if (trimmed.length < 2) quick else results
        val list = ItemList.Builder()
        for (place in items) {
            val row = Row.Builder()
                .setTitle(place.name)
                .setOnClickListener {
                    onPick(place)
                    screenManager.pop()
                }
            if (place.displayName.isNotBlank() && place.displayName != place.name) {
                row.addText(place.displayName)
            }
            list.addItem(row.build())
        }
        if (items.isEmpty()) {
            list.setNoItemsMessage(
                when {
                    trimmed.length < 2 -> UiText.t("Type or say a destination", "Saisissez ou dictez une destination")
                    searching -> UiText.t("Searching…", "Recherche…")
                    else -> UiText.t("No result for \"$trimmed\"", "Aucun résultat pour « $trimmed »")
                }
            )
        }
        val builder = SearchTemplate.Builder(callback)
            .setSearchHint(UiText.t("Search address or place", "Rechercher une adresse ou un lieu"))
            .setInitialSearchText(query)
            .setShowKeyboardByDefault(false)
            .setHeaderAction(Action.BACK)
        // SearchTemplate.Builder.build() rejects setLoading(true) together with an item list
        // ("Template is in a loading state but a list is set"): only one of the two may be set.
        if (searching && items.isEmpty()) {
            builder.setLoading(true)
        } else {
            builder.setItemList(list.build())
        }
        return builder.build()
    }

    private companion object {
        const val TAG = "RadarWayCar"
        const val DEBOUNCE_MS = 350L
        const val SEARCH_LIMIT = 10
        const val MAX_QUICK = 6
    }
}
