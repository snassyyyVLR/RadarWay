package com.radarway.app.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.radarway.app.core.CarEnergy
import com.radarway.app.core.FuelPrices
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.drive.DriveEngine
import com.radarway.app.nav.RouteOption
import com.radarway.app.ui.UiText
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Fuel prices before a navigation starts — the car counterpart of the phone's pre-start fuel
 * dialog: the cheapest stations along the route (ranked by the car's primary enabled fuel, up
 * to 3) and the nearest stations around the driver, each with every enabled fuel's price
 * ("Gazole 1.879 · SP95 1.799 · E10 —"). Tapping a station or the header "Start" starts the
 * navigation; Back cancels it.
 */
class CarFuelScreen(
    carContext: CarContext,
    private val engine: DriveEngine,
    private val option: RouteOption,
    private val onStart: () -> Unit,
    private val onCancel: () -> Unit
) : Screen(carContext) {

    private data class FuelRow(val title: String, val detail: String, val prices: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loading = true
    private var rows: List<FuelRow> = emptyList()
    private var started = false

    init {
        lifecycle.addObserver(object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_DESTROY) {
                    if (!started) onCancel()
                    scope.cancel()
                }
            }
        })
        scope.launch { load() }
    }

    private suspend fun load() {
        val settings = engine.settings.value
        val fuels = CarEnergy.orderedFuels(settings.fuelTypesEnabled, settings.carEnergy)
        val near = engine.location.value?.let { LatLon(it.lat, it.lon) }
        if (fuels.isEmpty()) {
            loading = false
            invalidate()
            return
        }
        val (routeRows, nearRows) = coroutineScope {
            val routeJob = async {
                try {
                    val stations = engine.fuelPrices.alongRoute(option.geometry, corridorMeters = CORRIDOR_M)
                    FuelPrices.cheapestAlongRoute(
                        stations, option.geometry, CORRIDOR_M, fuels.take(1), limitPerFuel = MAX_ROUTE_ROWS
                    ).map { offer ->
                        FuelRow(
                            title = FuelPrices.stationPlaceText(offer.station),
                            detail = UiText.t(
                                "On route · ${CarNav.formatDistance(offer.alongRouteMeters)}",
                                "Sur le trajet · ${CarNav.formatDistance(offer.alongRouteMeters)}"
                            ),
                            prices = CarMapLayers.fuelPriceLine(offer.station, fuels)
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            val nearJob = async {
                if (near == null) return@async emptyList()
                try {
                    engine.fuelPrices.nearby(near.lat, near.lon, radiusKm = 10.0, limit = 30)
                        .sortedBy { Geo.distanceMeters(near, it.latLon) }
                        .take(MAX_NEAR_ROWS)
                        .map { station ->
                            FuelRow(
                                title = FuelPrices.stationPlaceText(station),
                                detail = UiText.t(
                                    "${CarNav.formatDistance(Geo.distanceMeters(near, station.latLon))} away",
                                    "à ${CarNav.formatDistance(Geo.distanceMeters(near, station.latLon))}"
                                ),
                                prices = CarMapLayers.fuelPriceLine(station, fuels)
                            )
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            routeJob.await() to nearJob.await()
        }
        val seen = HashSet<String>()
        rows = (routeRows + nearRows).filter { seen.add(it.title) }
        loading = false
        invalidate()
    }

    private fun start() {
        if (started) return
        started = true
        onStart()
        screenManager.pop()
    }

    override fun onGetTemplate(): Template {
        val list = ItemList.Builder()
        for (row in rows) {
            list.addItem(
                Row.Builder()
                    .setTitle(row.title)
                    .addText(row.detail)
                    .addText(row.prices)
                    .setOnClickListener { start() }
                    .build()
            )
        }
        if (rows.isEmpty()) {
            list.setNoItemsMessage(
                when {
                    loading -> UiText.t("Loading fuel prices…", "Chargement des prix des carburants…")
                    else -> UiText.t("No fuel prices nearby", "Aucun prix de carburant à proximité")
                }
            )
        }
        val header = Header.Builder()
            .setTitle(UiText.t("Fuel prices", "Prix des carburants"))
            .setStartHeaderAction(Action.BACK)
            .addEndHeaderAction(
                Action.Builder()
                    .setTitle(UiText.t("Start", "Démarrer"))
                    .setOnClickListener { start() }
                    .build()
            )
            .build()
        return ListTemplate.Builder()
            .setHeader(header)
            .setSingleList(list.build())
            .build()
    }

    private companion object {
        const val CORRIDOR_M = 3_000.0
        const val MAX_ROUTE_ROWS = 3
        const val MAX_NEAR_ROWS = 4
    }
}
